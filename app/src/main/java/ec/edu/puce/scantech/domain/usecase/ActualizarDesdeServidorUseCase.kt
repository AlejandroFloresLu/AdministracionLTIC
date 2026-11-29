package ec.edu.puce.scantech.domain.usecase

import ec.edu.puce.scantech.domain.Result
import ec.edu.puce.scantech.domain.repository.AssetRepository
import ec.edu.puce.scantech.domain.repository.ResultadoDescarga

/**
 * Trae la versión del servidor de un activo (`GET /assets/{id}`) y la aplica en Room (#54).
 * La ficha se refresca sola porque observa Room; los cambios locales pendientes no se pisan.
 */
class ActualizarDesdeServidorUseCase(
    private val repository: AssetRepository
) {
    suspend operator fun invoke(assetId: String): Result<ResultadoDescarga> {
        if (assetId.isBlank()) return Result.Error("El identificador del activo no es válido")
        return repository.refreshFromServer(assetId)
    }
}
