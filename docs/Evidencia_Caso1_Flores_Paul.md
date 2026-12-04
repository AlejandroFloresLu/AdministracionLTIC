# Evidencia Caso 1 — Fase 2: Estados Tipados de Red/Sincronización con `sealed class` y `when` Exhaustivo

## 1. Archivos Modificados / Creados

- [SyncUiState.kt](file:///c:/Users/ASUS/Documents/Proyectos%20Personales/Proyecto%20Programación%20Móvil%20Final/AdministracionLTIC/app/src/main/java/ec/edu/puce/scantech/ui/inventory/SyncUiState.kt) *(Nuevo)*: Jerarquía cerrada `sealed class SyncUiState` con `Idle`, `Loading`, `Success(val summary: SyncSummary)` y `Error(val message: String)`.
- [InventoryViewModel.kt](file:///c:/Users/ASUS/Documents/Proyectos%20Personales/Proyecto%20Programación%20Móvil%20Final/AdministracionLTIC/app/src/main/java/ec/edu/puce/scantech/ui/inventory/InventoryViewModel.kt): Exposición de `syncUiState: StateFlow<SyncUiState>` y ejecución en `viewModelScope` con `Dispatchers.IO` transicionando `Idle` → `Loading` → `Success` / `Error`.
- [InventoryDashboardScreen.kt](file:///c:/Users/ASUS/Documents/Proyectos%20Personales/Proyecto%20Programación%20Móvil%20Final/AdministracionLTIC/app/src/main/java/ec/edu/puce/scantech/ui/inventory/InventoryDashboardScreen.kt): Recolección con `collectAsStateWithLifecycle()` y componente `SyncStatusBanner` con `when` exhaustivo sin `else`, mostrando `CircularProgressIndicator` en `Loading`, resumen en `Success` y banner con mensaje y botón **Reintentar** en `Error`.
- [AssetDetailScreen.kt](file:///c:/Users/ASUS/Documents/Proyectos%20Personales/Proyecto%20Programación%20Móvil%20Final/AdministracionLTIC/app/src/main/java/ec/edu/puce/scantech/ui/detail/AssetDetailScreen.kt): Estandarización a `CircularProgressIndicator` en el estado `EstadoRemoto.Cargando` de `SincronizacionRemotaCard`.
- [ApiSimuladaInterceptor.kt](file:///c:/Users/ASUS/Documents/Proyectos%20Personales/Proyecto%20Programación%20Móvil%20Final/AdministracionLTIC/app/src/main/java/ec/edu/puce/scantech/data/remote/simulada/ApiSimuladaInterceptor.kt): Simulación de latencia antes de evaluar `hayRed()` para que `Loading` sea observable antes de `Error` en modo avión.
- [strings.xml](file:///c:/Users/ASUS/Documents/Proyectos%20Personales/Proyecto%20Programación%20Móvil%20Final/AdministracionLTIC/app/src/main/res/values/strings.xml): Recursos `sync_in_progress` y `dismiss_action`.
- [InventoryViewModelTest.kt](file:///c:/Users/ASUS/Documents/Proyectos%20Personales/Proyecto%20Programación%20Móvil%20Final/AdministracionLTIC/app/src/test/java/ec/edu/puce/scantech/ui/inventory/InventoryViewModelTest.kt): Pruebas unitarias para la máquina de estados `SyncUiState`.

---

## 2. Instrucciones para la Captura de Pantalla (Evidencia)

1. Ejecute la aplicación en el emulador **Android API 36** desde Android Studio.
2. En la pantalla principal (**Catálogo ScanTech**), active el **Modo Avión** (o desconecte Wi-Fi/datos móviles del emulador).
3. Pulse el icono de **Sincronizar ahora** (flechas circulares en la `TopAppBar`).
4. Observará brevemente la tarjeta de carga con `CircularProgressIndicator` (`"Sincronizando inventario con el servidor…"`) y enseguida la tarjeta semántica de error (`errorContainer`) con el mensaje `"Sin conexión con el servidor. Los cambios se enviarán más tarde."` y el botón **Reintentar**.
5. Tome captura completa de Android Studio mostrando el emulador con el banner de `SyncUiState.Error` visible.
   - **Rótulo obligatorio en el PDF:** `Figura 1: Interfaz en Compose renderizando estado tipado de sealed class bajo UDF.`

---

## 3. Anexo de Código Modificado (Texto Plano para el PDF)

### `SyncUiState.kt`
```kotlin
@Immutable
sealed class SyncUiState {
    data object Idle : SyncUiState()
    data object Loading : SyncUiState()
    data class Success(val summary: SyncSummary) : SyncUiState()
    data class Error(val message: String) : SyncUiState()
}
```

### `InventoryViewModel.kt`
```kotlin
private val _syncUiState = MutableStateFlow<SyncUiState>(SyncUiState.Idle)
val syncUiState: StateFlow<SyncUiState> = _syncUiState.asStateFlow()

fun sincronizarAhora() {
    val ejecutarSync = sincronizarActivosUseCase
    if (ejecutarSync != null) {
        if (_syncUiState.value is SyncUiState.Loading) return
        _syncUiState.value = SyncUiState.Loading
        viewModelScope.launch {
            val resultado = try {
                withContext(ioDispatcher) { ejecutarSync.invoke() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.Error(e.message ?: "No se pudo sincronizar", e)
            }
            _syncUiState.value = when (resultado) {
                is Result.Success -> SyncUiState.Success(resultado.data)
                is Result.Error -> SyncUiState.Error(resultado.message)
            }
        }
        return
    }
    ...
}
```

### `InventoryDashboardScreen.kt`
```kotlin
val syncUiState by viewModel.syncUiState.collectAsStateWithLifecycle()

@Composable
fun SyncStatusBanner(
    syncUiState: SyncUiState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (syncUiState) {
        is SyncUiState.Idle -> Unit
        is SyncUiState.Loading -> ElevatedCard(modifier = modifier) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Text(text = stringResource(R.string.sync_in_progress))
            }
        }
        is SyncUiState.Success -> Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = modifier
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudDone,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = if (syncUiState.summary.rejected.isNotEmpty()) {
                        stringResource(
                            R.string.sync_done_with_review,
                            syncUiState.summary.sent,
                            syncUiState.summary.received,
                            syncUiState.summary.rejected.size
                        )
                    } else {
                        stringResource(
                            R.string.sync_done,
                            syncUiState.summary.sent,
                            syncUiState.summary.received
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Clear,
                        contentDescription = stringResource(R.string.dismiss_action),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        is SyncUiState.Error -> Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = modifier
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 6.dp)) {
                Text(text = syncUiState.message, style = MaterialTheme.typography.bodyMedium)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss_action)) }
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry_button)) }
                }
            }
        }
    }
}
```

---

## 4. Respuesta a la Pregunta Teórica (130 palabras / máx. 150)

Modelar estados de interfaz con booleanos sueltos (`isLoading`, `hasError`, `isSuccess`) produce una explosión combinatoria donde pueden coexistir valores contradictorios al mismo tiempo, como carga y error activos simultáneamente, generando inconsistencias visuales y código defensivo frágil.

En cambio, una `sealed class` en Kotlin define una jerarquía cerrada de estados finitos y mutuamente excluyentes (`Idle`, `Loading`, `Success`, `Error`). En cada instante existe exactamente un estado válido que encapsula únicamente sus propios datos, eliminando combinaciones imposibles y riesgos de nulabilidad.

Al combinarla con un bloque `when` exhaustivo en Jetpack Compose sobre el flujo recolectado con `collectAsStateWithLifecycle()`, el compilador exige contemplar todas las subclases posibles sin depender de ramas `else`. Si se incorpora un nuevo estado, la compilación advierte de inmediato en qué vista falta renderizarlo, garantizando una interfaz determinista bajo el patrón UDF.
