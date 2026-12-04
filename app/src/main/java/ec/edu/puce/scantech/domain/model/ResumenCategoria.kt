package ec.edu.puce.scantech.domain.model

/** [Caso RDA-3: nuevo endpoint] Totales de una categoría según el servidor. */
data class ResumenCategoria(
    val categoria: String,
    val totalActivos: Int,
    val totalUnidades: Int
)
