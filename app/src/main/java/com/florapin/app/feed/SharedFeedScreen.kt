package com.florapin.app.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.florapin.app.R
import com.florapin.app.data.SavedFlowerEntity
import com.florapin.app.data.imageModel
import com.florapin.app.detail.CommentsBottomSheet
import com.florapin.app.detail.FlowerCommentsPanel
import com.florapin.app.geo.PlaceNameResolver
import com.florapin.app.identify.IdentifyScreen
import com.florapin.app.likes.LikeButton
import com.florapin.app.moderation.ReportDialog
import com.florapin.app.network.dto.fullPhotoUrls
import com.florapin.app.network.dto.previewPhotoUrls
import com.florapin.app.notifications.NotificationBell
import com.florapin.app.ui.components.BotanicalIcon
import com.florapin.app.ui.components.EmptyState
import com.florapin.app.ui.components.FloraAvatar
import com.florapin.app.ui.components.NetworkErrorState
import com.florapin.app.ui.components.PhotoCarousel
import com.florapin.app.ui.layout.bottomBarScrollClearance
import com.florapin.app.ui.layout.topBarHeight

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedFeedScreen(
    onOpenNotifications: () -> Unit,
    onOpenMap: () -> Unit,
    identification: Boolean,
    identifyBadge: Int,
    onTabChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onOpenProfile: (String) -> Unit = {},
) {
    val feedState = rememberSaveableStateHolder()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                expandedHeight = topBarHeight,
                title = { Text("Partagées", color = MaterialTheme.colorScheme.primary) },
                actions = {
                    IconButton(onClick = onOpenMap) {
                        BotanicalIcon(R.drawable.ic_map_botanical, "Ouvrir la carte")
                    }
                    NotificationBell(onOpen = onOpenNotifications, modifier = Modifier.padding(end = 8.dp))
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SharedTabs(identification, identifyBadge, onTabChange)
            // Le fil n'est chargé et marqué vu qu'une fois réellement ouvert.
            if (identification) {
                IdentifyScreen(
                    onBack = null,
                    onOpenProfile = onOpenProfile,
                    modifier = Modifier.padding(bottom = bottomBarScrollClearance),
                )
            } else {
                feedState.SaveableStateProvider("feed") {
                    SharedPhotos(onOpenProfile)
                }
            }
        }
    }
}

@Composable
internal fun SharedTabs(identification: Boolean, identifyBadge: Int, onTabChange: (Boolean) -> Unit) {
    TabRow(selectedTabIndex = if (identification) 1 else 0) {
        Tab(selected = !identification, onClick = { onTabChange(false) }, text = { Text("Fil") })
        Tab(
            selected = identification,
            onClick = { onTabChange(true) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Identification")
                    if (!identification && identifyBadge > 0) {
                        Badge(containerColor = MaterialTheme.colorScheme.primary) {
                            Text(if (identifyBadge > 99) "99+" else identifyBadge.toString())
                        }
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedPhotos(
    onOpenProfile: (String) -> Unit,
    viewModel: SharedFeedViewModel = viewModel(
        factory = SharedFeedViewModel.factory(androidx.compose.ui.platform.LocalContext.current),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    var commentsFor by remember { mutableStateOf<String?>(null) }
    var reportTarget by remember { mutableStateOf<SharedFlowerItem?>(null) }
    var blockTarget by remember { mutableStateOf<SharedFlowerItem?>(null) }

    commentsFor?.let { flowerId ->
        CommentsBottomSheet(
            flowerServerId = flowerId,
            onOpenProfile = onOpenProfile,
            onDismiss = {
                commentsFor = null
                viewModel.refresh()
            },
        )
    }

    reportTarget?.let { target ->
        ReportDialog(
            targetType = "flower",
            targetLabel = "cette publication",
            targetUserId = target.flower.ownerId,
            flowerId = target.flower.id,
            onDismiss = { reportTarget = null },
            onReported = { alsoBlocked ->
                reportTarget = null
                if (alsoBlocked) {
                    viewModel.removeOwnerLocally(target.flower.ownerId)
                } else {
                    viewModel.removeFlowerLocally(target.flower.id)
                }
            },
        )
    }

    blockTarget?.let { target ->
        val name = target.ownerName?.ifBlank { "cet utilisateur" } ?: "cet utilisateur"
        AlertDialog(
            onDismissRequest = { blockTarget = null },
            title = { Text("Bloquer $name ?") },
            text = {
                Text("Vous ne verrez plus ses publications ni ses commentaires, et vos partages mutuels seront révoqués.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        blockTarget = null
                        viewModel.blockUser(target.flower.ownerId)
                    },
                ) { Text("Bloquer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { blockTarget = null }) { Text("Annuler") }
            },
        )
    }

    PullToRefreshBox(
        isRefreshing = state.refreshing,
        onRefresh = { if (!state.showSelectionOnly) viewModel.refresh() },
        modifier = Modifier
            .fillMaxSize(),
    ) {
        if (!state.showSelectionOnly && !state.loading && state.items.isEmpty() && state.saved.isEmpty()) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item {
                    Box(modifier = Modifier.fillParentMaxSize()) {
                        val error = state.error
                        if (error != null) {
                            NetworkErrorState(
                                info = error,
                                onRetry = { viewModel.load() },
                            )
                        } else {
                            EmptyState(
                                title = "Rien de partag\u00E9",
                                message = "Aucune fleur partag\u00E9e avec vous pour l'instant.",
                            )
                        }
                    }
                }
            }
            return@PullToRefreshBox
        }

        val listState = rememberLazyStaggeredGridState()
        val rows = remember(state.items) { groupFeed(state.items) }
        val separatorRow = remember(rows, state.newSeparatorIndex) {
            separatorRowIndex(state.items, rows, state.newSeparatorIndex)
        }
        val expandedBatches = remember { mutableStateListOf<String>() }

        val shouldLoadMore by remember {
            derivedStateOf {
                val info = listState.layoutInfo
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 3
            }
        }
        LaunchedEffect(shouldLoadMore, state.items.size, state.showSelectionOnly) {
            if (shouldLoadMore && !state.showSelectionOnly) viewModel.loadMore()
        }

        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(2),
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                top = 12.dp,
                end = 12.dp,
                bottom = bottomBarScrollClearance + 12.dp,
            ),
            verticalItemSpacing = 12.dp,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "filter-bar", span = StaggeredGridItemSpan.FullLine) {
                FeedFilterBar(
                    sort = state.sort,
                    onSelectSort = viewModel::setSort,
                    selectionOnly = state.showSelectionOnly,
                    onToggleSelection = viewModel::setShowSelectionOnly,
                    savedCount = state.saved.size,
                )
            }
            if (state.showSelectionOnly) {
                if (state.saved.isEmpty()) {
                    item(key = "selection-empty", span = StaggeredGridItemSpan.FullLine) {
                        EmptyState(
                            title = "S\u00E9lection vide",
                            message = "Enregistrez une fleur d'ami avec \u2B50 " +
                                "pour la retrouver ici, m\u00EAme hors ligne.",
                        )
                    }
                } else {
                    items(
                        state.saved,
                        key = { "saved:${it.serverId}" },
                        span = { StaggeredGridItemSpan.FullLine },
                    ) { saved ->
                        SavedFlowerCard(
                            saved = saved,
                            onRemove = { viewModel.removeSaved(saved.serverId) },
                        )
                    }
                }
                return@LazyVerticalStaggeredGrid
            }
            rows.forEachIndexed { index, row ->
                if (index == separatorRow) {
                    item(key = "new-separator", span = StaggeredGridItemSpan.FullLine) {
                        NewSinceLastVisitSeparator()
                    }
                }
                when (row) {
                    is FeedRow.Single -> item(key = row.key) {
                        SharedFlowerCard(
                            item = row.item,
                            saved = row.item.flower.id in state.savedIds,
                            onToggleSave = { viewModel.toggleSaved(row.item) },
                            onToggleLike = { viewModel.toggleLike(row.item.flower.id) },
                            onReact = { code -> viewModel.react(row.item.flower.id, code) },
                            onComment = { commentsFor = row.item.flower.id },
                            onOpenProfile = { onOpenProfile(row.item.flower.ownerId) },
                            onReport = { reportTarget = row.item },
                            onBlockOwner = { blockTarget = row.item },
                        )
                    }
                    is FeedRow.Batch -> item(key = row.key, span = StaggeredGridItemSpan.FullLine) {
                        val expanded = row.key in expandedBatches
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            BatchHeaderCard(
                                row = row,
                                expanded = expanded,
                                onToggle = {
                                    if (expanded) expandedBatches.remove(row.key)
                                    else expandedBatches.add(row.key)
                                },
                            )
                            if (expanded) {
                                row.items.forEach { batchItem ->
                                    SharedFlowerCard(
                                        item = batchItem,
                                        saved = batchItem.flower.id in state.savedIds,
                                        onToggleSave = { viewModel.toggleSaved(batchItem) },
                                        onToggleLike = { viewModel.toggleLike(batchItem.flower.id) },
                                        onReact = { code -> viewModel.react(batchItem.flower.id, code) },
                                        onComment = { commentsFor = batchItem.flower.id },
                                        onOpenProfile = { onOpenProfile(batchItem.flower.ownerId) },
                                        onReport = { reportTarget = batchItem },
                                        onBlockOwner = { blockTarget = batchItem },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (state.loadingMore) {
                item(key = "loading-more", span = StaggeredGridItemSpan.FullLine) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

@Composable
internal fun FeedFilterBar(
    sort: FeedSort,
    onSelectSort: (FeedSort) -> Unit,
    selectionOnly: Boolean,
    onToggleSelection: (Boolean) -> Unit,
    savedCount: Int,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            var expanded by remember { mutableStateOf(false) }
            if (!selectionOnly) {
                TextButton(onClick = { expanded = true }) {
                    Text(sort.label)
                    Icon(Icons.Outlined.KeyboardArrowDown, "Trier les photos")
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    FeedSort.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            onClick = {
                                expanded = false
                                onSelectSort(option)
                            },
                        )
                    }
                }
            } else {
                TextButton(onClick = { onToggleSelection(false) }) { Text("Tout le fil") }
            }
        }
        TextButton(onClick = { onToggleSelection(!selectionOnly) }) {
            Icon(if (selectionOnly) Icons.Filled.Star else Icons.Outlined.StarOutline, null)
            Text(
                if (selectionOnly) "Ma sélection ($savedCount)" else "Ma sélection",
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun SaveButton(
    saved: Boolean,
    onClick: () -> Unit,
    photoOverlay: Boolean = false,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (photoOverlay) {
            MaterialTheme.colorScheme.scrim.copy(alpha = 0.34f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (photoOverlay) 0.dp else 1.dp,
        modifier = Modifier.size(40.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (saved) Icons.Filled.Star else Icons.Outlined.StarOutline,
                contentDescription = if (saved) {
                    "Retirer de Ma sélection"
                } else {
                    "Ajouter à Ma sélection"
                },
                tint = if (saved) {
                    Color(0xFFFFD54F)
                } else if (photoOverlay) {
                    Color.White
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun SavedFlowerCard(
    saved: SavedFlowerEntity,
    onRemove: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncImage(
                model = saved.imageModel(),
                contentDescription = "Fleur enregistr\u00E9e",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = saved.species?.takeIf { it.isNotBlank() }?.let {
                        "\uD83C\uDF3F $it"
                    } ?: "\uD83C\uDF38 Fleur enregistr\u00E9e",
                    style = MaterialTheme.typography.bodyLarge,
                )
                saved.ownerName?.let {
                    Text("Partag\u00E9e par $it", style = MaterialTheme.typography.bodySmall)
                }
                val lat = saved.latitude
                val lng = saved.longitude
                if (lat != null && lng != null) {
                    SharedLocationText(latitude = lat, longitude = lng)
                }
            }
            SaveButton(saved = true, onClick = onRemove)
        }
    }
}

@Composable
private fun NewSinceLastVisitSeparator() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f))
        Text(
            text = "Nouveau depuis votre derni\u00E8re visite",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        HorizontalDivider(modifier = Modifier.weight(1f))
    }
}

@Composable
private fun BatchHeaderCard(
    row: FeedRow.Batch,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val count = row.items.size
    val who = row.ownerName ?: "Un ami"
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.items.take(3).forEach { item ->
                    AsyncImage(
                        model = item.flower.previewPhotoUrls().firstOrNull(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$who a partag\u00E9 $count fleurs",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = if (expanded) {
                        "Toucher pour r\u00E9duire"
                    } else {
                        "Toucher pour ouvrir le lot"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = if (expanded) "\u25B2" else "\u25BC",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
internal fun SharedFlowerCard(
    item: SharedFlowerItem,
    saved: Boolean,
    onToggleSave: () -> Unit,
    onToggleLike: () -> Unit,
    onReact: (String) -> Unit,
    onComment: () -> Unit,
    onOpenProfile: () -> Unit = {},
    onReport: () -> Unit = {},
    onBlockOwner: () -> Unit = {},
) {
    val flower = item.flower
    var menuExpanded by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.clip(MaterialTheme.shapes.medium)) {
            PhotoCarousel(
                previewModels = flower.previewPhotoUrls(),
                fullModels = flower.fullPhotoUrls(),
                contentDescription = "Fleur partag\u00E9e",
                viewerTitle = flower.species?.takeIf { it.isNotBlank() } ?: "Fleur partag\u00E9e",
                viewerSubtitle = item.ownerName?.takeIf { it.isNotBlank() },
                viewerCommentCount = flower.commentCount,
                viewerCommentsContent = {
                    FlowerCommentsPanel(
                        flowerServerId = flower.id,
                        onOpenProfile = { onOpenProfile() },
                    )
                },
                viewerDetailsContent = if (flower.notes.isNotBlank() || flower.tags.isNotEmpty()) {
                    {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (flower.notes.isNotBlank()) {
                                Text(
                                    text = flower.notes,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            if (flower.tags.isNotEmpty()) {
                                Text(
                                    text = flower.tags.joinToString(" · "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
            )
            flower.species?.takeIf { it.isNotBlank() }?.let { species ->
                Text(
                    text = species,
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
                        .padding(
                            start = 12.dp,
                            top = 28.dp,
                            end = 12.dp,
                            bottom = 10.dp,
                        ),
                )
            }
            Box(Modifier.align(Alignment.TopStart).padding(4.dp)) {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(40.dp).background(Color.Black.copy(alpha = 0.34f), CircleShape),
                ) {
                    Icon(Icons.Filled.MoreVert, "Signaler ou bloquer", tint = Color.White)
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Signaler cette publication") },
                        onClick = {
                            menuExpanded = false
                            onReport()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Bloquer cet utilisateur", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onBlockOwner()
                        },
                    )
                }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                SaveButton(saved = saved, onClick = onToggleSave, photoOverlay = true)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).clickable(onClick = onOpenProfile).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FloraAvatar(item.ownerAvatarUrl, flower.ownerId, null, Modifier.size(28.dp))
                Text(
                    item.ownerName ?: "Un ami",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LikeButton(
                myReaction = flower.myReaction,
                count = flower.likeCount,
                onToggle = onToggleLike,
                onReact = onReact,
                showCount = false,
                onPhoto = false,
            )
            IconButton(onClick = onComment, modifier = Modifier.size(40.dp)) {
                BadgedBox(badge = {
                    if (flower.commentCount > 0) Badge { Text(flower.commentCount.toString()) }
                }) {
                    Icon(Icons.Outlined.ChatBubbleOutline, commentButtonLabel(flower.commentCount), Modifier.size(21.dp))
                }
            }
        }
        if (flower.latitude != null && flower.longitude != null) {
            SharedLocationText(latitude = flower.latitude, longitude = flower.longitude)
        }
    }
}

internal fun commentButtonLabel(commentCount: Int): String =
    "\uD83D\uDCAC Commenter (${commentCount.coerceAtLeast(0)})"

@Composable
private fun SharedLocationText(latitude: Double, longitude: Double) {
    val context = LocalContext.current
    var placeName by remember(context, latitude, longitude) {
        mutableStateOf("Localisation")
    }
    LaunchedEffect(context, latitude, longitude) {
        placeName = PlaceNameResolver.resolve(context, latitude, longitude) ?: "Lieu partagé"
    }
    Text(
        text = "\uD83D\uDCCD $placeName",
        style = MaterialTheme.typography.bodySmall,
    )
}
