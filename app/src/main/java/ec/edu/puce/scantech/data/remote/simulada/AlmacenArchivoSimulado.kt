package ec.edu.puce.scantech.data.remote.simulada

import android.content.Context
import java.io.File

/**
 * [AlmacenSimulado] de la app: la semilla viene de `assets/api/` y el estado del servidor
 * simulado se guarda en un archivo privado, así lo sincronizado sobrevive a reinicios de la app
 * (igual que un servidor real). Borrar los datos de la app reinicia el servidor a la semilla.
 */
class AlmacenArchivoSimulado(context: Context) : AlmacenSimulado {

    private val appContext = context.applicationContext
    private val archivo = File(appContext.filesDir, "api_simulada_assets.json")

    override fun semillaActivos(): String = leerAsset("api/assets.json")

    override fun semillaCategorias(): String = leerAsset("api/categories.json")

    override fun cargar(): String? = archivo.takeIf { it.exists() }?.readText()

    override fun guardar(json: String) {
        // Escritura atómica: si el proceso muere a mitad, queda el archivo anterior intacto.
        val temporal = File(archivo.parentFile, "${archivo.name}.tmp")
        temporal.writeText(json)
        if (!temporal.renameTo(archivo)) {
            archivo.writeText(json)
            temporal.delete()
        }
    }

    private fun leerAsset(ruta: String): String =
        appContext.assets.open(ruta).bufferedReader().use { it.readText() }
}
