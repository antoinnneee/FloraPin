package com.florapin.app.gallery

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.florapin.app.R
import com.florapin.app.albums.AddToAlbumSheet
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.SyncState
import com.florapin.app.data.thumbnailModel
import com.florapin.app.notifications.NotificationBell
import com.florapin.app.ui.components.BotanicalIcon
import com.florapin.app.ui.components.EmptyState
import com.florapin.app.ui.components.rememberSingleLineKeyboardActions
import com.florapin.app.ui.components.singleLineKeyboardOptions
import com.florapin.app.ui.layout.bottomBarScrollClearance
import com.florapin.app.ui.layout.isLandscape
import com.florapin.app.ui.layout.topBarHeight
import com.florapin.app.ui.transition.FloraSharedScope
import com.florapin.app.ui.transition.sharedFlowerImage
import com.florapin.app.util.formatCaptureDate
import com.florapin.app.util.formatMonthLabel
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Galerie des fleurs capturées (NODE-9) : grille de vignettes, ou message si
 * vide. L'action photo centrale lance une nouvelle capture ; un appui sur une
 * vignette ouvre le détail.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    onCapture: () -> Unit,
    onFlowerClick: (Long) -> Unit,
    identifyBadge: Int,
    onRefreshOverview: () -> Unit,
    onOpenIdentify: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier,
    // Suppression annulable (TÂCHE 6.13) : id de la fleur soft-supprimée depuis le
    // détail, transmis au retour. Déclenche le snackbar « Annuler ».
    deletedFlowerId: Long? = null,
    onDeletedFlowerHandled: () -> Unit = {},
    // Transitions partagées galerie ↔ détail (TÂCHE 6.17) : null hors navigation
    // (aperçu, tests) ⇒ vignettes affichées sans animation partagée.
    sharedScope: FloraSharedScope? = null,
    viewModel: GalleryViewModel = viewModel(),
) {
    val restore by viewModel.restore.collectAsStateWithLifecycle(initialValue = null)
    val flowers by viewModel.flowers.collectAsStateWithLifecycle()
    val possibleDuplicates by viewModel.possibleDuplicates.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val displayMode by viewModel.displayMode.collectAsStateWithLifecycle()
    val unreadCommentFlowerIds by viewModel.unreadCommentFlowerIds.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val syncEnabled by viewModel.syncEnabled.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedIds.collectAsStateWithLifecycle()
    val selectionActive = selectedIds.isNotEmpty()
    val landscape = isLandscape()
    val windowWidthDp = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.width.toDp()
    }
    val phonePortrait = !landscape && windowWidthDp < 600.dp
    val isListView = displayMode.isList
    val density = displayMode.density ?: GalleryDensity.COMFORTABLE

    var showAddToAlbum by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var duplicateToReview by remember { mutableStateOf<DuplicateReview?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { viewModel.refreshBadges() }

    // Snackbar « Fleur supprimée / Annuler » (TÂCHE 6.13). La fleur est déjà
    // masquée (soft-delete posé depuis le détail). On propose l'annulation le
    // temps du snackbar ; à sa fermeture sans annulation, on finalise (purge ou
    // propagation). On ne consomme l'événement (mise à null) qu'APRÈS résolution
    // du snackbar, sinon le changement de clé annulerait l'attente en cours.
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(deletedFlowerId) {
        val id = deletedFlowerId ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = "Fleur supprimée",
            actionLabel = "Annuler",
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.undoDelete(id)
        } else {
            viewModel.finalizeDelete(id)
        }
        onDeletedFlowerHandled()
    }

    // En mode sélection, le retour arrière annule la sélection plutôt que de quitter.
    BackHandler(enabled = selectionActive) { viewModel.clearSelection() }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectionActive) {
                // Barre contextuelle : nombre de fleurs sélectionnées et actions
                // groupées (ajout album, suppression). Remplace la barre normale
                // tant que la sélection est active.
                SelectionTopBar(
                    count = selectedIds.size,
                    onClose = viewModel::clearSelection,
                    onSelectAll = viewModel::selectAll,
                    onAddToAlbum = { showAddToAlbum = true },
                    onDelete = { showDeleteConfirm = true },
                )
            } else {
                GalleryHeader(onOpenMap) {
                    NotificationBell(onOpen = onOpenNotifications, modifier = Modifier.padding(end = 8.dp))
                }
            }
        },
    ) { innerPadding ->
        // Regroupement par mois (TÂCHE 6.7) : n'a de sens que quand la liste est
        // triée par date. Pour le tri par espèce, on reste en grille à plat.
        val grouped = sort == GallerySort.DATE_DESC || sort == GallerySort.DATE_ASC
        val rows = remember(flowers, grouped) {
            if (grouped) {
                // Le mois courant reste visible avec la loupe au-dessus de la grille.
                flowers.groupedByMonth().drop(1)
            } else {
                flowers.map { GalleryRow.Flower(it, "") }
            }
        }
        val gridState = rememberLazyGridState()
        val listState = rememberLazyListState()
        val title by remember(rows, grouped, isListView) {
            derivedStateOf {
                val index = if (isListView) listState.firstVisibleItemIndex else gridState.firstVisibleItemIndex
                when {
                    !grouped -> "Par espèce"
                    rows.isEmpty() -> "Mes photos"
                    else -> rows.getOrNull(index)?.monthLabel() ?: rows.first().monthLabel()
                }
            }
        }
        val controls = @Composable {
            GalleryControls(
                label = title,
                query = query,
                onQueryChange = viewModel::setQuery,
                sort = sort,
                onSort = viewModel::setSort,
                mode = displayMode,
                onMode = viewModel::setDisplayMode,
                identifyBadge = identifyBadge,
                onOpenIdentify = onOpenIdentify,
            )
        }
        val gallerySpacing = if (landscape) 8.dp else 12.dp
        val scrollBottomPadding = bottomBarScrollClearance + gallerySpacing
        val onGalleryFlowerClick: (FlowerEntity) -> Unit = { flower ->
            if (selectionActive) {
                viewModel.toggleSelection(flower.id)
            } else {
                val keptId = possibleDuplicates[flower.id]
                if (keptId != null) {
                    duplicateToReview = DuplicateReview(flower.id, keptId, flower.serverId)
                } else {
                    viewModel.markCommentNotificationsRead(flower.serverId)
                    onFlowerClick(flower.id)
                }
            }
        }

        val galleryPane: @Composable (Modifier) -> Unit = { paneModifier ->
            Column(paneModifier) {
                restore?.let { progress ->
                    val done = progress.processed
                    val total = progress.total
                    val label = when {
                        total == 0 -> "Récupération des photos en cours…"
                        done == total -> "Finalisation de la synchronisation…"
                        else -> "Récupération des photos · Fleurs traitées : $done/$total"
                    }
                    Text(
                        label,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (done < total) {
                        LinearProgressIndicator(
                            progress = { done.toFloat() / total },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                // Tirer vers le bas relance une passe de sync (si activée) et rafraîchit
                // les badges — la grille elle-même vient de Room (déjà à jour), device-first.
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = {
                        viewModel.refresh()
                        onRefreshOverview()
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    when {
                        flowers.isNotEmpty() -> {
                            if (isListView) {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        start = 12.dp,
                                        top = 4.dp,
                                        end = 12.dp,
                                        bottom = scrollBottomPadding,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(
                                        items = rows,
                                        key = { row ->
                                            when (row) {
                                                is GalleryRow.MonthHeader -> "month-${row.monthKey}"
                                                is GalleryRow.Flower -> "flower-${row.flower.id}"
                                            }
                                        },
                                    ) { row ->
                                        when (row) {
                                            is GalleryRow.MonthHeader -> MonthHeader(row.label)
                                            is GalleryRow.Flower -> {
                                                val flower = row.flower
                                                FlowerListItem(
                                                    flower = flower,
                                                    possibleDuplicate = flower.id in possibleDuplicates,
                                                    selected = flower.id in selectedIds,
                                                    hasUnreadComment = flower.serverId
                                                        ?.let { it in unreadCommentFlowerIds } == true,
                                                    syncEnabled = syncEnabled,
                                                    sharedScope = sharedScope,
                                                    onClick = { onGalleryFlowerClick(flower) },
                                                    onLongClick = {
                                                        viewModel.toggleSelection(flower.id)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                LazyVerticalGrid(
                                    state = gridState,
                                    columns = if (phonePortrait) {
                                        GridCells.Fixed(density.phonePortraitColumns)
                                    } else {
                                        GridCells.Adaptive(minSize = density.minCellSize)
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        start = gallerySpacing,
                                        top = gallerySpacing,
                                        end = gallerySpacing,
                                        bottom = scrollBottomPadding,
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(
                                        gallerySpacing,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(
                                        gallerySpacing,
                                    ),
                                ) {
                                    rows.forEach { row ->
                                        when (row) {
                                            is GalleryRow.MonthHeader -> item(
                                                key = "month-${row.monthKey}",
                                                // L'en-tête occupe toute la largeur de la grille.
                                                span = { GridItemSpan(maxLineSpan) },
                                            ) {
                                                MonthHeader(row.label)
                                            }

                                            is GalleryRow.Flower -> item(key = row.flower.id) {
                                                val flower = row.flower
                                                FlowerThumbnail(
                                                    flower = flower,
                                                    possibleDuplicate = flower.id in possibleDuplicates,
                                                    selected = flower.id in selectedIds,
                                                    hasUnreadComment = flower.serverId
                                                        ?.let { it in unreadCommentFlowerIds } == true,
                                                    // Badge « en attente » seulement si la
                                                    // sync auto est active (device-first).
                                                    syncEnabled = syncEnabled,
                                                    sharedScope = sharedScope,
                                                    onClick = { onGalleryFlowerClick(flower) },
                                                    onLongClick = {
                                                        viewModel.toggleSelection(flower.id)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                                // Fast scroller : poignée latérale de défilement rapide avec
                                // bulle du mois pointé. N'apparaît (et n'est utile) que quand la
                                // grille groupée déborde de l'écran.
                                val canScroll by remember {
                                    derivedStateOf {
                                        gridState.canScrollForward || gridState.canScrollBackward
                                    }
                                }
                                if (grouped && canScroll) {
                                    MonthFastScroller(
                                        gridState = gridState,
                                        rows = rows,
                                        modifier = Modifier.align(Alignment.CenterEnd),
                                    )
                                }
                            }
                        }

                        restore != null -> Unit

                        query.isNotBlank() -> RefreshableEmpty {
                            EmptyState(
                                title = "Aucun résultat",
                                message = "Aucune fleur ne correspond à « $query ».",
                            )
                        }

                        else -> RefreshableEmpty { EmptyGallery(onCapture = onCapture) }
                    }
                }
            }
        }

        if (landscape && !selectionActive) {
            // Composition paysage dédiée : les commandes vivent dans un panneau
            // latéral et toute la hauteur restante appartient aux grandes cartes.
            Row(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
            ) {
                Column(
                    modifier = Modifier
                        .width(268.dp)
                        .verticalScroll(rememberScrollState())
                        .fillMaxHeight()
                        .padding(top = 4.dp),
                ) {
                    controls()
                }
                VerticalDivider()
                galleryPane(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        } else {
            // Composition portrait : commandes empilées au-dessus de la galerie.
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
            ) {
                if (!selectionActive) controls()
                galleryPane(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }

    // Ajout groupé à un album : réutilise la feuille du détail en mode lot. La
    // sélection est conservée après l'ajout (l'utilisateur peut enchaîner ou fermer).
    if (showAddToAlbum && selectionActive) {
        AddToAlbumSheet(
            flowerLocalIds = selectedIds.toList(),
            onDismiss = { showAddToAlbum = false },
        )
    }

    duplicateToReview?.let { review ->
        val changedMessage = stringResource(R.string.gallery_duplicate_changed)
        AlertDialog(
            onDismissRequest = { duplicateToReview = null },
            title = { Text(stringResource(R.string.gallery_duplicate_title)) },
            text = { Text(stringResource(R.string.gallery_duplicate_explanation)) },
            confirmButton = {
                TextButton(onClick = {
                    duplicateToReview = null
                    scope.launch {
                        if (!viewModel.deleteMissingDuplicate(review.id, review.keptId)) {
                            snackbarHostState.showSnackbar(changedMessage)
                        }
                    }
                }) { Text(stringResource(R.string.gallery_duplicate_delete)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    duplicateToReview = null
                    viewModel.markCommentNotificationsRead(review.serverId)
                    onFlowerClick(review.id)
                }) { Text(stringResource(R.string.gallery_duplicate_open)) }
            },
        )
    }

    if (showDeleteConfirm && selectionActive) {
        val count = selectedIds.size
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Supprimer $count fleur${if (count > 1) "s" else ""} ?") },
            text = {
                Text(
                    "Cette action retire les fleurs sélectionnées de votre galerie " +
                        "sur tous vos appareils.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteSelected()
                    },
                ) { Text("Supprimer") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Annuler") }
            },
        )
    }
}

/**
 * Barre du haut contextuelle du mode multi-sélection (TÂCHE 6.6) : croix de
 * sortie, nombre d'éléments sélectionnés et actions groupées (tout sélectionner,
 * ajouter à un album, supprimer).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
    count: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onAddToAlbum: () -> Unit,
    onDelete: () -> Unit,
) {
    TopAppBar(
        expandedHeight = topBarHeight,
        navigationIcon = {
            IconButton(onClick = onClose) {
                SelectionActionIcon(
                    icon = R.drawable.ic_close_botanical,
                    contentDescription = "Quitter la sélection",
                )
            }
        },
        title = { Text("$count sélectionnée${if (count > 1) "s" else ""}") },
        actions = {
            IconButton(onClick = onSelectAll) {
                SelectionActionIcon(
                    icon = R.drawable.ic_select_all_botanical,
                    contentDescription = "Tout sélectionner",
                )
            }
            IconButton(onClick = onAddToAlbum) {
                SelectionActionIcon(
                    icon = R.drawable.ic_album_add_botanical,
                    contentDescription = "Ajouter à un album",
                )
            }
            IconButton(onClick = onDelete) {
                SelectionActionIcon(
                    icon = R.drawable.ic_delete_botanical,
                    contentDescription = "Supprimer",
                )
            }
        },
    )
}

@Composable
private fun SelectionActionIcon(
    @DrawableRes icon: Int,
    contentDescription: String,
) {
    Icon(
        painter = painterResource(icon),
        contentDescription = contentDescription,
        modifier = Modifier.size(28.dp),
        tint = Color.Unspecified,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GalleryHeader(onOpenMap: () -> Unit, notifications: @Composable () -> Unit) {
    val landscape = isLandscape()
    TopAppBar(
        expandedHeight = topBarHeight,
        title = {
            Row(
                modifier = Modifier.offset(x = (-4).dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.logo_florapin),
                    contentDescription = null,
                    modifier = Modifier.size(if (landscape) 38.dp else 44.dp),
                )
                Text(
                    text = "FloraPin",
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        actions = {
            IconButton(onClick = onOpenMap) {
                BotanicalIcon(R.drawable.ic_map_botanical, "Ouvrir la carte")
            }
            notifications()
        },
    )
}

/** Le bandeau suit les demandes non vues, indépendamment des résultats de recherche. */
@Composable
internal fun GalleryControls(
    label: String,
    query: String,
    onQueryChange: (String) -> Unit,
    sort: GallerySort,
    onSort: (GallerySort) -> Unit,
    mode: GalleryDisplayMode,
    onMode: (GalleryDisplayMode) -> Unit,
    identifyBadge: Int,
    onOpenIdentify: () -> Unit,
) {
    var searching by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
    val closeSearch = {
        searching = false
        onQueryChange("")
    }
    BackHandler(enabled = searching, onBack = closeSearch)
    if (identifyBadge > 0 && !searching) {
        Surface(
            onClick = onOpenIdentify,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Row(
                Modifier.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BotanicalIcon(R.drawable.ic_sprig_botanical, null, size = 24.dp)
                Text(
                    if (identifyBadge == 1) "1 nouvelle demande d’identification"
                    else "$identifyBadge nouvelles demandes d’identification",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                )
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (searching) {
            val focus = remember { FocusRequester() }
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                keyboardOptions = singleLineKeyboardOptions(),
                keyboardActions = rememberSingleLineKeyboardActions(),
                placeholder = { Text("Rechercher une plante", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = {
                    IconButton(onClick = closeSearch) {
                        Icon(painterResource(R.drawable.ic_close_botanical), "Fermer la recherche")
                    }
                },
                modifier = Modifier.weight(1f).focusRequester(focus),
                shape = MaterialTheme.shapes.medium,
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        } else {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { searching = true }) {
                BotanicalIcon(R.drawable.ic_identify_botanical, "Rechercher une plante")
            }
        }
        Box {
            var expanded by remember { mutableStateOf(false) }
            IconButton(onClick = { expanded = true }) {
                Icon(Icons.Outlined.Tune, "Tri et affichage", tint = MaterialTheme.colorScheme.primary)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                Text("Trier par", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.primary)
                GallerySort.entries.forEach { order ->
                    DropdownMenuItem(
                        text = { Text(order.label) },
                        leadingIcon = { RadioButton(selected = order == sort, onClick = null) },
                        onClick = {
                            onSort(order)
                            expanded = false
                        },
                    )
                }
                HorizontalDivider()
                Text("Mode d’affichage", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.primary)
                GalleryDisplayMode.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        leadingIcon = { RadioButton(selected = option == mode, onClick = null) },
                        onClick = {
                            onMode(option)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

/**
 * Enveloppe un contenu « vide » (non défilable) dans une [LazyColumn] qui remplit
 * la zone, afin que le pull-to-refresh reste déclenchable même sans liste à faire
 * défiler (le geste doit trouver un conteneur défilable).
 */
@Composable
private fun RefreshableEmpty(content: @Composable () -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Box(modifier = Modifier.fillParentMaxSize()) { content() }
        }
    }
}

@Composable
private fun EmptyGallery(
    modifier: Modifier = Modifier,
    onCapture: (() -> Unit)? = null,
) {
    EmptyState(
        title = "Aucune fleur pour l'instant",
        message = "Capturez votre première fleur pour commencer votre herbier.",
        modifier = modifier,
        actionLabel = onCapture?.let { "Capturer une fleur" },
        onAction = onCapture,
    )
}

/**
 * En-tête de mois (TÂCHE 6.7) : titre du mois de capture, posé en pleine largeur
 * au-dessus des vignettes du mois correspondant.
 */
@Composable
private fun MonthHeader(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
    )
}

/** Hauteur de la poignée du fast scroller. */
private val FastScrollerThumbHeight = 48.dp

/**
 * Poignée latérale de défilement rapide (TÂCHE 6.7). On la fait glisser
 * verticalement pour parcourir la galerie ; pendant le glissement, une bulle
 * affiche le mois pointé. La position de la poignée reflète, hors glissement,
 * l'élément visible en tête de grille.
 */
@Composable
private fun BoxScope.MonthFastScroller(
    gridState: LazyGridState,
    rows: List<GalleryRow>,
    modifier: Modifier = Modifier,
) {
    val itemCount = rows.size
    if (itemCount == 0) return
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    // Fraction de défilement déduite de l'élément visible en tête (hors glissement).
    val scrollFraction by remember {
        derivedStateOf {
            val total = gridState.layoutInfo.totalItemsCount
            if (total <= 1) 0f else gridState.firstVisibleItemIndex.toFloat() / (total - 1)
        }
    }
    val fraction = (if (dragging) dragFraction else scrollFraction).coerceIn(0f, 1f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .width(28.dp),
    ) {
        val density = LocalDensity.current
        val trackHeightPx = constraints.maxHeight.toFloat()
        val thumbHeightPx = with(density) { FastScrollerThumbHeight.toPx() }
        val maxOffset = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
        val thumbOffsetPx = (fraction * maxOffset).coerceIn(0f, maxOffset)

        // Mois pointé, pour la bulle : l'en-tête le plus proche de l'index visé.
        val targetIndex = (fraction * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
        val bubbleLabel = rows.getOrNull(targetIndex)?.monthLabel()

        // Applique une position (Y relatif au rail) : met à jour la fraction et
        // défile la grille sur l'élément correspondant.
        fun seek(y: Float) {
            val f = if (trackHeightPx <= 0f) 0f else (y / trackHeightPx).coerceIn(0f, 1f)
            dragFraction = f
            val idx = (f * (itemCount - 1)).roundToInt().coerceIn(0, itemCount - 1)
            scope.launch { gridState.scrollToItem(idx) }
        }

        // Rail plein-hauteur capturant le glissement vertical.
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(28.dp)
                .pointerInput(itemCount, trackHeightPx) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            seek(offset.y)
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            seek(change.position.y)
                        },
                    )
                },
        ) {
            // Poignée.
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, thumbOffsetPx.roundToInt()) }
                    .padding(end = 4.dp)
                    .width(6.dp)
                    .height(FastScrollerThumbHeight)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }

        // Bulle du mois pointé, à gauche de la poignée, pendant le glissement.
        if (dragging && !bubbleLabel.isNullOrBlank()) {
            val bubbleGapPx = with(density) { 44.dp.toPx() }.roundToInt()
            Text(
                text = bubbleLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset {
                        IntOffset(
                            x = -bubbleGapPx,
                            y = (thumbOffsetPx + (thumbHeightPx - with(density) { 32.dp.toPx() }) / 2f)
                                .roundToInt(),
                        )
                    }
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

/** Libellé de mois lisible d'une ligne (en-tête : son libellé ; fleur : dérivé). */
private fun GalleryRow.monthLabel(): String = when (this) {
    is GalleryRow.MonthHeader -> label
    is GalleryRow.Flower -> formatMonthLabel(flower.createdAt)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FlowerThumbnail(
    flower: FlowerEntity,
    selected: Boolean,
    hasUnreadComment: Boolean,
    syncEnabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    sharedScope: FloraSharedScope? = null,
    possibleDuplicate: Boolean = false,
) {
    // Nom de l'espèce si disponible (commun → scientifique → saisie libre),
    // sinon on retombe sur la date de capture.
    val name = flower.displayName()
    val cardShape = RoundedCornerShape(18.dp)
    val cardModifier = Modifier
        .fillMaxWidth()
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .then(
            // Liseré primaire quand la vignette est sélectionnée.
            if (selected) {
                Modifier.border(
                    width = 3.dp,
                    color = MaterialTheme.colorScheme.primary,
                    shape = cardShape,
                )
            } else {
                Modifier
            },
        )
    Card(
        modifier = cardModifier,
        shape = cardShape,
    ) {
        Box {
                GalleryCover(
                    flower = flower,
                    possibleDuplicate = possibleDuplicate,
                    contentDescription = buildString {
                        append(name ?: "Fleur du ${formatCaptureDate(flower.createdAt)}")
                        if (hasUnreadComment) append(", nouveau commentaire")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.82f)
                        // Élément partagé vers l'image du détail (TÂCHE 6.17) ;
                        // no-op sans portée de transition.
                        .sharedFlowerImage(sharedScope, flower.id),
                )
                if (selected) {
                    // Pastille de sélection posée en haut à droite de la photo.
                    Text(
                        text = "✅",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                    )
                } else if (hasUnreadComment) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "💬",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                // Badge discret d'état de sync (TÂCHE 6.14), en haut à gauche : les
                // fleurs non synchronisées (en attente d'envoi ou en échec) quand la
                // sync auto est active. Masqué en mode sélection pour ne pas surcharger.
                if (!selected) {
                    flower.syncBadge(syncEnabled)?.let { badge ->
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f))
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }
            Text(
                text = name ?: formatCaptureDate(flower.createdAt),
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.72f),
                            ),
                        ),
                    )
                    .padding(start = 12.dp, top = 28.dp, end = 12.dp, bottom = 10.dp),
            )
        }
    }
}

/**
 * Variante compacte de la galerie : une miniature identifiable, le nom de la
 * plante et la date restent visibles sans ouvrir la fiche.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FlowerListItem(
    flower: FlowerEntity,
    selected: Boolean,
    hasUnreadComment: Boolean,
    syncEnabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    sharedScope: FloraSharedScope? = null,
    possibleDuplicate: Boolean = false,
) {
    val name = flower.displayName() ?: "Fleur sans nom"
    val scientificName = flower.speciesScientificName
        ?.takeIf { it.isNotBlank() && it != name }
    val cardShape = RoundedCornerShape(18.dp)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(
                if (selected) {
                    Modifier.border(3.dp, MaterialTheme.colorScheme.primary, cardShape)
                } else {
                    Modifier
                },
            ),
        shape = cardShape,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(14.dp)),
            ) {
                GalleryCover(
                    flower = flower,
                    possibleDuplicate = possibleDuplicate,
                    contentDescription = name,
                    compact = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .sharedFlowerImage(sharedScope, flower.id),
                )
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "✓",
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                scientificName?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = formatCaptureDate(flower.createdAt),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val sourceMissing = flower.remoteImageMissing && flower.remoteThumbnailUrl.isNullOrBlank()
                if (sourceMissing || flower.thumbnailModel() == null || possibleDuplicate || hasUnreadComment || flower.syncBadge(syncEnabled) != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (possibleDuplicate) {
                            Text(
                                text = stringResource(R.string.gallery_duplicate_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else if (sourceMissing || flower.thumbnailModel() == null) {
                            Text(
                                text = stringResource(
                                    if (flower.mediaPendingDownload) R.string.gallery_image_pending
                                    else R.string.gallery_image_unavailable,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (hasUnreadComment) {
                            Text(
                                text = "Nouveau commentaire",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        flower.syncBadge(syncEnabled)?.let { badge ->
                            Text(text = badge, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

private data class DuplicateReview(
    val id: Long,
    val keptId: Long,
    val serverId: String?,
)

@Composable
private fun GalleryCover(
    flower: FlowerEntity,
    possibleDuplicate: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val model = remember(flower) { flower.thumbnailModel() }
    var loadFailed by remember(model) { mutableStateOf(false) }
    val sourceMissing = flower.remoteImageMissing && flower.remoteThumbnailUrl.isNullOrBlank()
    val showPlaceholder = model == null || loadFailed || sourceMissing
    Box(
        modifier = if (showPlaceholder) {
            modifier.background(MaterialTheme.colorScheme.surfaceVariant)
        } else {
            modifier
        },
        contentAlignment = Alignment.Center,
    ) {
        if (model != null && !sourceMissing) {
            AsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                onError = { loadFailed = true },
                onSuccess = { loadFailed = false },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (showPlaceholder) {
            val statusLabel = stringResource(
                if (flower.mediaPendingDownload) R.string.gallery_image_pending
                else R.string.gallery_image_unavailable,
            )
            if (compact) {
                Icon(
                    imageVector = if (flower.mediaPendingDownload) {
                        Icons.Outlined.Schedule
                    } else {
                        Icons.Outlined.BrokenImage
                    },
                    contentDescription = statusLabel,
                    tint = if (possibleDuplicate) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 6.dp),
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    if (possibleDuplicate) {
                        Text(
                            text = stringResource(R.string.gallery_duplicate_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Emoji d'état de synchronisation à surimprimer sur une vignette (TÂCHE 6.14), ou
 * null si rien à signaler. Device-first : on ne signale l'attente que si la sync
 * auto est active ([syncEnabled]) — une fleur PENDING sync OFF est l'état de repos
 * normal. « ☁️ » = en attente d'envoi ; « ⚠️ » = dernier envoi en échec.
 */
private fun FlowerEntity.syncBadge(syncEnabled: Boolean): String? {
    if (!syncEnabled) return null
    return when (syncState) {
        SyncState.PENDING.name -> "☁️"
        SyncState.FAILED.name -> "⚠️"
        else -> null
    }
}

/** Nom d'espèce affichable (commun, scientifique ou saisie libre), ou null. */
private fun FlowerEntity.displayName(): String? =
    speciesCommonName?.takeIf { it.isNotBlank() }
        ?: speciesScientificName?.takeIf { it.isNotBlank() }
        ?: species?.takeIf { it.isNotBlank() }
