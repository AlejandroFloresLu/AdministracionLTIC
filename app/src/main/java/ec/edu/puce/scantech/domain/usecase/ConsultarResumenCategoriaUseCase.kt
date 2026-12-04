package ec.edu.puce.scantech.domain.usecase

import ec.edu.puce.scantech.domain.Result
import ec.edu.puce.scantech.domain.model.ResumenCategoria
import ec.edu.puce.scantech.domain.repository.AssetRepository

/** [Caso RDA-3: nuevo endpoint] Pide al servidor los totales de la categoría de un activo. */
class ConsultarResumenCategoriaUseCase(
    private val repository: AssetRepository
) {
    suspend operator fun invoke(categoria: String): Result<ResumenCategoria> {
        if (categoria.isBlank()) return Result.Error("El activo no tiene categoría")
        return repository.fetchCategorySummary(categoria.trim())
    }
}
