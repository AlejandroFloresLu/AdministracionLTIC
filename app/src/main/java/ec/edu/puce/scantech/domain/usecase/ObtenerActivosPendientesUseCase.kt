package ec.edu.puce.scantech.domain.usecase

import ec.edu.puce.scantech.domain.model.Asset
import ec.edu.puce.scantech.domain.repository.AssetRepository
import kotlinx.coroutines.flow.Flow

/**
 * [Caso RDA-3: filtro reactivo] Catálogo restringido a los activos con cambios locales que el
 * servidor todavía no confirmó. Kotlin puro: solo conoce el contrato del dominio.
 */
class ObtenerActivosPendientesUseCase(
    private val repository: AssetRepository
) {
    operator fun invoke(query: String = "", category: String? = null): Flow<List<Asset>> =
        repository.observePendingAssets(query = query, category = category)
}
