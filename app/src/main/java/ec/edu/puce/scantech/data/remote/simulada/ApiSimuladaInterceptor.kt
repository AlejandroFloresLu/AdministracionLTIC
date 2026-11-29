package ec.edu.puce.scantech.data.remote.simulada

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Falla forzada para probar el manejo de errores de red (#52). */
enum class ModoFalla {
    /** El servidor responde normalmente. */
    NINGUNA,

    /** Como si no hubiera red: lanza [UnknownHostException] (una IOException). */
    SIN_RED,

    /** Como si el servidor no respondiera a tiempo: lanza [SocketTimeoutException]. */
    TIEMPO_AGOTADO,

    /** Responde HTTP 400 (error del cliente, 4xx). */
    ERROR_CLIENTE,

    /** Responde HTTP 503 (error del servidor, 5xx). */
    ERROR_SERVIDOR
}

/**
 * Interceptor de OkHttp que responde las peticiones de Retrofit con [ServidorSimulado] en lugar
 * de salir a internet (opción recomendada en #52 para que la defensa funcione sin conexión).
 *
 * Retrofit, los DTOs, los convertidores JSON y el manejo de errores funcionan igual que con un
 * servidor real: solo cambia quién contesta. Para que la app se comporte de forma realista:
 * - [hayRed] devuelve `false` en modo avión y entonces la petición falla con "sin red".
 * - [latenciaMs] simula la demora de la red, así se ve el estado Loading en la UI.
 * - [modoFalla] fuerza tiempo agotado, 4xx o 5xx para probar cada caso de error.
 */
class ApiSimuladaInterceptor(
    private val servidor: ServidorSimulado,
    private val hayRed: () -> Boolean = { true },
    private val latenciaMs: Long = LATENCIA_POR_DEFECTO_MS
) : Interceptor {

    @Volatile
    var modoFalla: ModoFalla = ModoFalla.NINGUNA

    override fun intercept(chain: Interceptor.Chain): Response {
        val peticion = chain.request()

        if (modoFalla == ModoFalla.SIN_RED || !hayRed()) {
            throw UnknownHostException("Sin red: no se pudo resolver ${peticion.url.host}")
        }
        if (latenciaMs > 0) Thread.sleep(latenciaMs)
        if (modoFalla == ModoFalla.TIEMPO_AGOTADO) {
            throw SocketTimeoutException("El servidor simulado no respondió a tiempo")
        }

        val respuesta = when (modoFalla) {
            ModoFalla.ERROR_CLIENTE -> RespuestaSimulada(400, """{"error":"Petición inválida (falla simulada)"}""")
            ModoFalla.ERROR_SERVIDOR -> RespuestaSimulada(503, """{"error":"Servidor no disponible (falla simulada)"}""")
            else -> {
                val cuerpo = peticion.body?.let { body -> Buffer().also { body.writeTo(it) }.readUtf8() }
                val url = peticion.url
                servidor.atender(
                    metodo = peticion.method,
                    segmentos = url.pathSegments.filter { it.isNotEmpty() },
                    parametros = url.queryParameterNames.associateWith { url.queryParameter(it) },
                    cuerpo = cuerpo
                )
            }
        }

        return Response.Builder()
            .request(peticion)
            .protocol(Protocol.HTTP_1_1)
            .code(respuesta.codigo)
            .message(mensajeHttp(respuesta.codigo))
            .body(respuesta.cuerpo.toResponseBody(JSON))
            .build()
    }

    private fun mensajeHttp(codigo: Int) = when (codigo) {
        200 -> "OK"
        201 -> "Created"
        204 -> "No Content"
        400 -> "Bad Request"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        409 -> "Conflict"
        503 -> "Service Unavailable"
        else -> "HTTP $codigo"
    }

    companion object {
        const val LATENCIA_POR_DEFECTO_MS = 700L
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
