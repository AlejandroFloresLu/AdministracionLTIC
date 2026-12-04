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
        val remoto: EstadoRemoto = EstadoRemoto.Inactivo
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
 * Estado de la sincronización remota de la ficha (#54): jerarquía cerrada Loading / Success /
 * Error para las llamadas a la API, independiente de que Room ya muestre el activo.
 */
sealed interface EstadoRemoto {
    /** No hay llamada en curso ni resultado que mostrar. */
    data object Inactivo : EstadoRemoto

    /** Llamada en curso: se muestra el progreso y se bloquean las acciones remotas. */
    data class Cargando(val accion: AccionRemota) : EstadoRemoto

    /** El servidor respondió bien. */
    data class Exito(val accion: AccionRemota, val mensaje: String) : EstadoRemoto

    /** Falló la llamada: mensaje claro y botón "Reintentar" que repite [accion]. */
    data class Error(val accion: AccionRemota, val mensaje: String) : EstadoRemoto

    /**
     * [Caso RDA-3: estado de red sellado] No hay internet (modo avión, sin Wi-Fi ni datos).
     * Es distinto de [Error]: el servidor no falló, el teléfono no pudo llegar a él. Los cambios
     * siguen guardados en Room y se envían solos al volver la red.
     */
    data class SinConexion(val accion: AccionRemota) : EstadoRemoto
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

