package ec.edu.puce.scantech.ui.inventory

import androidx.compose.runtime.Immutable
import ec.edu.puce.scantech.domain.repository.SyncSummary

/**
 * [RDA-1 Tema 5: UI Declarativa - Máquinas de Estado Finitas (FSM)]
 * [RDA-3 Temas 9 y 10: Flujo Unidireccional de Datos (UDF) y Jerarquías Selladas]
 *
 * Jerarquía cerrada que representa los estados exclusivos de una operación de
 * sincronización remota con Retrofit en el catálogo de activos LTIC.
 */
@Immutable
sealed class SyncUiState {

    /** Estado inicial o en reposo sin sincronización manual activa. */
    data object Idle : SyncUiState()

    /** Sincronización ejecutándose en segundo plano (`Dispatchers.IO`). */
    data object Loading : SyncUiState()

    /** Sincronización resuelta satisfactoriamente con el resumen de cambios. */
    data class Success(val summary: SyncSummary) : SyncUiState()

    /** Fallo controlado de red, servidor o excepción con mensaje para mostrar y reintentar. */
    data class Error(val message: String) : SyncUiState()
}
