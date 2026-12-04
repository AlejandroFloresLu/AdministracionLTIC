# Caso RDA-3 (Fase 2): Nuevo endpoint en Retrofit – Resumen de categoría desde el servidor

**Rama:** `caso-endpoint-retrofit-rda3` (sale de `main` a249ad1; no se fusiona a `main`).

## Qué se pidió

Agregar un endpoint nuevo a la API REST (`GET` con parámetro `@Query`), que el servidor simulado responda con JSON válido, y consumirlo desde la ficha técnica mostrando los estados Cargando / Éxito / Error de la jerarquía sellada `EstadoRemoto`.

Endpoint: `GET /assets/resumen?category=Laptops` → `{"categoria":"Laptops","totalActivos":3,"totalUnidades":7}`

## Cómo probarlo

1. Ejecutar la app y abrir la ficha de un activo.
2. Tocar **"Consultar categoría en el servidor"** (debajo de "Enviar al servidor").
3. Se ve la barra de progreso con "Consultando el servidor (GET)…" (latencia simulada) y luego: **"En el servidor, Laptops tiene N activos y N unidades."**
4. Con modo avión: aparece el error con el botón **Reintentar**, que repite la misma consulta.

**Captura:** ficha con el mensaje de éxito del resumen de la categoría.
**Rótulo:** `Figura 1: Interfaz gráfica de la aplicación reflejando el comportamiento dinámico del caso asignado.`

## Archivos y líneas modificadas

| Archivo | Líneas | Cambio |
| --- | --- | --- |
| `data/remote/AssetApi.kt` | 32-37 | Endpoint `@GET("assets/resumen")` con `@Query("category")` |
| `data/remote/AssetDto.kt` | 58-68 | DTO `@Serializable ResumenCategoriaDto` |
| `data/remote/simulada/ServidorSimulado.kt` | 75-77 | Ruta nueva, antes de `assets/{id}` para que "resumen" no se lea como id |
| `data/remote/simulada/ServidorSimulado.kt` | 99-110 | `resumenCategoria()`: suma activos vigentes y unidades; 400 si falta el parámetro |
| `domain/model/ResumenCategoria.kt` | archivo nuevo | Modelo de dominio (Kotlin puro) |
| `domain/repository/AssetRepository.kt` | 113-118 | Contrato `fetchCategorySummary` |
| `data/repository/AssetRepositoryImpl.kt` | 216-219 | Implementación con `llamadaSegura(io)` (Dispatchers.IO + manejo de errores HTTP/red) |
| `domain/usecase/ConsultarResumenCategoriaUseCase.kt` | archivo nuevo | Caso de uso |
| `ui/detail/AssetDetailUiState.kt` | 59-60 | Nueva `AccionRemota.RESUMEN_CATEGORIA` |
| `ui/detail/AssetDetailViewModel.kt` | 182-200, 207 | `consultarResumenCategoria()` y Reintentar |
| `ui/detail/AssetDetailScreen.kt` | 569-581 | Botón "Consultar categoría en el servidor" |
| `test/.../ApiSimuladaTest.kt` y `AssetDetailViewModelRemotoTest.kt` | 3 pruebas nuevas | Endpoint, éxito y reintento |

## Código clave (anexo)

```kotlin
// AssetApi.kt
@GET("assets/resumen")
suspend fun obtenerResumenCategoria(@Query("category") categoria: String): ResumenCategoriaDto
```

```kotlin
// AssetDto.kt
@Serializable
data class ResumenCategoriaDto(
    val categoria: String,
    val totalActivos: Int,
    val totalUnidades: Int
)
```

```kotlin
// ServidorSimulado.kt
segmentos == listOf("assets", "resumen") && metodo == "GET" ->
    resumenCategoria(parametros["category"])

private fun resumenCategoria(categoria: String?): RespuestaSimulada {
    if (categoria.isNullOrBlank()) return error(400, "Falta el parámetro category")
    val deCategoria = activos.values.filter { it.deletedAt == null && it.category.equals(categoria, ignoreCase = true) }
    val resumen = ResumenCategoriaDto(categoria, deCategoria.size, deCategoria.sumOf { it.units })
    return ok(json.encodeToString(ResumenCategoriaDto.serializer(), resumen))
}
```

```kotlin
// AssetRepositoryImpl.kt
override suspend fun fetchCategorySummary(category: String): Result<ResumenCategoria> =
    llamadaSegura(io) { api.obtenerResumenCategoria(category) }
        .map { ResumenCategoria(it.categoria, it.totalActivos, it.totalUnidades) }
```

```kotlin
// AssetDetailViewModel.kt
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
```

## Pregunta teórica probable y respuesta (≤150 palabras)

**¿Cómo transforma Retrofit una interfaz anotada en una llamada HTTP, y por qué la respuesta se mapea a un estado sellado en lugar de mostrarse directamente en la UI?**

Retrofit genera en tiempo de ejecución una implementación de `AssetApi`: lee las anotaciones (`@GET`, `@Path`, `@Query`, `@Body`) para construir la URL y el verbo, OkHttp ejecuta la petición y el convertidor de kotlinx.serialization transforma el JSON en `ResumenCategoriaDto`. Como la función es `suspend`, la corrutina se suspende sin bloquear el hilo principal, y `llamadaSegura` la despacha en `Dispatchers.IO`. La UI no recibe el DTO ni la excepción: el repositorio devuelve un `Result` y el ViewModel lo traduce a `EstadoRemoto` (Cargando, Éxito o Error). Así la pantalla dibuja estados finitos y conocidos, un fallo de red no cierra la app, y la capa de presentación queda desacoplada del formato del servidor: si el JSON cambia, solo se ajustan el DTO y el mapeo. *(127 palabras)*
