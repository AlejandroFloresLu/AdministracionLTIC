# Caso RDA-3 (Fase 2): Estado de red sellado – `SinConexion` en la ficha técnica

**Rama:** `caso-estado-sin-conexion-rda3` (sale de `main` a249ad1; no se fusiona a `main`).

## Qué se pidió

La ficha técnica maneja la sincronización remota con la jerarquía cerrada `EstadoRemoto` (Inactivo, Cargando, Éxito, Error). Se pide distinguir la falta de internet de un error del servidor: agregar un estado nuevo `SinConexion` y mostrarlo con un mensaje propio y un botón **Reintentar**.

## Cómo probarlo

1. Ejecutar la app y abrir la ficha de un activo.
2. Activar el **modo avión** en el emulador (deslizar desde arriba → Modo avión).
3. Tocar **"Actualizar desde servidor"**: aparece el recuadro **"Sin conexión a internet. Tus cambios están guardados…"** con ícono de Wi-Fi tachado (color terciario), no el error rojo.
4. Quitar el modo avión y tocar **Reintentar**: aparece "Ficha actualizada con los datos del servidor."

**Captura:** ficha con el recuadro "Sin conexión" en modo avión.
**Rótulo:** `Figura 1: Interfaz gráfica de la aplicación reflejando el comportamiento dinámico del caso asignado.`

**Para la defensa:** al agregar `SinConexion`, el proyecto deja de compilar con el error `'when' expression must be exhaustive. Add the 'is SinConexion' branch` en `AssetDetailScreen.kt`. Eso demuestra la ventaja de la jerarquía sellada.

## Archivos y líneas modificadas

| Archivo | Líneas | Cambio |
| --- | --- | --- |
| `ui/detail/AssetDetailUiState.kt` | 76-82 | Nuevo estado `data class SinConexion(val accion: AccionRemota) : EstadoRemoto` |
| `ui/detail/AssetDetailViewModel.kt` | 165, 177 | Los errores pasan por `estadoDeError(...)` en lugar de crear `Error` directo |
| `ui/detail/AssetDetailViewModel.kt` | 181-192 | Función `estadoDeError`: `IOException` (sin red) → `SinConexion`; lo demás → `Error` |
| `ui/detail/AssetDetailViewModel.kt` | 195-200 | `reintentarRemoto()` también repite la acción desde `SinConexion` |
| `ui/detail/AssetDetailScreen.kt` | 509-535 | Rama nueva del `when` con `tertiaryContainer`, ícono `WifiOff` y botón Reintentar |
| `res/values/strings.xml` | final | Texto `remote_offline` |
| `test/.../AssetDetailViewModelRemotoTest.kt` | 2 pruebas nuevas | `sinRedSeMuestraSinConexionYReintentarFunciona`, `tiempoAgotadoSigueSiendoError` |

## Código clave (anexo)

```kotlin
// AssetDetailUiState.kt
sealed interface EstadoRemoto {
    data object Inactivo : EstadoRemoto
    data class Cargando(val accion: AccionRemota) : EstadoRemoto
    data class Exito(val accion: AccionRemota, val mensaje: String) : EstadoRemoto
    data class Error(val accion: AccionRemota, val mensaje: String) : EstadoRemoto

    /** Caso RDA-3: no hay internet; el servidor no falló, el teléfono no pudo llegar a él. */
    data class SinConexion(val accion: AccionRemota) : EstadoRemoto
}
```

```kotlin
// AssetDetailViewModel.kt
fun actualizarDesdeServidor() {
    if (remoto.value is EstadoRemoto.Cargando || eliminando.value) return
    remoto.value = EstadoRemoto.Cargando(AccionRemota.DESCARGAR)
    viewModelScope.launch {
        remoto.value = when (val resultado = actualizarDesdeServidorUseCase(assetId)) {
            is Result.Success -> EstadoRemoto.Exito(AccionRemota.DESCARGAR, mensajeDescarga(resultado.data))
            is Result.Error -> estadoDeError(AccionRemota.DESCARGAR, resultado)
        }
    }
}

private fun estadoDeError(accion: AccionRemota, error: Result.Error): EstadoRemoto =
    if (error.cause is IOException && error.cause !is SocketTimeoutException) {
        EstadoRemoto.SinConexion(accion)
    } else {
        EstadoRemoto.Error(accion, error.message)
    }
```

```kotlin
// AssetDetailScreen.kt (rama nueva del when)
is EstadoRemoto.SinConexion -> Surface(
    color = MaterialTheme.colorScheme.tertiaryContainer,
    shape = RoundedCornerShape(12.dp),
    modifier = Modifier.fillMaxWidth()
) {
    Column(/* ... */) {
        EstadoRemotoLinea(
            icono = Icons.Rounded.WifiOff,
            texto = stringResource(R.string.remote_offline),
            color = MaterialTheme.colorScheme.onTertiaryContainer
        )
        TextButton(onClick = onReintentar, enabled = habilitado /* ... */) {
            Text(text = stringResource(R.string.retry_button), fontWeight = FontWeight.Bold)
        }
    }
}
```

## Pregunta teórica probable y respuesta (≤150 palabras)

**¿Qué ventaja tiene modelar los estados de red con una jerarquía sellada (`sealed interface`) en lugar de usar variables booleanas como `isLoading` e `isError`?**

Con booleanos sueltos pueden existir combinaciones imposibles, como `isLoading = true` e `isError = true` al mismo tiempo, y nada obliga a la interfaz a tratarlas. Una `sealed interface` define un conjunto cerrado de estados mutuamente excluyentes: la pantalla está en exactamente uno, y cada estado lleva solo los datos que necesita (el mensaje en `Error`, la acción en `Cargando`). Además, el compilador conoce todas las subclases, así que el `when` debe ser exhaustivo: al agregar `SinConexion`, el proyecto no compiló hasta dibujar ese caso en la ficha. El error se detecta en compilación y no en manos del usuario. Así la UI sigue siendo una función pura del estado, predecible y fácil de probar con pruebas unitarias del ViewModel. *(122 palabras)*
