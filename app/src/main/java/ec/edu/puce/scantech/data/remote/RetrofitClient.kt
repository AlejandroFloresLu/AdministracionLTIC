package ec.edu.puce.scantech.data.remote

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

/**
 * Fábrica de la API REST con JSON basado en kotlinx.serialization.
 *
 * `ignoreUnknownKeys` evita que un campo nuevo del servidor rompa la app, y los tiempos de
 * espera están acotados para no dejar corrutinas colgadas en zonas con mala señal.
 */
object RetrofitClient {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        // Sin esto, campos con valor por defecto (p. ej. units = 0) no viajarían al servidor.
        encodeDefaults = true
    }

    /**
     * Crea el cliente de [AssetApi] apuntando a [baseUrl], que debe terminar en `/`.
     * [interceptores] se agregan al cliente OkHttp (p. ej. la API simulada de #52).
     */
    fun crearAssetApi(baseUrl: String, interceptores: List<Interceptor> = emptyList()): AssetApi {
        require(baseUrl.endsWith("/")) { "La URL base debe terminar en '/'" }
        val clienteHttp = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .apply { interceptores.forEach(::addInterceptor) }
            .build()
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(clienteHttp)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(AssetApi::class.java)
    }
}
