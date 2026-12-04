package ec.edu.puce.scantech.ui.detail

import androidx.lifecycle.SavedStateHandle
import ec.edu.puce.scantech.domain.Result
import ec.edu.puce.scantech.domain.model.Asset
import ec.edu.puce.scantech.domain.repository.AssetRepository
import ec.edu.puce.scantech.domain.repository.ResultadoDescarga
import ec.edu.puce.scantech.domain.repository.ResultadoEnvio
import ec.edu.puce.scantech.domain.repository.SyncSummary
import ec.edu.puce.scantech.domain.usecase.ActualizarDesdeServidorUseCase
import ec.edu.puce.scantech.domain.usecase.EliminarActivoUseCase
import ec.edu.puce.scantech.domain.usecase.EnviarAlServidorUseCase
import ec.edu.puce.scantech.domain.usecase.GuardarObservacionesUseCase
import ec.edu.puce.scantech.domain.usecase.ObtenerActivoPorIdUseCase
import ec.edu.puce.scantech.domain.usecase.activoDePrueba
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ec.edu.puce.scantech.domain.usecase.ConsultarResumenCategoriaUseCase
import ec.edu.puce.scantech.domain.model.ResumenCategoria

/** Módulo de Detalle con sincronización remota (#54): Loading / Éxito / Error y Reintentar. */
@OptIn(ExperimentalCoroutinesApi::class)
class AssetDetailViewModelRemotoTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var repo: RepositorioRemotoFalso

    @Before
    fun preparar() {
        Dispatchers.setMain(dispatcher)
        repo = RepositorioRemotoFalso(activoDePrueba(id = "id-1"))
    }

    @After
    fun limpiar() {
        Dispatchers.resetMain()
    }

    private fun crearVm(handle: SavedStateHandle = SavedStateHandle()) = AssetDetailViewModel(
        assetId = "id-1",
        obtenerActivoPorIdUseCase = ObtenerActivoPorIdUseCase(repo),
        eliminarActivoUseCase = EliminarActivoUseCase(repo),
        guardarObservacionesUseCase = GuardarObservacionesUseCase(repo),
        actualizarDesdeServidorUseCase = ActualizarDesdeServidorUseCase(repo),
        enviarAlServidorUseCase = EnviarAlServidorUseCase(repo),
        savedStateHandle = handle,
        consultarResumenCategoriaUseCase = ConsultarResumenCategoriaUseCase(repo)
    )

    private val AssetDetailViewModel.remoto: EstadoRemoto
        get() = (uiState.value as AssetDetailUiState.Success).remoto

    @Test
    fun actualizarDesdeServidorPasaPorCargandoYTerminaEnExito() = runTest(dispatcher) {
        val vm = crearVm()
        advanceUntilIdle()
        val respuesta = CompletableDeferred<Result<ResultadoDescarga>>()
        repo.descarga = { respuesta.await() }

        vm.actualizarDesdeServidor()
        advanceUntilIdle()
        assertEquals(EstadoRemoto.Cargando(AccionRemota.DESCARGAR), vm.remoto)

        respuesta.complete(Result.Success(ResultadoDescarga.ACTUALIZADO))
        advanceUntilIdle()
        val estado = vm.remoto
        assertTrue(estado is EstadoRemoto.Exito && estado.accion == AccionRemota.DESCARGAR)
        assertEquals(1, repo.descargas)
    }

    @Test
    fun errorDeRedSeMuestraYReintentarRepiteLaMismaAccion() = runTest(dispatcher) {
        val vm = crearVm()
        advanceUntilIdle()
        repo.envio = { Result.Error("Sin conexión con el servidor.") }

        vm.enviarAlServidor()
        advanceUntilIdle()
        assertEquals(EstadoRemoto.Error(AccionRemota.ENVIAR, "Sin conexión con el servidor."), vm.remoto)

        repo.envio = { Result.Success(ResultadoEnvio.ACTUALIZADO) }
        vm.reintentarRemoto()
        advanceUntilIdle()
        assertTrue(vm.remoto is EstadoRemoto.Exito)
        assertEquals(2, repo.envios)
        assertEquals(0, repo.descargas)
    }

    /** Caso RDA-3: el nuevo endpoint pasa por Cargando y termina en Éxito con los totales. */
    @Test
    fun consultarCategoriaMuestraLosTotalesDelServidor() = runTest(dispatcher) {
        val vm = crearVm()
        advanceUntilIdle()

        vm.consultarResumenCategoria()
        advanceUntilIdle()

        assertEquals(
            EstadoRemoto.Exito(AccionRemota.RESUMEN_CATEGORIA, "En el servidor, Laptops tiene 3 activos y 7 unidades."),
            vm.remoto
        )
    }

    /** Caso RDA-3: si el endpoint falla, Reintentar repite la consulta de categoría. */
    @Test
    fun consultarCategoriaConErrorSePuedeReintentar() = runTest(dispatcher) {
        val vm = crearVm()
        advanceUntilIdle()
        repo.resumen = { Result.Error("El servidor no está disponible (HTTP 503). Inténtalo más tarde.") }

        vm.consultarResumenCategoria()
        advanceUntilIdle()
        assertEquals(AccionRemota.RESUMEN_CATEGORIA, (vm.remoto as EstadoRemoto.Error).accion)

        repo.resumen = { Result.Success(ResumenCategoria("Laptops", 1, 1)) }
        vm.reintentarRemoto()
        advanceUntilIdle()
        assertTrue(vm.remoto is EstadoRemoto.Exito)
    }

    @Test
    fun noLanzaDosLlamadasMientrasHayUnaEnCurso() = runTest(dispatcher) {
        val vm = crearVm()
        advanceUntilIdle()
        val respuesta = CompletableDeferred<Result<ResultadoDescarga>>()
        repo.descarga = { respuesta.await() }

        vm.actualizarDesdeServidor()
        vm.actualizarDesdeServidor()
        vm.enviarAlServidor()
        advanceUntilIdle()
        respuesta.complete(Result.Success(ResultadoDescarga.ACTUALIZADO))
        advanceUntilIdle()

        assertEquals(1, repo.descargas)
        assertEquals(0, repo.envios)
    }

    @Test
    fun guardarObservacionesTambienEnviaAlServidor() = runTest(dispatcher) {
        val vm = crearVm()
        advanceUntilIdle()

        vm.onObservacionesChange("Empaque abierto")
        advanceUntilIdle()
        vm.guardarObservaciones()
        advanceUntilIdle()

        assertEquals(1, repo.envios)
        assertTrue(vm.remoto is EstadoRemoto.Exito)
    }

    @Test
    fun bajaLlamaDeleteAntesDeSalir() = runTest(dispatcher) {
        val vm = crearVm()
        advanceUntilIdle()

        vm.eliminarActivo()
        advanceUntilIdle()

        assertEquals(1, repo.envios)
    }

    @Test
    fun reintentarCargaTraeElActivoDelServidorSiNoEstabaEnRoom() = runTest(dispatcher) {
        repo.visible.value = null
        val vm = crearVm()
        advanceUntilIdle()
        assertTrue(vm.uiState.value is AssetDetailUiState.Error)

        // El servidor sí lo tiene: al descargarlo, Room lo emite y la ficha pasa a Success.
        repo.descarga = {
            repo.visible.value = activoDePrueba(id = "id-1")
            Result.Success(ResultadoDescarga.ACTUALIZADO)
        }
        vm.reintentarCarga()
        advanceUntilIdle()

        assertTrue(vm.uiState.value is AssetDetailUiState.Success)
    }

    @Test
    fun reintentarCargaSinRedMuestraElMotivo() = runTest(dispatcher) {
        repo.visible.value = null
        val vm = crearVm()
        advanceUntilIdle()
        repo.descarga = { Result.Error("Sin conexión con el servidor.") }

        vm.reintentarCarga()
        advanceUntilIdle()

        assertEquals(AssetDetailUiState.Error("Sin conexión con el servidor."), vm.uiState.value)
    }

    @Test
    fun elBorradorDeObservacionesSobreviveAUnNuevoViewModel() = runTest(dispatcher) {
        val handle = SavedStateHandle()
        crearVm(handle).onObservacionesChange("Bisagra floja")
        advanceUntilIdle()

        // Simula la muerte del proceso: un ViewModel nuevo con el mismo SavedStateHandle.
        val restaurado = crearVm(handle)
        advanceUntilIdle()
        assertEquals("Bisagra floja", (restaurado.uiState.value as AssetDetailUiState.Success).observacionesDraft)
    }
}

/** Repositorio falso con respuestas remotas configurables por prueba. */
private class RepositorioRemotoFalso(activo: Asset) : AssetRepository {
    val visible = MutableStateFlow<Asset?>(activo)
    var descargas = 0
    var envios = 0
    var descarga: suspend () -> Result<ResultadoDescarga> = { Result.Success(ResultadoDescarga.ACTUALIZADO) }
    var envio: suspend () -> Result<ResultadoEnvio> = { Result.Success(ResultadoEnvio.ACTUALIZADO) }

    override suspend fun refreshFromServer(id: String): Result<ResultadoDescarga> {
        descargas++
        return descarga()
    }

    var resumen: suspend () -> Result<ResumenCategoria> = { Result.Success(ResumenCategoria("Laptops", 3, 7)) }

    override suspend fun fetchCategorySummary(category: String): Result<ResumenCategoria> = resumen()

    override suspend fun pushToServer(id: String): Result<ResultadoEnvio> {
        envios++
        return envio()
    }

    override suspend fun updateObservations(id: String, observations: String?): Result<Asset> {
        val actualizado = visible.value!!.copy(observations = observations)
        visible.value = actualizado
        return Result.Success(actualizado)
    }

    override suspend fun delete(id: String): Result<Unit> {
        visible.value = null
        return Result.Success(Unit)
    }

    override fun observeById(id: String): Flow<Asset?> = visible
    override fun observeAssets(query: String, category: String?): Flow<List<Asset>> = error("no usado")
    override fun observePendingCount(): Flow<Int> = error("no usado")
    override suspend fun getByQrCode(qrCode: String): Result<Asset> = error("no usado")
    override suspend fun existsQrCode(qrCode: String, excludeId: String?): Result<Boolean> = error("no usado")
    override suspend fun create(asset: Asset): Result<Asset> = error("no usado")
    override suspend fun update(asset: Asset): Result<Asset> = error("no usado")
    override suspend fun sync(): Result<SyncSummary> = error("no usado")
}
