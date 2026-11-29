package ec.edu.puce.scantech.data.remote

import ec.edu.puce.scantech.domain.Result
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Ejecuta una llamada a la API en [dispatcher] (Dispatchers.IO por defecto, nunca en el hilo
 * principal) y traduce cada falla de red a un [Result.Error] con un mensaje para el usuario:
 *
 * - Tiempo agotado ([SocketTimeoutException]) → "El servidor tardó demasiado…".
 * - Sin red ([IOException]: sin conexión, DNS, conexión rechazada) → "Sin conexión…".
 * - HTTP 4xx → el servidor rechazó la petición (404 y 409 con mensaje propio).
 * - HTTP 5xx → falla del servidor, se puede reintentar.
 * - JSON inválido → respuesta inesperada.
 *
 * La [CancellationException] se vuelve a lanzar para respetar la cancelación estructurada.
 */
suspend fun <T> llamadaSegura(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    llamada: suspend () -> T
): Result<T> = withContext(dispatcher) {
    try {
        Result.Success(llamada())
    } catch (e: CancellationException) {
        throw e
    } catch (e: SocketTimeoutException) {
        Result.Error(MensajesRed.TIEMPO_AGOTADO, e)
    } catch (e: IOException) {
        Result.Error(MensajesRed.SIN_CONEXION, e)
    } catch (e: HttpException) {
        Result.Error(MensajesRed.paraHttp(e.code()), e)
    } catch (e: SerializationException) {
        Result.Error(MensajesRed.RESPUESTA_INVALIDA, e)
    }
}

/** Código HTTP de un [Result.Error] producido por [llamadaSegura], o `null` si no vino del servidor. */
val Result.Error.codigoHttp: Int?
    get() = (cause as? HttpException)?.code()

/** Mensajes de error de red mostrados al usuario. */
object MensajesRed {
    const val SIN_CONEXION = "Sin conexión con el servidor. Revisa tu red e inténtalo de nuevo."
    const val TIEMPO_AGOTADO = "El servidor tardó demasiado en responder. Inténtalo de nuevo."
    const val RESPUESTA_INVALIDA = "El servidor envió una respuesta inesperada."

    fun paraHttp(codigo: Int): String = when {
        codigo == 404 -> "El servidor no tiene este activo (HTTP 404)."
        codigo == 409 -> "El servidor rechazó el cambio: el código QR ya está en uso (HTTP 409)."
        ErroresHttp.esRechazoDefinitivo(codigo) -> "El servidor rechazó la petición (HTTP $codigo)."
        else -> "El servidor no está disponible (HTTP $codigo). Inténtalo más tarde."
    }
}
