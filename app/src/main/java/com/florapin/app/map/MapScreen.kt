package com.florapin.app.map

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.florapin.app.BuildConfig
import com.florapin.app.detail.FlowerCommentsPanel
import com.florapin.app.ui.components.BloomDownloadIndicator
import com.florapin.app.ui.components.FullscreenPhotoViewer
import com.florapin.app.ui.layout.topBarHeight
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style

/**
 * Carte MapLibre des fleurs (NODE-12 + NODE-13) : tuiles MapTiler/OSM, un
 * marqueur par fleur géolocalisée, regroupés en clusters quand ils sont proches.
 * Un groupe se rapproche puis ouvre le bandeau. Une fleur isolée ouvre son détail.
 *
 * Sans clé MapTiler configurée, affiche un message d'aide.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    onFlowerClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MapViewModel = viewModel(),
    offlineViewModel: OfflineMapViewModel = viewModel(),
) {
    val apiKey = BuildConfig.MAPTILER_API_KEY
    val markers by viewModel.markers.collectAsStateWithLifecycle()
    val dateFilter by viewModel.dateFilter.collectAsStateWithLifecycle()
    val friendsOnly by viewModel.friendsOnly.collectAsStateWithLifecycle()
    var friendFlower by remember { mutableStateOf<FlowerMarker?>(null) }

    friendFlower?.let { marker ->
        FullscreenPhotoViewer(
            models = marker.photoUrls.ifEmpty { listOfNotNull(marker.photoUrl) },
            startIndex = 0,
            title = marker.species?.takeIf { it.isNotBlank() } ?: "Observation d'ami",
            subtitle = formatFriendDate(marker.takenAt),
            commentCount = marker.serverId?.let { marker.commentCount },
            commentsContent = marker.serverId?.let { serverId ->
                { FlowerCommentsPanel(flowerServerId = serverId) }
            },
            onDismiss = { friendFlower = null },
            detailsContent = { FriendFlowerDetails(marker) },
        )
    }

    val context = LocalContext.current
    val stylePrefs = remember { MapStylePreferences(context) }
    var selectedStyle by remember { mutableStateOf(stylePrefs.get()) }
    val offlineRegions by offlineViewModel.regions.collectAsStateWithLifecycle()
    val offlineCreating by offlineViewModel.isCreating.collectAsStateWithLifecycle()
    val offlineError by offlineViewModel.error.collectAsStateWithLifecycle()
    val offlineNotice by offlineViewModel.notice.collectAsStateWithLifecycle()
    val offlineSuggestedName by offlineViewModel.suggestedName.collectAsStateWithLifecycle()

    // Position de l'utilisateur : permission + référence carte partagées entre le
    // bouton de recentrage (FAB) et le contenu.
    val mapRef = remember { mutableStateOf<MapLibreMap?>(null) }
    var showOfflineDialog by remember { mutableStateOf(false) }
    var offlineSelection by remember { mutableStateOf<OfflineMapSelection?>(null) }
    var locationGranted by remember { mutableStateOf(hasLocationPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { locationGranted = hasLocationPermission(context) }

    LaunchedEffect(offlineSelection) {
        offlineSelection?.let(offlineViewModel::suggestName)
    }

    if (showOfflineDialog) {
        OfflineMapDialog(
            selection = offlineSelection,
            suggestedName = offlineSuggestedName,
            regions = offlineRegions,
            isCreating = offlineCreating,
            error = offlineError,
            notice = offlineNotice,
            onDownload = { name, detail ->
                offlineSelection?.let { selection ->
                    offlineViewModel.download(
                        name = name,
                        style = selectedStyle.tiles,
                        styleUrl = mapTilerStyleUrl(apiKey, selectedStyle),
                        selection = selection,
                        detail = detail,
                        pixelRatio = context.resources.displayMetrics.density,
                    )
                }
            },
            onToggle = offlineViewModel::toggle,
            onDelete = offlineViewModel::delete,
            onShow = { region ->
                showOfflineDialog = false
                mapRef.value?.animateCamera(
                    CameraUpdateFactory.newLatLngBounds(region.bounds, 64),
                )
            },
            onDismiss = {
                offlineViewModel.clearError()
                showOfflineDialog = false
            },
        )
    }

    // À l'ouverture de la carte, demande la localisation si pas encore accordée.
    LaunchedEffect(Unit) {
        if (apiKey.isNotBlank() && !locationGranted) {
            permissionLauncher.launch(LOCATION_PERMISSIONS)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                expandedHeight = topBarHeight,
                title = {
                    Text("Carte", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                },
                actions = {
                    if (apiKey.isNotBlank()) {
                        OverlayFriendChip(selected = friendsOnly, onClick = viewModel::toggleFriendsOnly)
                        DateFilterMenu(selected = dateFilter, onSelect = viewModel::setDateFilter)
                    }
                },
            )
        },
    ) { innerPadding ->
        if (apiKey.isBlank()) {
            MissingKeyMessage(modifier = Modifier.padding(innerPadding))
            return@Scaffold
        }

        FlowerMap(
            mapRef = mapRef,
            markers = markers,
            selectedStyle = selectedStyle,
            styleBuilder = { Style.Builder().fromUri(mapTilerStyleUrl(apiKey, selectedStyle)) },
            locationGranted = locationGranted,
            offlineRegions = offlineRegions,
            modifier = Modifier.padding(innerPadding),
            onOpen = { marker ->
                if (marker.navigable) {
                    onFlowerClick(marker.id)
                } else if (marker.photoUrl != null || marker.photoUrls.isNotEmpty()) {
                    friendFlower = marker
                }
            },
        ) { dismiss ->
            Surface(
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                shadowElevation = 4.dp,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OfflineMapButton(
                        availableCount = offlineRegions.count { it.isComplete },
                        downloading = offlineRegions.any { it.isActive },
                        onClick = {
                            val map = mapRef.value
                            offlineSelection = map?.let {
                                OfflineMapSelection(
                                    bounds = it.projection.visibleRegion.latLngBounds,
                                    currentZoom = it.cameraPosition.zoom,
                                )
                            }
                            offlineViewModel.refresh()
                            showOfflineDialog = true
                        },
                    )
                    CompactControlDivider()
                    MapStyleButton(
                        selected = selectedStyle,
                        onSelect = {
                            selectedStyle = it
                            stylePrefs.set(it)
                        },
                    )
                }
            }
            FloatingActionButton(
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                onClick = {
                    dismiss()
                    if (locationGranted) {
                        mapRef.value?.centerOnMyLocation()
                    } else {
                        permissionLauncher.launch(LOCATION_PERMISSIONS)
                    }
                },
            ) {
                Icon(Icons.Outlined.MyLocation, "Recentrer sur ma position")
            }
        }
    }
}

/** Accès aux téléchargements de fond de carte, superposé sur la carte. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OfflineMapButton(
    availableCount: Int,
    downloading: Boolean,
    onClick: () -> Unit,
) {
    Box {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(48.dp),
        ) {
            if (downloading) {
                BloomDownloadIndicator(modifier = Modifier.size(26.dp))
            } else {
                Icon(Icons.Outlined.Download, contentDescription = "Cartes hors ligne")
            }
        }
        if (availableCount > 0) {
            Badge(modifier = Modifier.align(Alignment.TopEnd)) {
                Text(availableCount.coerceAtMost(99).toString())
            }
        }
    }
}

@Composable
private fun DateFilterMenu(
    selected: DateFilter,
    onSelect: (DateFilter) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Outlined.Schedule, contentDescription = "Filtrer par période")
        }
        if (selected != DateFilter.ALL) {
            Badge(modifier = Modifier.align(Alignment.TopEnd)) {
                Text(if (selected == DateFilter.LAST_7_DAYS) "7" else "30")
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DateFilter.entries.forEach { filter ->
                DropdownMenuItem(
                    text = {
                        val mark = if (filter == selected) "✓ " else ""
                        val label = when (filter) {
                            DateFilter.ALL -> "Toutes les dates"
                            DateFilter.LAST_7_DAYS -> "7 derniers jours"
                            DateFilter.LAST_30_DAYS -> "30 derniers jours"
                        }
                        Text("$mark$label")
                    },
                    onClick = {
                        onSelect(filter)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun CompactControlDivider() {
    VerticalDivider(
        modifier = Modifier.height(22.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
    )
}

/** Chip de choix du style, superposé dans le coin supérieur droit de la carte. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MapStyleButton(
    selected: MapStyle,
    onSelect: (MapStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Outlined.Layers, contentDescription = "Choisir le thème de carte")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            MapStyle.entries.forEach { style ->
                DropdownMenuItem(
                    text = {
                        val mark = if (style == selected) "✓ " else ""
                        Text("$mark${style.label}")
                    },
                    onClick = {
                        onSelect(style)
                        expanded = false
                    },
                )
            }
        }
    }
}

/** Affichage des fleurs d'amis, activé au démarrage. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverlayFriendChip(
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    FilterChip(
        shape = shape,
        selected = selected,
        onClick = onClick,
        leadingIcon = { Icon(Icons.Outlined.People, null, modifier = Modifier.size(20.dp)) },
        label = { Text("Amis") },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
        ),
        border = BorderStroke(
            1.dp,
            if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
            },
        ),
    )
}

@Composable
private fun FriendFlowerDetails(marker: FlowerMarker) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = marker.species?.takeIf { it.isNotBlank() } ?: "Espèce non identifiée",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        DetailField(
            label = "Notes",
            value = marker.notes?.takeIf { it.isNotBlank() } ?: "Aucune note",
        )
        formatFriendDate(marker.takenAt)?.let { date ->
            DetailField(label = "Date", value = date)
        }

        if (marker.tags.isNotEmpty()) {
            DetailField(label = "Tags", value = marker.tags.joinToString("  "))
        }
    }
}

@Composable
private fun DetailField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun formatFriendDate(value: String?): String? {
    val parts = value?.take(10)?.split("-") ?: return null
    return if (parts.size == 3) "${parts[2]}/${parts[1]}/${parts[0]}" else value
}

@Composable
private fun MissingKeyMessage(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Clé MapTiler manquante.\n\n" +
                "Ajoutez MAPTILER_API_KEY=<votre_clé> dans local.properties " +
                "(ou en variable d'environnement) puis relancez le build.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}
