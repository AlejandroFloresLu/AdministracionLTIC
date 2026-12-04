package ec.edu.puce.scantech.ui.detail

import ec.edu.puce.scantech.domain.model.Asset

/**
 * [RDA-1 Tema 5: UI Declarativa - Máquinas de Estado Finitas (FSM)]
 * [RDA-3 Temas 9 y 10: Clean Architecture y Patrón UiState con Jerarquías Selladas]
 *
 * Jerarquía sellada exhaustiva que modela el estado de la Ficha Técnica de un activo en LTIC.
 *
 * Conceptos Teóricos Aplicados:
 * 1. Jerarquía Cerrada (Sealed Interface): Impide estados inconsistentes y obliga al composable
 *    a evaluar todas las ramas de forma exhaustiva mediante `when(state)` sin requerir cláusula `else`.
 * 2. Blindaje contra Nulos: Elimina el operador inseguro `!!` y previene cierres forzados por nulos.
 */
sealed interface AssetDetailUiState {

    /**
     * Estado inicial mientras se recuperan los datos desde Room / SQLite.
     */
    data object Loading : AssetDetailUiState

    /**
     * Estado exitoso con el activo inmutable listo para inspección y edición.
     *
     * [observacionesDraft] es el texto que el usuario está editando (sobrevive a rotación y a
     * muerte del proceso vía SavedStateHandle); [isSavingObservaciones] indica un guardado en curso.
     * [remoto] es el estado de la última operación contra el servicio web (#54).
     */
    data class Success(
        val asset: Asset,
        val isDeleting: Boolean = false,
        val observacionesDraft: String = asset.observations.orEmpty(),
        val isSavingObservaciones: Boolean = false,
        val remoto: SyncUiState = SyncUiState.Idle
    ) : AssetDetailUiState {
        /** El borrador difiere de lo guardado en Room (se compara sin espacios en los extremos). */
        val hayCambiosObservaciones: Boolean
            get() = observacionesDraft.trim() != asset.observations.orEmpty().trim()
    }

    /**
     * Estado de error si el activo no existe o si falló la lectura local. La pantalla ofrece
     * "Reintentar", que vuelve a consultar Room y el servidor.
     */
    data class Error(
        val mensaje: String
    ) : AssetDetailUiState
}

/** Operación contra el servicio web que se puede lanzar desde la ficha (#54). */
enum class AccionRemota {
    /** `GET /assets/{id}`: "Actualizar desde servidor". */
    DESCARGAR,

    /** `POST`, `PUT` o `DELETE` según los cambios pendientes: "Enviar al servidor". */
    ENVIAR
}

/**
 * Caso 1 RDA-3 (Fase 2): jerarquía cerrada del estado de red/sincronización de la ficha.
 * La pantalla está siempre en exactamente uno de estos estados; el `when` de Compose debe
 * cubrirlos todos o el proyecto no compila.
 */
sealed interface SyncUiState {
    /** Idle: no hay llamada en curso ni resultado que mostrar. */
    data object Idle : SyncUiState

    /** Loading: llamada en curso; se muestra CircularProgressIndicator y se bloquean las acciones. */
    data class Loading(val accion: AccionRemota) : SyncUiState

    /** Success: el servidor respondió bien; lleva el mensaje con los datos de la respuesta. */
    data class Success(val accion: AccionRemota, val mensaje: String) : SyncUiState

    /** Error: falló la red o el servidor; [message] se muestra en una Card con "Reintentar". */
    data class Error(val accion: AccionRemota, val message: String) : SyncUiState
}

/** Eventos de un solo uso del guardado de observaciones (se muestran como Snackbar). */
sealed interface ObservacionesEvento {
    data object Guardadas : ObservacionesEvento
    data class Error(val mensaje: String) : ObservacionesEvento
}

/** Eventos de un solo uso de la baja lógica. */
sealed interface BajaEvento {
    /** El activo quedó PENDING_DELETE, oculto y con la baja encolada: volver atrás. */
    data object Completada : BajaEvento

    /** No se pudo dar de baja; la ficha sigue visible y se muestra el motivo. */
    data class Error(val mensaje: String) : BajaEvento
}

