package ec.edu.puce.scantech.ui.inventory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ec.edu.puce.scantech.R
import ec.edu.puce.scantech.data.local.SyncStatus
import ec.edu.puce.scantech.domain.model.Asset
import ec.edu.puce.scantech.domain.sync.EstadoSincronizacion
import ec.edu.puce.scantech.data.model.EstadoOperativo
import ec.edu.puce.scantech.ui.components.EmptyState
import ec.edu.puce.scantech.ui.components.ErrorState
import ec.edu.puce.scantech.ui.components.LoadingIndicator

/**
 * Pantalla principal del Catálogo de Inventario de ScanTech LTIC.
 *
 * Implementa de manera estricta las actividades del Documento Maestro y las buenas prácticas del curso:
 * - Tarea #9: Búsqueda por texto con State Hoisting (el estado proviene del ViewModel / jerarquía superior).
 * - Tarea #10: Filtros por categoría mediante [LazyRow] con [FilterChip] (Prohibido Row con forEach).
 * - UDF & Sealed Interface: Reacción pasiva al [InventoryUiState] mediante when exhaustivo.
 * - Rendimiento de listas: Listado principal con [LazyColumn] para reciclaje de vistas a 60 FPS.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryDashboardScreen(
    viewModel: InventoryViewModel,
    onNavigateToDetail: (String) -> Unit,
    onNavigateToScanner: () -> Unit,
    onNavigateToCreate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val resumen by viewModel.resumen.collectAsStateWithLifecycle()
    val estadoSync by viewModel.estadoSync.collectAsStateWithLifecycle()
    val syncUiState by viewModel.syncUiState.collectAsStateWithLifecycle()
    val resultadoSync by viewModel.resultadoSync.collectAsStateWithLifecycle()
    val hayConexion by viewModel.hayConexion.collectAsStateWithLifecycle()

    // Disparador manual: al terminar la ronda pedida con el botón se avisa una sola vez
    val snackbarHostState = remember { SnackbarHostState() }
    val mensajeResultado = resultadoSync?.let { mensajeDeSync(it) }
    LaunchedEffect(resultadoSync) {
        if (mensajeResultado != null) {
            snackbarHostState.showSnackbar(mensajeResultado)
            viewModel.resultadoSyncMostrado()
        }
    }

    val categories = listOf(
        stringResource(R.string.category_all),
        stringResource(R.string.category_laptops),
        stringResource(R.string.category_servers),
        stringResource(R.string.category_networks),
        stringResource(R.string.category_peripherals)
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.inventory_title),
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    val sincronizando = syncUiState is SyncUiState.Loading || estadoSync.enProgreso
                    IconButton(
                        onClick = viewModel::sincronizarAhora,
                        enabled = !sincronizando
                    ) {
                        if (sincronizando) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = stringResource(R.string.sync_now),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(onClick = onNavigateToCreate) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Nuevo Activo",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNavigateToScanner,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape
            ) {
                Icon(
                    imageVector = Icons.Rounded.QrCodeScanner,
                    contentDescription = stringResource(R.string.scan_action)
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // #15: aviso de modo sin conexión con los cambios que esperan subir
            if (!hayConexion) {
                BannerSinConexion(
                    pendientes = resumen.pendientesSync,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            // Estado tipado de sincronización remota bajo UDF con when exhaustivo
            SyncStatusBanner(
                syncUiState = syncUiState,
                onRetry = viewModel::sincronizarAhora,
                onDismiss = viewModel::limpiarEstadoSync,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )

            // Tarea #9: Barra de búsqueda con State Hoisting estricto
            SearchBarSection(
                searchQuery = searchQuery,
                onSearchQueryChange = viewModel::onSearchQueryChange,
                onClearSearch = viewModel::clearSearchQuery,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            // Tarea #10: Filtro horizontal optimizado con LazyRow y FilterChip
            CategoryFilterSection(
                categories = categories,
                selectedCategory = selectedCategory,
                onCategorySelect = viewModel::onCategorySelect,
                modifier = Modifier.fillMaxWidth()
            )

            // totales calculados fuera del hilo principal
            Text(
                text = stringResource(
                    R.string.inventory_summary,
                    resumen.totalActivos,
                    resumen.totalUnidades,
                    resumen.pendientesSync
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Contenido dinámico reactivo a la máquina de estados InventoryUiState
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
            ) {
                when (val state = uiState) {
                    is InventoryUiState.Loading -> {
                        LoadingIndicator(mensaje = stringResource(R.string.loading_assets))
                    }

                    is InventoryUiState.Error -> {
                        ErrorState(
                            mensaje = state.mensaje,
                            onRetry = viewModel::reintentar
                        )
                    }

                    is InventoryUiState.Success -> {
                        if (state.activos.isEmpty() && state.hayFiltros) {
                            // Hay activos, pero ninguno cumple la búsqueda o la categoría
                            EmptyState(
                                mensaje = stringResource(R.string.empty_inventory_description),
                                onResetFilters = viewModel::limpiarFiltros
                            )
                        } else if (state.activos.isEmpty()) {
                            // La base no tiene activos todavía: no hay filtros que limpiar
                            EmptyState(
                                titulo = stringResource(R.string.empty_catalog_title),
                                mensaje = stringResource(R.string.empty_catalog_description)
                            )
                        } else {
                            // Lista reciclada de alto rendimiento: LazyColumn (nunca Column + forEach)
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 8.dp,
                                    bottom = 88.dp // Espacio para el FAB
                                ),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(
                                    items = state.activos,
                                    // Clave estable: al insertar o borrar, Compose mueve las
                                    // tarjetas existentes en vez de recomponerlas todas.
                                    key = { it.id },
                                    contentType = { "activo" }
                                ) { activo ->
                                    // Asset es inmutable (solo val) y onNavigateToDetail es la
                                    // misma referencia en cada pasada: Compose puede saltarse
                                    // las tarjetas que no cambiaron (skipping).
                                    ActivoCard(
                                        activo = activo,
                                        onClick = onNavigateToDetail
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tarea #9: Componente de Búsqueda con State Hoisting.
 * Cumple la regla de NO poseer 'remember' mutable interno para la consulta.
 */
@Composable
fun SearchBarSection(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = searchQuery,
        onValueChange = onSearchQueryChange,
        modifier = modifier,
        placeholder = {
            Text(
                text = stringResource(R.string.search_placeholder),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingIcon = {
            if (searchQuery.isNotEmpty()) {
                IconButton(onClick = onClearSearch) {
                    Icon(
                        imageVector = Icons.Rounded.Clear,
                        contentDescription = stringResource(R.string.clear_search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(24.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
        )
    )
}

/**
 * Tarea #10: Lista horizontal de Filtros por Categoría.
 * OBLIGATORIO: Implementado con [LazyRow] para garantizar reciclaje de memoria a 60 FPS.
 * Prohibido usar Row con forEach.
 */
@Composable
fun CategoryFilterSection(
    categories: List<String>,
    selectedCategory: String,
    onCategorySelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(
            items = categories,
            key = { it }
        ) { category ->
            val isSelected = category.equals(selectedCategory, ignoreCase = true)

            FilterChip(
                selected = isSelected,
                onClick = { onCategorySelect(category) },
                label = {
                    Text(
                        text = category,
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                leadingIcon = if (isSelected) {
                    {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize)
                        )
                    }
                } else null,
                shape = RoundedCornerShape(12.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    }
}

/**
 * Card individual del Activo para el LazyColumn del Catálogo General.
 * Refleja fielmente el wireframe de la diapositiva 5:
 * Row: Icono representativo + Texto del activo + Badge de sincronización.
 */
@Composable
fun ActivoCard(
    activo: Asset,
    onClick: (assetId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick(activo.id) },
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icono de la categoría en contenedor tonal circular
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = getCategoryIcon(activo.category),
                    contentDescription = activo.category,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            // Información descriptiva del activo
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = activo.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = "QR: ${activo.qrCode} • ${activo.location}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(4.dp))

                // Indicador de sincronización Offline-First
                SyncBadge(status = activo.syncStatus)
            }
        }
    }
}

/**
 * Badge visual que indica el estado operativo (Operativo / Advertencia / Crítico).
 */
@Composable
fun EstadoOperativoBadge(
    estado: EstadoOperativo,
    modifier: Modifier = Modifier
) {
    // Roles semánticos de Material 3 (contenedor + "on"): sin hexadecimales, siguen al color dinámico
    val esquema = MaterialTheme.colorScheme
    val (bgColor, textColor, labelRes) = when (estado) {
        EstadoOperativo.OPERATIVO -> Triple(
            esquema.secondaryContainer,
            esquema.onSecondaryContainer,
            R.string.status_operativo
        )
        EstadoOperativo.ADVERTENCIA -> Triple(
            esquema.tertiaryContainer,
            esquema.onTertiaryContainer,
            R.string.status_advertencia
        )
        EstadoOperativo.CRITICO -> Triple(
            esquema.errorContainer,
            esquema.onErrorContainer,
            R.string.status_critico
        )
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Text(
            text = stringResource(labelRes),
            color = textColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * Badge que muestra el estado de sincronización local (Room vs Server).
 */
@Composable
fun SyncBadge(
    status: SyncStatus,
    modifier: Modifier = Modifier
) {
    // Roles semánticos de Material 3: sin hexadecimales, siguen al color dinámico
    val esquema = MaterialTheme.colorScheme
    val (icon, color, textRes) = when (status) {
        SyncStatus.SYNCED -> Triple(
            Icons.Rounded.CloudDone,
            esquema.primary,
            R.string.sync_status_synced
        )
        SyncStatus.PENDING_CREATE -> Triple(
            Icons.Rounded.CloudUpload,
            esquema.tertiary,
            R.string.sync_status_pending_create
        )
        SyncStatus.PENDING_UPDATE -> Triple(
            Icons.Rounded.CloudUpload,
            esquema.tertiary,
            R.string.sync_status_pending_update
        )
        SyncStatus.PENDING_DELETE -> Triple(
            Icons.Rounded.CloudUpload,
            esquema.error,
            R.string.sync_status_pending_delete
        )
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}

/**
 * Retorna el icono M3 adecuado para cada categoría de hardware LTIC.
 */
fun getCategoryIcon(categoria: String): ImageVector {
    return when (categoria.trim().lowercase()) {
        "laptops", "laptop" -> Icons.Rounded.Laptop
        "servidores", "servidor" -> Icons.Rounded.Dns
        "redes", "red" -> Icons.Rounded.Router
        "periféricos", "perifericos" -> Icons.Rounded.Devices
        else -> Icons.Rounded.Computer
    }
}

/** Texto del Snackbar con el resultado de la sincronización manual. */
@Composable
private fun mensajeDeSync(resultado: EstadoSincronizacion): String? = when (resultado) {
    is EstadoSincronizacion.Completada -> if (resultado.enRevision > 0) {
        stringResource(R.string.sync_done_with_review, resultado.enviadas, resultado.recibidas, resultado.enRevision)
    } else {
        stringResource(R.string.sync_done, resultado.enviadas, resultado.recibidas)
    }
    is EstadoSincronizacion.Fallida -> stringResource(R.string.sync_failed, resultado.mensaje)
    EstadoSincronizacion.Inactiva,
    EstadoSincronizacion.EnEspera,
    EstadoSincronizacion.Reintentando,
    EstadoSincronizacion.EnCurso -> null
}

/**
 * Renderiza de forma exhaustiva la jerarquía cerrada [SyncUiState] sin ramas `else`.
 */
@Composable
fun SyncStatusBanner(
    syncUiState: SyncUiState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (syncUiState) {
        is SyncUiState.Idle -> Unit

        is SyncUiState.Loading -> ElevatedCard(
            modifier = modifier,
            shape = MaterialTheme.shapes.medium
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.sync_in_progress),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudOff,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = syncUiState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onDismiss,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    ) {
                        Text(text = stringResource(R.string.dismiss_action))
                    }
                    TextButton(
                        onClick = onRetry,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.retry_button),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/**
 * #15: aviso sin estado propio (Stateless). Se muestra solo sin internet; los datos siguen
 * disponibles desde Room y los [pendientes] se suben cuando vuelve la red.
 */
@Composable
fun BannerSinConexion(
    pendientes: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = stringResource(R.string.offline_banner_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = pluralStringResource(R.plurals.offline_banner_pending, pendientes, pendientes),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
