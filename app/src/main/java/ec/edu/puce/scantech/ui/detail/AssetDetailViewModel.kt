package ec.edu.puce.scantech.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import ec.edu.puce.scantech.appContainer
import ec.edu.puce.scantech.domain.Result
import ec.edu.puce.scantech.domain.model.Asset
import ec.edu.puce.scantech.domain.repository.ResultadoDescarga
import ec.edu.puce.scantech.domain.repository.ResultadoEnvio
import ec.edu.puce.scantech.domain.usecase.ActualizarDesdeServidorUseCase
import ec.edu.puce.scantech.domain.usecase.EliminarActivoUseCase
import ec.edu.puce.scantech.domain.usecase.EnviarAlServidorUseCase
import ec.edu.puce.scantech.domain.usecase.GuardarObservacionesUseCase
import ec.edu.puce.scantech.domain.usecase.ObtenerActivoPorIdUseCase
import ec.edu.puce.scantech.domain.validacion.ValidadorActivo
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import ec.edu.puce.scantech.domain.usecase.ConsultarResumenCategoriaUseCase

/**
 * [RDA-1 Tema 4: Ciclo de Vida y Resiliencia ante Cambios de Configuración]
 * [RDA-3 Temas 9 y 10: MVVM + Clean Architecture - Inyección de Casos de Uso]
 * [RDA-3 Temas 11 y 12: Observabilidad Reactiva de la Fuente Única de Verdad (Room)]
 *
 * ViewModel especializado en la orquestación y ciclo de vida de la Ficha Técnica del Activo.
 *
 * Conceptos Teóricos Aplicados:
 * 1. Desacoplamiento (SoC): Separa la presentación de la lógica de negocio; interactúa
 *    exclusivamente con la capa de dominio a través de casos de uso puros.
 * 2. Concurrencia Estructurada (viewModelScope): Toda corrutina se delimita al ciclo de vida
 *    del ViewModel. Si la pantalla se destruye de forma definitiva, los trabajos pendientes
 *    se cancelan automáticamente liberando memoria y evitando leaks.
 * 3. Hilos de Fondo (Dispatchers.IO): Las operaciones de persistencia en disco y transacciones
 *    se despachan fuera del hilo principal, garantizando fluidez a 60 FPS y cero ANRs.
 * 4. Sincronización Remota (#54): "Actualizar desde servidor" (GET), "Enviar al servidor"
 *    (POST/PUT/DELETE), y Guardar/Dar de baja que también llaman a la API. Cada llamada expone
 *    [EstadoRemoto] (Cargando / Exito / Error con Reintentar); la red corre en Dispatchers.IO
 *    dentro del repositorio (`llamadaSegura`).
 */
class AssetDetailViewModel(
    private val assetId: String,
    private val obtenerActivoPorIdUseCase: ObtenerActivoPorIdUseCase,
    private val eliminarActivoUseCase: EliminarActivoUseCase,
    private val guardarObservacionesUseCase: GuardarObservacionesUseCase,
    private val actualizarDesdeServidorUseCase: ActualizarDesdeServidorUseCase,
    private val enviarAlServidorUseCase: EnviarAlServidorUseCase,
    private val savedStateHandle: SavedStateHandle,
    private val consultarResumenCategoriaUseCase: ConsultarResumenCategoriaUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow<AssetDetailUiState>(AssetDetailUiState.Loading)
    val uiState: StateFlow<AssetDetailUiState> = _uiState.asStateFlow()

    private val guardandoObservaciones = MutableStateFlow(false)

    private val _eventos = Channel<ObservacionesEvento>(Channel.BUFFERED)

    /** Resultado de cada guardado de observaciones, para mostrar un Snackbar una sola vez. */
    val eventos: Flow<ObservacionesEvento> = _eventos.receiveAsFlow()

    /** Baja lógica en curso (deshabilita editar y eliminar). */
    private val eliminando = MutableStateFlow(false)

    /**
     * La baja ya se guardó en Room. Room emitirá `null` para este activo (está oculto), y eso
     * no es un error: la pantalla está navegando atrás.
     */
    private var bajaCompletada = false

    private val _eventosBaja = Channel<BajaEvento>(Channel.BUFFERED)

    /** Resultado de la baja lógica, de un solo uso: navegar atrás o mostrar el error. */
    val eventosBaja: Flow<BajaEvento> = _eventosBaja.receiveAsFlow()

    /** Estado de la última llamada a la API desde la ficha (#54). */
    private val remoto = MutableStateFlow<EstadoRemoto>(EstadoRemoto.Inactivo)

    /** Motivo a mostrar si el activo desaparece de Room por una baja que informó el servidor. */
    private var motivoAusencia: String? = null

    private var observacion: Job? = null

    init {
        observarActivo()
    }

    /**
     * Se suscribe al [kotlinx.coroutines.flow.Flow] emitido por Room para mantener los datos de la ficha
     * sincronizados en tiempo real si el activo es modificado desde otra pantalla o por sincronización remota.
     */
    private fun observarActivo() {
        observacion = viewModelScope.launch {
            combine(
                obtenerActivoPorIdUseCase(assetId),
                savedStateHandle.getStateFlow<String?>(KEY_BORRADOR_OBSERVACIONES, null),
                guardandoObservaciones,
                eliminando,
                remoto
            ) { asset, borrador, guardando, borrando, estadoRemoto ->
                EstadoFicha(asset, borrador, guardando, borrando, estadoRemoto)
            }
                .catch { error ->
                    _uiState.value = AssetDetailUiState.Error(
                        mensaje = error.localizedMessage ?: "Error al consultar el activo en la base de datos"
                    )
                }
                .collect { (asset, borrador, guardando, borrando, estadoRemoto) ->
                    if (asset == null && (borrando || bajaCompletada)) {
                        // Lo ocultó nuestra propia baja lógica: se mantiene la última ficha
                        // mientras la pantalla navega atrás, en lugar de mostrar "no existe".
                        val actual = _uiState.value
                        if (actual is AssetDetailUiState.Success) {
                            _uiState.value = actual.copy(isDeleting = true)
                        }
                    } else if (asset == null) {
                        // Mientras "Reintentar" consulta el servidor se mantiene el Loading.
                        if (_uiState.value !is AssetDetailUiState.Loading || estadoRemoto !is EstadoRemoto.Cargando) {
                            _uiState.value = AssetDetailUiState.Error(
                                mensaje = motivoAusencia ?: "El activo con ID $assetId no existe o fue dado de baja."
                            )
                        }
                    } else {
                        val guardadas = asset.observations.orEmpty()
                        // Sin cambios pendientes: se suelta el borrador para que el campo siga a Room.
                        if (borrador != null && borrador == guardadas) {
                            savedStateHandle[KEY_BORRADOR_OBSERVACIONES] = null
                        }
                        _uiState.value = AssetDetailUiState.Success(
                            asset = asset,
                            isDeleting = borrando,
                            observacionesDraft = borrador ?: guardadas,
                            isSavingObservaciones = guardando,
                            remoto = estadoRemoto
                        )
                    }
                }
        }
    }

    // ------------------------------------------------ Sincronización remota (#54)

    /** "Actualizar desde servidor": `GET /assets/{id}` y aplicar la respuesta en Room. */
    fun actualizarDesdeServidor() {
        if (remoto.value is EstadoRemoto.Cargando || eliminando.value) return
        remoto.value = EstadoRemoto.Cargando(AccionRemota.DESCARGAR)
        viewModelScope.launch {
            remoto.value = when (val resultado = actualizarDesdeServidorUseCase(assetId)) {
                is Result.Success -> {
                    if (resultado.data == ResultadoDescarga.DADO_DE_BAJA) motivoAusencia = MENSAJE_BAJA_REMOTA
                    EstadoRemoto.Exito(AccionRemota.DESCARGAR, mensajeDescarga(resultado.data))
                }
                is Result.Error -> EstadoRemoto.Error(AccionRemota.DESCARGAR, resultado.message)
            }
        }
    }

    /** "Enviar al servidor": `POST`, `PUT` o `DELETE` según los cambios pendientes del activo. */
    fun enviarAlServidor() {
        if (remoto.value is EstadoRemoto.Cargando || eliminando.value) return
        remoto.value = EstadoRemoto.Cargando(AccionRemota.ENVIAR)
        viewModelScope.launch {
            remoto.value = when (val resultado = enviarAlServidorUseCase(assetId)) {
                is Result.Success -> EstadoRemoto.Exito(AccionRemota.ENVIAR, mensajeEnvio(resultado.data))
                is Result.Error -> EstadoRemoto.Error(AccionRemota.ENVIAR, resultado.message)
            }
        }
    }

    /**
     * Caso RDA-3: "Consultar categoría en el servidor". Lanza `GET /assets/resumen?category=` en
     * viewModelScope y mapea la respuesta a la jerarquía sellada EstadoRemoto (Cargando → Éxito/Error).
     */
    fun consultarResumenCategoria() {
        if (remoto.value is EstadoRemoto.Cargando || eliminando.value) return
        val categoria = (_uiState.value as? AssetDetailUiState.Success)?.asset?.category ?: return
        remoto.value = EstadoRemoto.Cargando(AccionRemota.RESUMEN_CATEGORIA)
        viewModelScope.launch {
            remoto.value = when (val resultado = consultarResumenCategoriaUseCase(categoria)) {
                is Result.Success -> EstadoRemoto.Exito(
                    AccionRemota.RESUMEN_CATEGORIA,
                    "En el servidor, ${resultado.data.categoria} tiene ${resultado.data.totalActivos} activos " +
                        "y ${resultado.data.totalUnidades} unidades."
                )
                is Result.Error -> EstadoRemoto.Error(AccionRemota.RESUMEN_CATEGORIA, resultado.message)
            }
        }
    }

    /** "Reintentar" del error remoto: repite la misma acción que falló. */
    fun reintentarRemoto() {
        when ((remoto.value as? EstadoRemoto.Error)?.accion) {
            AccionRemota.DESCARGAR -> actualizarDesdeServidor()
            AccionRemota.ENVIAR -> enviarAlServidor()
            AccionRemota.RESUMEN_CATEGORIA -> consultarResumenCategoria()
            null -> Unit
        }
    }

    /**
     * "Reintentar" de la pantalla de error: vuelve a observar Room si la lectura falló y pide el
     * activo al servidor, por si existe allá pero todavía no llegó a este teléfono.
     */
    fun reintentarCarga() {
        if (remoto.value is EstadoRemoto.Cargando) return
        motivoAusencia = null
        _uiState.value = AssetDetailUiState.Loading
        if (observacion?.isActive != true) observarActivo()
        remoto.value = EstadoRemoto.Cargando(AccionRemota.DESCARGAR)
        viewModelScope.launch {
            val resultado = actualizarDesdeServidorUseCase(assetId)
            // El motivo se fija antes de cambiar `remoto`, porque ese cambio hace que la
            // observación vuelva a evaluar la ficha y muestre este mensaje si el activo no está.
            motivoAusencia = when {
                resultado is Result.Error -> resultado.message
                (resultado as Result.Success).data == ResultadoDescarga.DADO_DE_BAJA -> MENSAJE_BAJA_REMOTA
                else -> null
            }
            remoto.value = when (resultado) {
                is Result.Success -> EstadoRemoto.Exito(AccionRemota.DESCARGAR, mensajeDescarga(resultado.data))
                is Result.Error -> EstadoRemoto.Inactivo
            }
            // Si el activo llegó a Room, la observación ya pasó a Success; si no, se explica por qué.
            if (_uiState.value is AssetDetailUiState.Loading) {
                _uiState.value = AssetDetailUiState.Error(
                    motivoAusencia ?: "El activo con ID $assetId no existe o fue dado de baja."
                )
            }
        }
    }

    private fun mensajeDescarga(resultado: ResultadoDescarga): String = when (resultado) {
        ResultadoDescarga.ACTUALIZADO -> "Ficha actualizada con los datos del servidor."
        ResultadoDescarga.CONSERVA_CAMBIOS_LOCALES -> "Tienes cambios sin enviar y son más recientes: se conservó tu versión."
        ResultadoDescarga.EN_REVISION -> "El servidor tiene una versión distinta: quedó para revisión manual."
        ResultadoDescarga.DADO_DE_BAJA -> MENSAJE_BAJA_REMOTA
    }

    private fun mensajeEnvio(resultado: ResultadoEnvio): String = when (resultado) {
        ResultadoEnvio.SIN_CAMBIOS -> "El activo ya estaba sincronizado con el servidor."
        ResultadoEnvio.CREADO -> "Activo registrado en el servidor (POST)."
        ResultadoEnvio.ACTUALIZADO -> "Cambios guardados en el servidor (PUT)."
        ResultadoEnvio.ELIMINADO -> "Baja confirmada por el servidor (DELETE)."
    }

    /** Actualiza el borrador de observaciones (limitado a [ValidadorActivo.MAX_OBSERVACIONES]). */
    fun onObservacionesChange(texto: String) {
        savedStateHandle[KEY_BORRADOR_OBSERVACIONES] = texto.take(ValidadorActivo.MAX_OBSERVACIONES)
    }

    /** Descarta el borrador y vuelve a mostrar las observaciones guardadas en Room. */
    fun descartarObservaciones() {
        savedStateHandle[KEY_BORRADOR_OBSERVACIONES] = null
    }

    /**
     * Guarda las observaciones físicas del hardware en Room y encola la actualización
     * (Offline-First) mediante [GuardarObservacionesUseCase]. Solo se escriben las observaciones:
     * el resto del activo no se toca. El SyncStatus nuevo llega solo porque la ficha observa Room.
     */
    fun guardarObservaciones() {
        val estado = _uiState.value as? AssetDetailUiState.Success ?: return
        if (guardandoObservaciones.value || !estado.hayCambiosObservaciones) return
        guardandoObservaciones.value = true
        viewModelScope.launch {
            try {
                when (val resultado = guardarObservacionesUseCase(assetId, estado.observacionesDraft)) {
                    is Result.Success -> {
                        // Se muestra el texto tal como quedó guardado (recortado) hasta que Room emita.
                        savedStateHandle[KEY_BORRADOR_OBSERVACIONES] = resultado.data.observations.orEmpty()
                        _eventos.send(ObservacionesEvento.Guardadas)
                        // "Guardar" también lo envía al servidor (PUT); si no hay red queda en la cola.
                        enviarAlServidor()
                    }
                    is Result.Error -> _eventos.send(ObservacionesEvento.Error(resultado.message))
                }
            } finally {
                guardandoObservaciones.value = false
            }
        }
    }

    /**
     * Baja lógica (Estrategia de Datos §3.c): el repositorio marca el activo PENDING_DELETE,
     * lo oculta de la UI y encola la baja; la fila se borra físicamente cuando el servidor confirma.
     *
     * Ignora toques repetidos mientras hay una baja en curso. Al terminar emite
     * [BajaEvento.Completada] para que la pantalla navegue atrás; si falla, [BajaEvento.Error]
     * y la ficha sigue visible.
     */
    fun eliminarActivo() {
        if (eliminando.value || bajaCompletada) return
        eliminando.value = true
        viewModelScope.launch {
            when (val resultado = eliminarActivoUseCase(assetId)) {
                is Result.Success -> {
                    bajaCompletada = true
                    // DELETE /assets/{id}: si falla (sin red), la baja ya está en la cola y se
                    // enviará sola; no impide salir de la ficha.
                    enviarAlServidorUseCase(assetId)
                    _eventosBaja.send(BajaEvento.Completada)
                }
                is Result.Error -> {
                    eliminando.value = false
                    _eventosBaja.send(BajaEvento.Error(resultado.message))
                }
            }
        }
    }

    /**
     * Factory que arma los casos de uso con el repositorio compartido del
     * [ec.edu.puce.scantech.di.AppContainer]; el ViewModel no crea Room ni Retrofit.
     */
    companion object {
        /** Clave del borrador en [SavedStateHandle]; `null` = sin cambios respecto a Room. */
        private const val KEY_BORRADOR_OBSERVACIONES = "observaciones_borrador"

        private const val MENSAJE_BAJA_REMOTA = "El servidor indica que este activo fue dado de baja."

        private data class EstadoFicha(
            val asset: Asset?,
            val borrador: String?,
            val guardando: Boolean,
            val borrando: Boolean,
            val remoto: EstadoRemoto
        )

        fun provideFactory(assetId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val repository = appContainer().assetRepository
                AssetDetailViewModel(
                    assetId = assetId,
                    obtenerActivoPorIdUseCase = ObtenerActivoPorIdUseCase(repository),
                    eliminarActivoUseCase = EliminarActivoUseCase(repository),
                    guardarObservacionesUseCase = GuardarObservacionesUseCase(repository),
                    actualizarDesdeServidorUseCase = ActualizarDesdeServidorUseCase(repository),
                    enviarAlServidorUseCase = EnviarAlServidorUseCase(repository),
                    savedStateHandle = createSavedStateHandle(),
                    consultarResumenCategoriaUseCase = ConsultarResumenCategoriaUseCase(repository)
                )
            }
        }
    }
}
