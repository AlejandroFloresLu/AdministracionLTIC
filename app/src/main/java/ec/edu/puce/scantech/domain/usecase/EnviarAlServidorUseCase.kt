package ec.edu.puce.scantech.domain.usecase

import ec.edu.puce.scantech.domain.Result
import ec.edu.puce.scantech.domain.repository.AssetRepository
import ec.edu.puce.scantech.domain.repository.ResultadoEnvio

/**
 * Envía ya al servidor los cambios pendientes de un activo (#54): `POST` si es nuevo, `PUT` si
 * se editó y `DELETE` si se dio de baja. Si no hay red, los cambios siguen en la cola de
 * sincronización (offline-first): nunca se pierden.
 */
class EnviarAlServidorUseCase(
    private val repository: AssetRepository
) {
    suspend operator fun invoke(assetId: String): Result<ResultadoEnvio> {
        if (assetId.isBlank()) return Result.Error("El identificador del activo no es válido")
        return repository.pushToServer(assetId)
    }
}
