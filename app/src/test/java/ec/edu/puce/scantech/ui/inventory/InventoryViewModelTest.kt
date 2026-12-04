package ec.edu.puce.scantech.ui.inventory

import androidx.lifecycle.SavedStateHandle
import ec.edu.puce.scantech.domain.Result
import ec.edu.puce.scantech.domain.model.Asset
import ec.edu.puce.scantech.domain.repository.AssetRepository
import ec.edu.puce.scantech.domain.repository.SyncSummary
import ec.edu.puce.scantech.domain.usecase.ObtenerActivosUseCase
import ec.edu.puce.scantech.domain.usecase.ObtenerResumenInventarioUseCase
import ec.edu.puce.scantech.domain.usecase.SincronizarActivosUseCase
import ec.edu.puce.scantech.domain.usecase.SincronizarAhoraUseCase
import ec.edu.puce.scantech.domain.sync.EstadoSincronizacion
import ec.edu.puce.scantech.domain.sync.ProgramadorSync
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ec.edu.puce.scantech.domain.sync.MonitorConectividad
import ec.edu.puce.scantech.domain.usecase.ObservarConexionUseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InventoryViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var repo: RepositorioFalso
    private lateinit var programador: ProgramadorFalso
    private val monitor = MonitorFalso()
    private lateinit var vm: InventoryViewModel

    @Before
    fun preparar() {
        Dispatchers.setMain(dispatcher)
        repo = RepositorioFalso()
        programador = ProgramadorFalso()
        vm = InventoryViewModel(
            SavedStateHandle(),
            ObtenerActivosUseCase(repo),
            ObtenerResumenInventarioUseCase(repo, dispatcher),
            SincronizarAhoraUseCase(programador),
            ObservarConexionUseCase(monitor)
        )
    }

    @After
    fun limpiar() {
        Dispatchers.resetMain()
    }

    /** #15: sin internet, hayConexion pasa a false para mostrar el aviso; al volver, a true. */
    @Test
    fun hayConexionSigueAlMonitorDeRed() = runTest(dispatcher) {
        val recolector = launch { vm.hayConexion.collect {} }
        runCurrent()
        assertEquals(true, vm.hayConexion.value)

        monitor.conectado.value = false
        runCurrent()
        assertEquals(false, vm.hayConexion.value)

        monitor.conectado.value = true
        runCurrent()
        assertEquals(true, vm.hayConexion.value)
        recolector.cancel()
    }

    @Test
    fun escribirRapidoSoloConsultaRoomConElUltimoTextoTrasElDebounce() = runTest(dispatcher) {
        observar()
        advanceUntilIdle()
        repo.consultas.clear()

        vm.onSearchQueryChange("l")
        advanceTimeBy(100)
        vm.onSearchQueryChange("la")
        advanceTimeBy(100)
        vm.onSearchQueryChange("lap")
        advanceTimeBy(InventoryViewModel.DEBOUNCE_BUSQUEDA_MS - 1)
        runCurrent()
        assertTrue("no debe consultar antes de que termine el debounce", repo.consultas.isEmpty())

        advanceUntilIdle()
        assertEquals(listOf("lap" to null), repo.consultas)
    }

    @Test
    fun laCategoriaSeAplicaSinDebounceYTodosQuitaElFiltro() = runTest(dispatcher) {
        observar()
        advanceUntilIdle()

        vm.onCategorySelect("Laptops")
        runCurrent()
        assertEquals("" to "Laptops", repo.consultas.last())

        vm.onCategorySelect(InventoryViewModel.CATEGORIA_TODAS)
        runCurrent()
        assertEquals("" to null, repo.consultas.last())
    }

    @Test
    fun borrarLaBusquedaSeAplicaAlInstante() = runTest(dispatcher) {
        observar()
        vm.onSearchQueryChange("dell")
        advanceUntilIdle()

        vm.clearSearchQuery()
        runCurrent()

        assertEquals("" to null, repo.consultas.last())
    }

    @Test
    fun laListaSeActualizaSolaCuandoCambiaLaBase() = runTest(dispatcher) {
        observar()
        advanceUntilIdle()
        val consultasAntes = repo.consultas.size
        assertEquals(emptyList<Asset>(), (vm.uiState.value as InventoryUiState.Success).activos)

        repo.base.value = listOf(activo("LTIC-000001", "Laptop Dell"))
        runCurrent()

        assertEquals(
            listOf("LTIC-000001"),
            (vm.uiState.value as InventoryUiState.Success).activos.map { it.qrCode }
        )
        // la actualización llegó por el Flow, sin volver a consultar
        assertEquals(consultasAntes, repo.consultas.size)
    }

    @Test
    fun elFiltradoLoHaceElRepositorioNoLaMemoria() = runTest(dispatcher) {
        repo.base.value = listOf(activo("LTIC-000001", "Laptop Dell"), activo("LTIC-000002", "Switch Cisco"))
        observar()

        vm.onSearchQueryChange("  cisco ")
        advanceUntilIdle()

        assertEquals("cisco" to null, repo.consultas.last())
        assertEquals(
            listOf("LTIC-000002"),
            (vm.uiState.value as InventoryUiState.Success).activos.map { it.qrCode }
        )
    }

    @Test
    fun unErrorDeLecturaSeMuestraYReintentarVuelveAConsultar() = runTest(dispatcher) {
        repo.fallar = true
        observar()
        advanceUntilIdle()
        assertTrue(vm.uiState.value is InventoryUiState.Error)

        repo.fallar = false
        vm.reintentar()
        advanceUntilIdle()

        assertTrue(vm.uiState.value is InventoryUiState.Success)
    }

    @Test
    fun arrancaEnLoadingYLuegoMuestraLosDatosDeLaBase() = runTest(dispatcher) {
        repo.base.value = listOf(activo("LTIC-000001", "Laptop Dell"))
        assertEquals(InventoryUiState.Loading, vm.uiState.value)

        observar()
        advanceUntilIdle()

        val estado = vm.uiState.value as InventoryUiState.Success
        assertEquals(listOf("LTIC-000001"), estado.activos.map { it.qrCode })
        assertEquals(false, estado.hayFiltros)
    }

    @Test
    fun inventarioVacioSinFiltrosNoSeConfundeConSinResultados() = runTest(dispatcher) {
        observar()
        advanceUntilIdle()
        val vacio = vm.uiState.value as InventoryUiState.Success
        assertTrue(vacio.activos.isEmpty())
        assertEquals("sin filtros: el inventario está vacío", false, vacio.hayFiltros)

        repo.base.value = listOf(activo("LTIC-000001", "Laptop Dell"))
        vm.onSearchQueryChange("cisco")
        advanceUntilIdle()
        val sinResultados = vm.uiState.value as InventoryUiState.Success
        assertTrue(sinResultados.activos.isEmpty())
        assertEquals("con filtro: no hay coincidencias", true, sinResultados.hayFiltros)

        vm.limpiarFiltros()
        advanceUntilIdle()
        val todo = vm.uiState.value as InventoryUiState.Success
        assertEquals(false, todo.hayFiltros)
        assertEquals(1, todo.activos.size)
    }

    @Test
    fun soloElegirCategoriaTambienCuentaComoFiltro() = runTest(dispatcher) {
        observar()
        vm.onCategorySelect("Servidores")
        advanceUntilIdle()

        assertEquals(true, (vm.uiState.value as InventoryUiState.Success).hayFiltros)
    }

    /** `uiState` usa WhileSubscribed: hace falta un suscriptor para que consulte. */
    private fun TestScope.observar() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
    }

    // ------------------------------------------------ Sincronización manual (#37)

    @Test
    fun elBotonDisparaLaSincronizacionManualYMuestraSuResultado() = runTest(dispatcher) {
        advanceUntilIdle()

        vm.sincronizarAhora()
        programador.estado.value = EstadoSincronizacion.EnCurso
        runCurrent()
        assertTrue(vm.estadoSync.value.enProgreso)

        val resultado = EstadoSincronizacion.Completada(enviadas = 2, recibidas = 1, enRevision = 0, ronda = "r1")
        programador.estado.value = resultado
        runCurrent()

        assertEquals(1, programador.manuales)
        assertEquals(resultado, vm.resultadoSync.value)

        vm.resultadoSyncMostrado()
        assertEquals(null, vm.resultadoSync.value)
    }

    @Test
    fun noSeAnunciaElResultadoDeUnaRondaAnteriorAlTocarElBoton() = runTest(dispatcher) {
        programador.estado.value = EstadoSincronizacion.Completada(1, 0, 0, ronda = "vieja")
        advanceUntilIdle()
        assertEquals("sin tocar el botón no hay aviso", null, vm.resultadoSync.value)

        vm.sincronizarAhora()
        runCurrent()
        assertEquals(null, vm.resultadoSync.value)

        programador.estado.value = EstadoSincronizacion.Fallida("HTTP 400", ronda = "nueva")
        runCurrent()
        assertEquals(EstadoSincronizacion.Fallida("HTTP 400", ronda = "nueva"), vm.resultadoSync.value)
    }

    @Test
    fun tocarElBotonMientrasSincronizaNoDisparaOtraRonda() = runTest(dispatcher) {
        programador.estado.value = EstadoSincronizacion.EnEspera
        advanceUntilIdle()

        vm.sincronizarAhora()

        assertEquals(0, programador.manuales)
    }

    @Test
    fun syncUiStateTransicionaDeIdleALoadingYSuccess() = runTest(dispatcher) {
        val respuesta = CompletableDeferred<Result<SyncSummary>>()
        repo.syncHandler = { respuesta.await() }
        val vmConSync = InventoryViewModel(
            SavedStateHandle(),
            ObtenerActivosUseCase(repo),
            ObtenerResumenInventarioUseCase(repo, dispatcher),
            SincronizarAhoraUseCase(programador),
            ObservarConexionUseCase(monitor),
            SincronizarActivosUseCase(repo),
            dispatcher
        )

        assertEquals(SyncUiState.Idle, vmConSync.syncUiState.value)

        vmConSync.sincronizarAhora()
        runCurrent()
        assertEquals(SyncUiState.Loading, vmConSync.syncUiState.value)

        val resumen = SyncSummary(sent = 1, rejected = emptyList(), received = 6, needsReview = emptyList())
        respuesta.complete(Result.Success(resumen))
        advanceUntilIdle()

        assertEquals(SyncUiState.Success(resumen), vmConSync.syncUiState.value)
    }

    @Test
    fun syncUiStateEmiteErrorCuandoFallaLaRed() = runTest(dispatcher) {
        repo.syncHandler = { Result.Error("Sin conexión con el servidor.") }
        val vmConSync = InventoryViewModel(
            SavedStateHandle(),
            ObtenerActivosUseCase(repo),
            ObtenerResumenInventarioUseCase(repo, dispatcher),
            SincronizarAhoraUseCase(programador),
            ObservarConexionUseCase(monitor),
            SincronizarActivosUseCase(repo),
            dispatcher
        )

        vmConSync.sincronizarAhora()
        advanceUntilIdle()

        assertEquals(SyncUiState.Error("Sin conexión con el servidor."), vmConSync.syncUiState.value)
    }

    private class MonitorFalso : MonitorConectividad {
        val conectado = MutableStateFlow(true)
        override fun observarConexion(): Flow<Boolean> = conectado
    }

    private class ProgramadorFalso : ProgramadorSync {
        val estado = MutableStateFlow<EstadoSincronizacion>(EstadoSincronizacion.Inactiva)
        var manuales = 0

        override fun programarPeriodica() = Unit
        override fun programarTrasGuardar() = Unit
        override fun sincronizarAhora() {
            manuales++
        }
        override fun observarSincronizacionManual(): Flow<EstadoSincronizacion> = estado
    }

    private fun activo(qr: String, nombre: String) = Asset(
        id = qr,
        qrCode = qr,
        name = nombre,
        category = "Laptops",
        technicalSpecs = "",
        block = "A",
        shelf = "1",
        locker = "1",
        units = 1
    )

    /** Simula Room: un Flow que vuelve a emitir cuando cambia [base] y filtra como el DAO. */
    private class RepositorioFalso : AssetRepository {
        val base = MutableStateFlow<List<Asset>>(emptyList())
        val consultas = mutableListOf<Pair<String, String?>>()
        var fallar = false
        var syncHandler: suspend () -> Result<SyncSummary> = {
            Result.Success(SyncSummary(0, emptyList(), 0, emptyList()))
        }

        override fun observeAssets(query: String, category: String?): Flow<List<Asset>> {
            consultas += query to category
            if (fallar) return flow { throw IllegalStateException("disco lleno") }
            return base.map { lista ->
                lista.filter {
                    (category == null || it.category.equals(category, ignoreCase = true)) &&
                        (query.isEmpty() || it.name.contains(query, ignoreCase = true))
                }
            }
        }

        override fun observeById(id: String): Flow<Asset?> = error("no usado")
        override fun observePendingCount(): Flow<Int> = error("no usado")
        override suspend fun getByQrCode(qrCode: String): Result<Asset> = error("no usado")
        override suspend fun existsQrCode(qrCode: String, excludeId: String?): Result<Boolean> = error("no usado")
        override suspend fun create(asset: Asset): Result<Asset> = error("no usado")
        override suspend fun update(asset: Asset): Result<Asset> = error("no usado")
        override suspend fun updateObservations(id: String, observations: String?): Result<Asset> = error("no usado")
        override suspend fun delete(id: String): Result<Unit> = error("no usado")
        override suspend fun sync(): Result<SyncSummary> = syncHandler()
    }
}
