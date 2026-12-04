package ec.edu.puce.scantech.data.remote

import ec.edu.puce.scantech.data.local.SyncStatus
import ec.edu.puce.scantech.data.remote.simulada.AlmacenSimulado
import ec.edu.puce.scantech.data.remote.simulada.ApiSimuladaInterceptor
import ec.edu.puce.scantech.data.remote.simulada.ModoFalla
import ec.edu.puce.scantech.data.remote.simulada.ServidorSimulado
import ec.edu.puce.scantech.domain.Result
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import java.io.File

/**
 * Pruebas de la API simulada (#52) a través de Retrofit real: mismos DTOs, convertidor JSON y
 * manejo de errores que usa la app. La semilla es la de `src/main/assets/api/`, así también se
 * comprueba que ese JSON es válido.
 */
class ApiSimuladaTest {

    private lateinit var almacen: AlmacenEnMemoria
    private lateinit var interceptor: ApiSimuladaInterceptor
    private lateinit var api: AssetApi
    private var hayRed = true

    @Before
    fun preparar() {
        almacen = AlmacenEnMemoria()
        hayRed = true
        interceptor = ApiSimuladaInterceptor(ServidorSimulado(almacen, reloj = { AHORA }), hayRed = { hayRed }, latenciaMs = 0)
        api = RetrofitClient.crearAssetApi("https://api.scantech.puce.edu.ec/", listOf(interceptor))
    }

    // ------------------------------------------------------------------ Verbos

    @Test
    fun `GET assets devuelve la semilla y GET categories las categorias`() = runTest {
        val activos = api.obtenerCambios(updatedSince = 0)
        assertEquals(6, activos.size)
        assertTrue(activos.all { it.qrCode.matches(Regex("^LTIC-\\d{6}$")) })
        assertEquals(9, api.obtenerCategorias().size)
    }

    /** Caso RDA-3: el endpoint nuevo suma la semilla por categoría y exige el parámetro. */
    @Test
    fun `GET assets resumen suma activos y unidades de la categoria`() = runTest {
        val semilla = api.obtenerCambios(updatedSince = 0)
        val categoria = semilla.first().category
        val esperados = semilla.filter { it.category == categoria && it.deletedAt == null }

        val resumen = api.obtenerResumenCategoria(categoria)

        assertEquals(categoria, resumen.categoria)
        assertEquals(esperados.size, resumen.totalActivos)
        assertEquals(esperados.sumOf { it.units }, resumen.totalUnidades)

        val error = runCatching { api.obtenerResumenCategoria("") }.exceptionOrNull()
        assertEquals(400, (error as HttpException).code())
    }

    @Test
    fun `GET por id devuelve el activo y 404 si no existe`() = runTest {
        val activo = api.obtenerActivo(SEMILLA_1)
        assertEquals("LTIC-100001", activo.qrCode)

        val error = runCatching { api.obtenerActivo("no-existe") }.exceptionOrNull()
        assertEquals(404, (error as HttpException).code())
    }

    @Test
    fun `POST crea con 201 y rechaza QR repetido con 409`() = runTest {
        val creado = api.crearActivo(nuevo("id-nuevo", "LTIC-200001"))
        assertEquals("id-nuevo", creado.id)
        assertEquals("LTIC-200001", api.obtenerActivo("id-nuevo").qrCode)

        val duplicado = runCatching { api.crearActivo(nuevo("otro-id", "LTIC-100001")) }.exceptionOrNull()
        assertEquals(409, (duplicado as HttpException).code())
    }

    @Test
    fun `PUT reemplaza el activo y 404 si no existe`() = runTest {
        val original = api.obtenerActivo(SEMILLA_1)
        api.actualizarActivo(SEMILLA_1, original.copy(units = 99, updatedAt = AHORA))
        assertEquals(99, api.obtenerActivo(SEMILLA_1).units)

        val error = runCatching { api.actualizarActivo("no-existe", original) }.exceptionOrNull()
        assertEquals(404, (error as HttpException).code())
    }

    @Test
    fun `DELETE responde 204, el activo deja de existir y la baja viaja en la bajada incremental`() = runTest {
        val respuesta = api.eliminarActivo(SEMILLA_1)
        assertEquals(204, respuesta.code())

        val error = runCatching { api.obtenerActivo(SEMILLA_1) }.exceptionOrNull()
        assertEquals(404, (error as HttpException).code())

        val cambios = api.obtenerCambios(updatedSince = AHORA - 1)
        assertEquals(SEMILLA_1, cambios.single().id)
        assertNotNull(cambios.single().deletedAt)
        assertEquals(404, api.eliminarActivo(SEMILLA_1).code())
    }

    @Test
    fun `POST assets sync acepta cada operacion y rechaza QR en uso`() = runTest {
        val lote = SyncBatchRequest(
            listOf(
                SyncOperationDto("1", SyncStatus.PENDING_CREATE.name, nuevo("id-a", "LTIC-300001")),
                SyncOperationDto("2", SyncStatus.PENDING_CREATE.name, nuevo("id-b", "LTIC-100002"))
            )
        )
        val resultados = api.sincronizar(lote).resultados.associateBy { it.opId }
        assertTrue(resultados.getValue("1").aceptado)
        assertFalse(resultados.getValue("2").aceptado)
        assertEquals("LTIC-300001", api.obtenerActivo("id-a").qrCode)
    }

    @Test
    fun `el estado del servidor se guarda en el almacen y sobrevive a un reinicio`() = runTest {
        api.crearActivo(nuevo("id-persistido", "LTIC-400001"))

        val reiniciado = RetrofitClient.crearAssetApi(
            "https://api.scantech.puce.edu.ec/",
            listOf(ApiSimuladaInterceptor(ServidorSimulado(almacen), latenciaMs = 0))
        )
        assertEquals("LTIC-400001", reiniciado.obtenerActivo("id-persistido").qrCode)
    }

    // ---------------------------------------------------- Manejo de errores (#52)

    @Test
    fun `sin red se traduce a Sin conexion`() = runTest {
        hayRed = false
        val resultado = llamadaSegura(Dispatchers.Unconfined) { api.obtenerActivo(SEMILLA_1) }
        assertEquals(MensajesRed.SIN_CONEXION, (resultado as Result.Error).message)
    }

    @Test
    fun `tiempo agotado se traduce a su propio mensaje`() = runTest {
        interceptor.modoFalla = ModoFalla.TIEMPO_AGOTADO
        val resultado = llamadaSegura(Dispatchers.Unconfined) { api.obtenerActivo(SEMILLA_1) }
        assertEquals(MensajesRed.TIEMPO_AGOTADO, (resultado as Result.Error).message)
    }

    @Test
    fun `4xx se traduce a rechazo del servidor y conserva el codigo`() = runTest {
        interceptor.modoFalla = ModoFalla.ERROR_CLIENTE
        val resultado = llamadaSegura(Dispatchers.Unconfined) { api.obtenerActivo(SEMILLA_1) } as Result.Error
        assertEquals(400, resultado.codigoHttp)
        assertEquals(MensajesRed.paraHttp(400), resultado.message)

        interceptor.modoFalla = ModoFalla.NINGUNA
        val noExiste = llamadaSegura(Dispatchers.Unconfined) { api.obtenerActivo("no-existe") } as Result.Error
        assertEquals(404, noExiste.codigoHttp)
    }

    @Test
    fun `5xx se traduce a servidor no disponible`() = runTest {
        interceptor.modoFalla = ModoFalla.ERROR_SERVIDOR
        val resultado = llamadaSegura(Dispatchers.Unconfined) { api.obtenerCambios(0) } as Result.Error
        assertEquals(503, resultado.codigoHttp)
        assertTrue(resultado.message.contains("no está disponible"))
    }

    @Test
    fun `una llamada exitosa devuelve Success`() = runTest {
        val resultado = llamadaSegura(Dispatchers.Unconfined) { api.obtenerActivo(SEMILLA_1) }
        assertEquals("LTIC-100001", (resultado as Result.Success).data.qrCode)
    }

    // -------------------------------------------------------------------- Helpers

    private fun nuevo(id: String, qr: String) = AssetDto(
        id = id, qrCode = qr, name = "Activo $qr", category = "Mouse",
        block = "A", shelf = "1", locker = "1", units = 1, updatedAt = AHORA
    )

    private class AlmacenEnMemoria : AlmacenSimulado {
        private var estado: String? = null
        override fun semillaActivos() = File("src/main/assets/api/assets.json").readText()
        override fun semillaCategorias() = File("src/main/assets/api/categories.json").readText()
        override fun cargar() = estado
        override fun guardar(json: String) { estado = json }
    }

    private companion object {
        const val AHORA = 1_800_000_000_000L
        const val SEMILLA_1 = "6f1c2a10-1b2c-4d3e-8f40-000000100001"
    }
}
