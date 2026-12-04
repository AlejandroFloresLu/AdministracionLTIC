package ec.edu.puce.scantech.data.remote.simulada

import ec.edu.puce.scantech.data.local.SyncStatus
import ec.edu.puce.scantech.data.remote.AssetDto
import ec.edu.puce.scantech.data.remote.CategoryDto
import ec.edu.puce.scantech.data.remote.SyncBatchRequest
import ec.edu.puce.scantech.data.remote.SyncBatchResponse
import ec.edu.puce.scantech.data.remote.SyncResultDto
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import ec.edu.puce.scantech.data.remote.ResumenCategoriaDto

/**
 * Dónde guarda el servidor simulado sus datos entre ejecuciones de la app.
 *
 * [semillaActivos] y [semillaCategorias] son el JSON inicial (en la app, los JSON de la carpeta `assets/api`);
 * [cargar] devuelve el estado guardado o `null` la primera vez.
 */
interface AlmacenSimulado {
    fun semillaActivos(): String
    fun semillaCategorias(): String
    fun cargar(): String?
    fun guardar(json: String)
}

/** Respuesta HTTP del servidor simulado: código y cuerpo JSON (vacío para 204). */
data class RespuestaSimulada(val codigo: Int, val cuerpo: String = "")

/**
 * API REST simulada de ScanTech (#52): implementa en memoria los mismos endpoints que el
 * servidor real, con JSON válido, para que la integración de la Fase 2 se pueda demostrar sin
 * internet. Las bajas son lógicas (`deletedAt`), así la bajada incremental las propaga.
 *
 * Es thread-safe: OkHttp puede atender varias peticiones a la vez.
 */
class ServidorSimulado(
    private val almacen: AlmacenSimulado,
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true },
    private val reloj: () -> Long = System::currentTimeMillis
) {
    private val candado = Any()
    private val listaActivos = ListSerializer(AssetDto.serializer())

    /** Activos por id, incluidas las bajas lógicas. */
    private val activos: MutableMap<String, AssetDto> by lazy {
        val guardado = almacen.cargar() ?: almacen.semillaActivos()
        json.decodeFromString(listaActivos, guardado).associateByTo(LinkedHashMap()) { it.id }
    }

    private val categorias: List<CategoryDto> by lazy {
        json.decodeFromString(ListSerializer(CategoryDto.serializer()), almacen.semillaCategorias())
    }

    /**
     * Atiende una petición. [segmentos] es la ruta sin la URL base (p. ej. `["assets", "abc"]`),
     * [cuerpo] el JSON recibido. Devuelve 404/405 para rutas o verbos desconocidos.
     */
    fun atender(
        metodo: String,
        segmentos: List<String>,
        parametros: Map<String, String?>,
        cuerpo: String?
    ): RespuestaSimulada = synchronized(candado) {
        try {
            when {
                segmentos == listOf("categories") && metodo == "GET" ->
                    ok(json.encodeToString(ListSerializer(CategoryDto.serializer()), categorias))

                segmentos == listOf("assets", "sync") && metodo == "POST" ->
                    sincronizar(json.decodeFromString(SyncBatchRequest.serializer(), requerido(cuerpo)))

                segmentos == listOf("assets") && metodo == "GET" ->
                    listar(parametros["updatedSince"]?.toLongOrNull())

                // Caso RDA-3: va antes de "assets/{id}" para que "resumen" no se tome como un id
                segmentos == listOf("assets", "resumen") && metodo == "GET" ->
                    resumenCategoria(parametros["category"])

                segmentos == listOf("assets") && metodo == "POST" ->
                    crear(json.decodeFromString(AssetDto.serializer(), requerido(cuerpo)))

                segmentos.size == 2 && segmentos[0] == "assets" -> when (metodo) {
                    "GET" -> obtener(segmentos[1])
                    "PUT" -> reemplazar(segmentos[1], json.decodeFromString(AssetDto.serializer(), requerido(cuerpo)))
                    "DELETE" -> eliminar(segmentos[1])
                    else -> error(405, "Método no permitido")
                }

                else -> error(404, "Ruta no encontrada: /${segmentos.joinToString("/")}")
            }
        } catch (e: IllegalArgumentException) {
            // JSON mal formado o cuerpo faltante: como un servidor real, 400 Bad Request.
            error(400, e.message ?: "Petición inválida")
        }
    }

    // ------------------------------------------------------------------ Endpoints

    /** Caso RDA-3: suma los activos vigentes (sin baja) de una categoría; 400 si falta el parámetro. */
    private fun resumenCategoria(categoria: String?): RespuestaSimulada {
        if (categoria.isNullOrBlank()) return error(400, "Falta el parámetro category")
        val deCategoria = activos.values.filter { it.deletedAt == null && it.category.equals(categoria, ignoreCase = true) }
        val resumen = ResumenCategoriaDto(
            categoria = categoria,
            totalActivos = deCategoria.size,
            totalUnidades = deCategoria.sumOf { it.units }
        )
        return ok(json.encodeToString(ResumenCategoriaDto.serializer(), resumen))
    }

    private fun listar(desde: Long?): RespuestaSimulada {
        val lista = activos.values
            .filter { if (desde == null) it.deletedAt == null else it.updatedAt > desde }
            .sortedBy { it.updatedAt }
        return ok(json.encodeToString(listaActivos, lista))
    }

    private fun obtener(id: String): RespuestaSimulada {
        val activo = activos[id]?.takeIf { it.deletedAt == null } ?: return error(404, "El activo $id no existe")
        return ok(json.encodeToString(AssetDto.serializer(), activo))
    }

    private fun crear(activo: AssetDto): RespuestaSimulada {
        val previo = activos[activo.id]
        if (previo != null && previo.deletedAt == null) return error(409, "Ya existe un activo con el id ${activo.id}")
        if (qrEnUso(activo.qrCode, activo.id)) return error(409, "El código QR ${activo.qrCode} ya está en uso")
        val guardado = activo.copy(updatedAt = marca(activo.updatedAt), deletedAt = null)
        activos[guardado.id] = guardado
        persistir()
        return RespuestaSimulada(201, json.encodeToString(AssetDto.serializer(), guardado))
    }

    private fun reemplazar(id: String, activo: AssetDto): RespuestaSimulada {
        val previo = activos[id]
        if (previo == null || previo.deletedAt != null) return error(404, "El activo $id no existe")
        if (qrEnUso(activo.qrCode, id)) return error(409, "El código QR ${activo.qrCode} ya está en uso")
        val guardado = activo.copy(id = id, updatedAt = marca(activo.updatedAt), deletedAt = null)
        activos[id] = guardado
        persistir()
        return ok(json.encodeToString(AssetDto.serializer(), guardado))
    }

    private fun eliminar(id: String): RespuestaSimulada {
        val previo = activos[id]
        if (previo == null || previo.deletedAt != null) return error(404, "El activo $id no existe")
        val ahora = reloj()
        activos[id] = previo.copy(updatedAt = ahora, deletedAt = ahora)
        persistir()
        return RespuestaSimulada(204)
    }

    /** `POST /assets/sync`: aplica cada operación y responde aceptado/rechazado por registro. */
    private fun sincronizar(lote: SyncBatchRequest): RespuestaSimulada {
        val resultados = lote.operaciones.map { op ->
            val activo = op.asset
            val motivo: String? = when (op.tipo) {
                SyncStatus.PENDING_DELETE.name -> {
                    val previo = activos[activo.id]
                    if (previo != null) {
                        val marca = activo.deletedAt ?: reloj()
                        activos[activo.id] = previo.copy(updatedAt = marca, deletedAt = marca)
                    }
                    null // Borrar algo que no existe es idempotente.
                }
                SyncStatus.PENDING_CREATE.name, SyncStatus.PENDING_UPDATE.name ->
                    if (qrEnUso(activo.qrCode, activo.id)) {
                        "El código QR ${activo.qrCode} ya está en uso"
                    } else {
                        activos[activo.id] = activo.copy(updatedAt = marca(activo.updatedAt), deletedAt = null)
                        null
                    }
                else -> "Tipo de operación desconocido: ${op.tipo}"
            }
            SyncResultDto(opId = op.opId, aceptado = motivo == null, motivo = motivo)
        }
        persistir()
        return ok(json.encodeToString(SyncBatchResponse.serializer(), SyncBatchResponse(resultados)))
    }

    // -------------------------------------------------------------------- Helpers

    private fun qrEnUso(qr: String, excluirId: String): Boolean =
        activos.values.any { it.qrCode == qr && it.id != excluirId && it.deletedAt == null }

    /** Conserva la marca del cliente (last-write-wins) y solo pone una si no viene. */
    private fun marca(delCliente: Long): Long = if (delCliente > 0) delCliente else reloj()

    private fun persistir() = almacen.guardar(json.encodeToString(listaActivos, activos.values.toList()))

    private fun requerido(cuerpo: String?): String =
        requireNotNull(cuerpo?.takeIf { it.isNotBlank() }) { "Falta el cuerpo JSON de la petición" }

    private fun ok(cuerpo: String) = RespuestaSimulada(200, cuerpo)

    private fun error(codigo: Int, mensaje: String) =
        RespuestaSimulada(codigo, json.encodeToString(ErrorDto.serializer(), ErrorDto(mensaje)))
}

/** Cuerpo JSON de las respuestas de error: `{"error": "..."}`. */
@kotlinx.serialization.Serializable
data class ErrorDto(val error: String)
