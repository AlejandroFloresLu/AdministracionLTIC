# Caso RDA-3 (Fase 2): Resiliencia ante la muerte del proceso – Diálogo "Dar de baja" en SavedStateHandle

**Rama:** `caso-muerte-proceso-rda3` (sale de `main` a249ad1; no se fusiona a `main`).

## Qué se pidió

Encontrar un estado de pantalla que se pierde ante la rotación o la muerte del proceso y blindarlo con `SavedStateHandle`.

En `main`, el diálogo de confirmación **"Dar de baja"** de la ficha técnica guardaba su visibilidad en `var showDeleteDialog by remember { mutableStateOf(false) }`. Si el usuario abría el diálogo y giraba la pantalla, o si Android mataba el proceso en segundo plano, el diálogo desaparecía. Ahora la fuente de verdad es el ViewModel, con `SavedStateHandle`.

## Cómo probarlo

1. Ejecutar la app, abrir la ficha de un activo y tocar **"Dar de baja"**: se abre el diálogo.
2. **Rotación:** girar el emulador. El diálogo sigue abierto.
3. **Muerte del proceso:**
   - Con el diálogo abierto, presionar **Home** (la app pasa a segundo plano).
   - En Android Studio, abrir **Logcat**, elegir el proceso de la app y tocar el botón **Terminate Application** (cuadrado rojo). También sirve la terminal: `adb shell am kill ec.edu.puce.scantech`.
   - Volver a la app desde Recientes. Android recrea la ficha y **el diálogo vuelve a aparecer abierto**.

**Captura:** ficha con el diálogo "Dar de baja" abierto después de volver de la muerte del proceso.
**Rótulo:** `Figura 1: Interfaz gráfica de la aplicación reflejando el comportamiento dinámico del caso asignado.`

## Archivos y líneas modificadas

| Archivo | Líneas | Cambio |
| --- | --- | --- |
| `ui/detail/AssetDetailViewModel.kt` | 180-198 | `dialogoBajaVisible` con `savedStateHandle.getStateFlow(KEY_DIALOGO_BAJA, false)`, eventos `mostrarDialogoBaja()` y `ocultarDialogoBaja()` |
| `ui/detail/AssetDetailViewModel.kt` | 301 | `eliminarActivo()` cierra el diálogo |
| `ui/detail/AssetDetailViewModel.kt` | 327 | Clave `KEY_DIALOGO_BAJA` |
| `ui/detail/AssetDetailScreen.kt` | 175-176, 198-200 | La pantalla (Stateful) lee el estado con `collectAsStateWithLifecycle()` y pasa valor y eventos |
| `ui/detail/AssetDetailScreen.kt` | 235-237 | `AssetDetailContent` (Stateless) recibe `mostrarDialogoBaja`, `onSolicitarBaja` y `onCancelarBaja` |
| `ui/detail/AssetDetailScreen.kt` | 272, 384-403 | Se elimina el `remember { mutableStateOf(false) }`; el diálogo usa el estado recibido |
| `test/.../AssetDetailViewModelRemotoTest.kt` | prueba nueva | `elDialogoDeBajaSobreviveALaMuerteDelProceso` (recrea el ViewModel con el estado guardado) |

## Código clave (anexo)

```kotlin
// AssetDetailViewModel.kt
val dialogoBajaVisible: StateFlow<Boolean> = savedStateHandle.getStateFlow(KEY_DIALOGO_BAJA, false)

fun mostrarDialogoBaja() {
    savedStateHandle[KEY_DIALOGO_BAJA] = true
}

fun ocultarDialogoBaja() {
    savedStateHandle[KEY_DIALOGO_BAJA] = false
}

companion object {
    const val KEY_DIALOGO_BAJA = "detalle_dialogo_baja_visible"
}
```

```kotlin
// AssetDetailScreen.kt (Stateful): antes era  var showDeleteDialog by remember { mutableStateOf(false) }
val dialogoBajaVisible by viewModel.dialogoBajaVisible.collectAsStateWithLifecycle()

AssetDetailContent(
    // ...
    mostrarDialogoBaja = dialogoBajaVisible,
    onSolicitarBaja = viewModel::mostrarDialogoBaja,
    onCancelarBaja = viewModel::ocultarDialogoBaja
)
```

```kotlin
// AssetDetailScreen.kt (Stateless)
if (mostrarDialogoBaja) {
    AlertDialog(
        onDismissRequest = onCancelarBaja,
        title = { Text(text = "Dar de baja activo") },
        text = { Text(text = "¿Estás seguro de que deseas dar de baja el activo '${asset.name}'? ...") },
        confirmButton = {
            Button(
                onClick = { onDeleteConfirmed() },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) { Text(text = "Dar de baja") }
        },
        dismissButton = {
            TextButton(onClick = onCancelarBaja) { Text(text = "Cancelar") }
        }
    )
}
```

## Pregunta teórica probable y respuesta (≤150 palabras)

**¿Qué diferencia hay entre sobrevivir a un cambio de configuración y sobrevivir a la muerte del proceso, y por qué `SavedStateHandle` cubre ambos casos?**

Al girar la pantalla, Android destruye y recrea la Activity, pero el `ViewModel` sigue vivo en el `ViewModelStore`; un `remember` simple, en cambio, se pierde porque vive en la composición. En la muerte del proceso, el sistema elimina la app completa para liberar memoria: desaparecen la Activity, la composición y también el ViewModel. Lo único que sobrevive es el `Bundle` de estado que Android guarda antes. `SavedStateHandle` es un mapa clave-valor respaldado por ese Bundle: lo que el ViewModel escribe ahí se restaura al recrear la pantalla, y `getStateFlow` lo expone como flujo reactivo. Por eso el diálogo "Dar de baja", ahora en `SavedStateHandle`, sigue abierto tras rotar y tras `am kill`. Solo conviene guardar ahí datos pequeños y primitivos; los datos del negocio viven en Room. *(132 palabras)*
