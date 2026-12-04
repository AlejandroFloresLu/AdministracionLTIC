package ec.edu.puce.scantech.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Contrato de la API REST de ScanTech LTIC (Enunciado §9.5). Todas las funciones son `suspend`
 * y el repositorio las ejecuta en Dispatchers.IO mediante [llamadaSegura].
 *
 * Verbos estándar por recurso (`/assets`, `/assets/{id}`, `/categories`) más el endpoint por
 * lotes `POST /assets/sync` que usa la sincronización en segundo plano.
 */
interface AssetApi {

    /** Envía un lote de operaciones; la respuesta trae el resultado de cada registro. */
    @POST("assets/sync")
    suspend fun sincronizar(@Body lote: SyncBatchRequest): SyncBatchResponse

    /**
     * `GET /assets`: lista los activos. Con [updatedSince] (epoch en milisegundos) devuelve solo
     * los modificados después de esa marca, incluidas las bajas (`deletedAt` != null).
     */
    @GET("assets")
    suspend fun obtenerCambios(@Query("updatedSince") updatedSince: Long): List<AssetDto>

    /**
     * [Caso RDA-3: nuevo endpoint] `GET /assets/resumen?category=Laptops`: totales de una
     * categoría calculados por el servidor. `@Query` agrega el parámetro a la URL.
     */
    @GET("assets/resumen")
    suspend fun obtenerResumenCategoria(@Query("category") categoria: String): ResumenCategoriaDto

    /** `GET /assets/{id}`: un activo; HTTP 404 si no existe o fue dado de baja. */
    @GET("assets/{id}")
    suspend fun obtenerActivo(@Path("id") id: String): AssetDto

    /** `POST /assets`: alta; HTTP 201 con el activo creado o 409 si el código QR ya está en uso. */
    @POST("assets")
    suspend fun crearActivo(@Body activo: AssetDto): AssetDto

    /** `PUT /assets/{id}`: reemplaza el activo; HTTP 404 si el servidor no lo conoce. */
    @PUT("assets/{id}")
    suspend fun actualizarActivo(@Path("id") id: String, @Body activo: AssetDto): AssetDto

    /** `DELETE /assets/{id}`: baja; HTTP 204 sin cuerpo o 404 si no existe. */
    @DELETE("assets/{id}")
    suspend fun eliminarActivo(@Path("id") id: String): Response<Unit>

    /** `GET /categories`: categorías controladas. */
    @GET("categories")
    suspend fun obtenerCategorias(): List<CategoryDto>
}
