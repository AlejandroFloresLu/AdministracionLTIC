# Caso RDA-3 (Fase 2): Consulta reactiva en Room – Filtro "Solo pendientes de sincronizar"

**Rama:** `caso-filtro-pendientes-rda3` (sale de `main` a249ad1; no se fusiona a `main`).

## Qué se pidió

Agregar al catálogo un filtro que muestre solo los activos con cambios locales que el servidor todavía no confirmó. La lista debe reaccionar sola a los cambios de la base (Room como fuente única de verdad), sin recargar la pantalla.

## Cómo probarlo

1. Ejecutar la app (▶ Run) y abrir el catálogo.
2. Crear un activo nuevo (queda "Pendiente Crear").
3. Activar el switch **"Solo pendientes de sincronizar"**: desaparecen los activos sincronizados.
4. Tocar **Sincronizar** (arriba): al sincronizarse, el activo sale solo de la lista filtrada, sin recargar.
5. Girar la pantalla: el switch sigue activado (SavedStateHandle).

**Captura:** catálogo con el switch activado mostrando solo activos "Pendiente".
**Rótulo:** `Figura 1: Interfaz gráfica de la aplicación reflejando el comportamiento dinámico del caso asignado.`

## Archivos y líneas modificadas

| Archivo | Líneas | Cambio |
| --- | --- | --- |
| `data/local/dao/AssetDao.kt` | 52-70 | Nueva consulta `observePendingAssets` con `syncStatus != 'SYNCED'`, devuelve `Flow` (sin `suspend`) |
| `domain/repository/AssetRepository.kt` | 69-75 | Contrato `observePendingAssets` en el dominio |
| `data/repository/AssetRepositoryImpl.kt` | 68-73 | Implementación que llama al DAO y mapea a dominio |
| `domain/usecase/ObtenerActivosPendientesUseCase.kt` | archivo nuevo | Caso de uso de una sola acción |
| `ui/inventory/InventoryViewModel.kt` | 55, 119-124, 147-163, 183-186, 203-205, 210, factory | Estado `soloPendientes` en `SavedStateHandle`, `flatMapLatest` que elige el flujo, evento `onSoloPendientesChange` |
| `ui/inventory/InventoryDashboardScreen.kt` | 99, 214-221, 642-664 | Lectura con `collectAsStateWithLifecycle()` y composable Stateless `SoloPendientesSwitch` |
| `res/values/strings.xml` | final | Texto `filter_pending_only` |
| `test/.../InventoryViewModelTest.kt` | nueva prueba | `elSwitchSoloPendientesFiltraLosSincronizados` |

## Código clave (anexo)

```kotlin
// AssetDao.kt
@Query(
    """
    SELECT * FROM assets
    WHERE deletedAt IS NULL
      AND syncStatus != 'SYNCED'
      AND (:category IS NULL OR category = :category COLLATE NOCASE)
      AND (:query = ''
           OR name LIKE '%' || :query || '%' ESCAPE '\'
           OR qrCode LIKE '%' || :query || '%' ESCAPE '\'
           OR technicalSpecs LIKE '%' || :query || '%' ESCAPE '\')
    ORDER BY name COLLATE NOCASE ASC, id ASC
    """
)
abstract fun observePendingAssets(query: String, category: String?): Flow<List<AssetEntity>>
```

```kotlin
// AssetRepositoryImpl.kt
override fun observePendingAssets(query: String, category: String?): Flow<List<Asset>> =
    assetDao.observePendingAssets(
        query = AssetDao.escaparLike(query.trim()),
        category = category?.takeIf { it.isNotBlank() }
    ).map { it.toDomain() }
```

```kotlin
// InventoryViewModel.kt
val soloPendientes: StateFlow<Boolean> =
    savedStateHandle.getStateFlow(KEY_SOLO_PENDIENTES, false)

val uiState: StateFlow<InventoryUiState> =
    combine(textoConDebounce, selectedCategory, soloPendientes, reintentos) { texto, categoria, pendientes, _ ->
        Filtro(texto = texto, categoria = categoria.takeUnless { it.equals(CATEGORIA_TODAS, ignoreCase = true) }, soloPendientes = pendientes)
    }
        .flatMapLatest { filtro ->
            val fuente = if (filtro.soloPendientes) {
                obtenerActivosPendientesUseCase(query = filtro.texto, category = filtro.categoria)
            } else {
                obtenerActivosUseCase(query = filtro.texto, category = filtro.categoria)
            }
            fuente.map<List<Asset>, InventoryUiState> { InventoryUiState.Success(activos = it, hayFiltros = filtro.activo) }
                .catch { e -> emit(InventoryUiState.Error(e.message ?: "No se pudo leer el inventario local")) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InventoryUiState.Loading)

fun onSoloPendientesChange(activo: Boolean) {
    savedStateHandle[KEY_SOLO_PENDIENTES] = activo
}
```

```kotlin
// InventoryDashboardScreen.kt (Stateless)
@Composable
fun SoloPendientesSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text = stringResource(R.string.filter_pending_only), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
```

## Pregunta teórica probable y respuesta (≤150 palabras)

**¿Por qué un DAO que devuelve `Flow` no se declara `suspend`, y cómo convierte a Room en la fuente única de verdad de la interfaz?**

Una función `suspend` entrega un único resultado y termina, mientras que un `Flow` es un flujo frío que emite muchos valores en el tiempo. Room genera para el `Flow` un observador de la tabla: cada vez que algo cambia en `assets`, vuelve a ejecutar la consulta en un hilo de fondo y emite la lista nueva, por eso no necesita `suspend`. La interfaz nunca pide datos a la red; solo observa Room. Cuando la sincronización con Retrofit actualiza la base, la consulta reacciona y el catálogo se redibuja solo. Así hay una sola fuente de verdad: lo que está en Room es lo que ve el usuario, con o sin internet. En el ViewModel, `flatMapLatest` cancela la consulta anterior al cambiar el filtro y se suscribe a la nueva, evitando resultados mezclados. *(119 palabras)*
