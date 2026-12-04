package ec.edu.puce.scantech.domain.repository

import ec.edu.puce.scantech.domain.Result
import ec.edu.puce.scantech.domain.model.Asset
import ec.edu.puce.scantech.domain.model.SyncStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Operación que el servidor no aceptó; se conserva en la cola para revisarla o reintentarla. */
data class RechazoSync(val assetId: String, val motivo: String)

/** Resumen de una ronda de sincronización. */
data class SyncSummary(
    /** Operaciones locales que el servidor aceptó. */
    val sent: Int,
    /**
     * Operaciones que el servidor rechazó (4xx o `aceptado = false`), con su motivo. Siguen en
     * la cola marcadas para revisión y no se reintentan.
     */
    val rejected: List<RechazoSync>,
    /** Activos descargados del servidor. */
    val received: Int,
    /** Ids de activos en conflicto que requieren revisión manual (se conservó la copia local). */
    val needsReview: List<String>
)

/** Qué pasó al traer un activo del servidor con `GET /assets/{id}` (#54). */
enum class ResultadoDescarga {
    /** Room quedó con la versión del servidor. */
    ACTUALIZADO,

    /** El activo tiene cambios locales sin enviar y son los más recientes: se conservaron. */
    CONSERVA_CAMBIOS_LOCALES,

    /** Hay conflicto entre la copia local y la del servidor: queda para revisión manual. */
    EN_REVISION,

    /** El servidor ya no tiene el activo: se dio de baja también en el teléfono. */
    DADO_DE_BAJA
}

/** Qué se envió al servidor para un activo concreto (#54). */
enum class ResultadoEnvio {
    /** No había cambios pendientes: ya estaba sincronizado. */
    SIN_CAMBIOS,

    /** `POST /assets`: el servidor aún no lo conocía. */
    CREADO,

    /** `PUT /assets/{id}`. */
    ACTUALIZADO,

    /** `DELETE /assets/{id}`. */
    ELIMINADO
}

/**
 * Único punto de acceso a los datos de activos: une Room (fuente de verdad) y la API REST.
 * Los ViewModels dependen solo de esta interfaz.
 *
 * Offline-first: crear, editar y eliminar escriben en Room y encolan la operación; nunca
 * esperan a la red. [sync] sube la cola y descarga los cambios del servidor.
 */
interface AssetRepository {

    /** Catálogo sin borrados. [query] vacío = sin filtro de texto; [category] nulo = todas. */
    fun observeAssets(query: String = "", category: String? = null): Flow<List<Asset>>

    /**
     * [Caso RDA-3: filtro reactivo] Catálogo solo con activos pendientes de sincronizar.
     * La implementación real usa una consulta de Room; esta por defecto filtra en memoria para
     * que los repositorios de prueba no tengan que implementarla.
     */
    fun observePendingAssets(query: String = "", category: String? = null): Flow<List<Asset>> =
        observeAssets(query, category).map { activos -> activos.filter { it.syncStatus != SyncStatus.SYNCED } }

    /** Emite el activo o `null` si no existe o fue dado de baja. */
    fun observeById(id: String): Flow<Asset?>

    /** Cantidad de operaciones esperando subirse al servidor. */
    fun observePendingCount(): Flow<Int>

    /** Busca un activo por el QR escaneado. */
    suspend fun getByQrCode(qrCode: String): Result<Asset>

    /** Indica si el QR ya está en uso; [excludeId] ignora al propio activo al editar. */
    suspend fun existsQrCode(qrCode: String, excludeId: String? = null): Result<Boolean>

    suspend fun create(asset: Asset): Result<Asset>

    suspend fun update(asset: Asset): Result<Asset>

    /**
     * Guarda solo las observaciones del activo y encola la actualización. Texto en blanco las
     * borra (`null`). El activo pasa a PENDING_UPDATE salvo que siga como PENDING_CREATE.
     */
    suspend fun updateObservations(id: String, observations: String?): Result<Asset>

    suspend fun delete(id: String): Result<Unit>

    /** Sube la cola de pendientes y descarga cambios del servidor. */
    suspend fun sync(): Result<SyncSummary>

    /**
     * Trae un activo del servidor (`GET /assets/{id}`) y lo aplica en Room sin pisar cambios
     * locales pendientes (#54).
     *
     * Tiene implementación por defecto para que los repositorios de prueba que no hablan con la
     * red no tengan que implementarla.
     */
    suspend fun refreshFromServer(id: String): Result<ResultadoDescarga> =
        Result.Error("Este repositorio no se conecta con el servidor")

    /**
     * Envía ya al servidor los cambios pendientes de un activo con el verbo que corresponde
     * (`POST`, `PUT` o `DELETE`) y, si el servidor los acepta, lo marca sincronizado (#54).
     * Si falla la red, los cambios siguen en la cola para la sincronización automática.
     */
    suspend fun pushToServer(id: String): Result<ResultadoEnvio> =
        Result.Error("Este repositorio no se conecta con el servidor")
}
