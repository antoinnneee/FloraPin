package com.florapin.app.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.florapin.app.R
import com.florapin.app.data.SavedFlowerEntity
import com.florapin.app.data.imageModel
import com.florapin.app.detail.CommentsBottomSheet
import com.florapin.app.geo.PlaceNameResolver
import com.florapin.app.likes.LikeButton
import com.florapin.app.moderation.ReportDialog
import com.florapin.app.network.dto.fullPhotoUrls
import com.florapin.app.network.dto.previewPhotoUrls
import com.florapin.app.notifications.NotificationBell
import com.florapin.app.ui.components.EmptyState
import com.florapin.app.ui.components.NetworkErrorState
import com.florapin.app.ui.components.PhotoCarousel
import com.florapin.app.ui.layout.bottomBarScrollClearance
import com.florapin.app.ui.layout.topBarHeight

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedFeedScreen(
    onOpenNotifications: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenFriends: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenProfile: (String) -> Unit = {},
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

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                expandedHeight = topBarHeight,
                title = {
                    Text(
                        text = "Partag\u00E9es",
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
                actions = {
                    Row(
                        modifier = Modifier.padding(end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SharedHeaderAction(
                            icon = R.drawable.ic_nav_map,
                            contentDescription = "Ouvrir la carte",
                            onClick = onOpenMap,
                        )
                        SharedHeaderAction(
                            icon = R.drawable.ic_friends_botanical,
                            contentDescription = "Amis",
                            onClick = onOpenFriends,
                        )
                        NotificationBell(
                            onOpen = onOpenNotifications,
                            modifier = Modifier.sharedHeaderUtilitySurface(),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { if (!state.showSelectionOnly) viewModel.refresh() },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (!state.showSelectionOnly && !state.loading && state.items.isEmpty()) {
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
}

@Composable
internal fun SharedHeaderAction(
    icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    badge: Int = 0,
    badgeContainerColor: Color? = null,
    iconSize: Dp = 28.dp,
) {
    BadgedBox(
        badge = {
            if (badge > 0) {
                Badge(
                    containerColor = badgeContainerColor
                        ?: MaterialTheme.colorScheme.primary,
                ) {
                    Text(if (badge > 99) "99+" else "$badge")
                }
            }
        },
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.sharedHeaderUtilitySurface(),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
                tint = Color.Unspecified,
            )
        }
    }
}

@Composable
private fun Modifier.sharedHeaderUtilitySurface(): Modifier {
    val shape = RoundedCornerShape(14.dp)
    return this
        .size(48.dp)
        .padding(2.dp)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortBar(selected: FeedSort, onSelect: (FeedSort) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FeedSort.entries.forEach { sort ->
            FilterChip(
                modifier = Modifier.height(32.dp),
                selected = sort == selected,
                onClick = { onSelect(sort) },
                label = {
                    Text(
                        text = sort.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedFilterBar(
    sort: FeedSort,
    onSelectSort: (FeedSort) -> Unit,
    selectionOnly: Boolean,
    onToggleSelection: (Boolean) -> Unit,
    savedCount: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!selectionOnly) {
            SortBar(selected = sort, onSelect = onSelectSort)
        }
        FilterChip(
            modifier = Modifier.height(32.dp),
            selected = selectionOnly,
            onClick = { onToggleSelection(!selectionOnly) },
            label = {
                Text(
                    text = if (savedCount > 0) "\u2605 Ma sélection ($savedCount)" else "\u2605 Ma sélection",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                )
            },
        )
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

    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            Box {
                PhotoCarousel(
                    previewModels = flower.previewPhotoUrls(),
                    fullModels = flower.fullPhotoUrls(),
                    contentDescription = "Fleur partag\u00E9e",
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
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LikeButton(
                        myReaction = flower.myReaction,
                        count = flower.likeCount,
                        onToggle = onToggleLike,
                        onReact = onReact,
                        showCount = false,
                    )
                    SaveButton(
                        saved = saved,
                        onClick = onToggleSave,
                        photoOverlay = true,
                    )
                }
            }
            Column(
                modifier = Modifier.padding(
                    start = 12.dp,
                    top = 12.dp,
                    end = 12.dp,
                    bottom = 4.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        item.ownerName?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable(onClick = onOpenProfile),
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = "Signaler ou bloquer",
                                modifier = Modifier.size(18.dp),
                            )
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
                }
                val lat = flower.latitude
                val lng = flower.longitude
                if (lat != null && lng != null) {
                    SharedLocationText(latitude = lat, longitude = lng)
                } else {
                    Text(
                        text = "\uD83D\uDCCD Sans position",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TextButton(
                    onClick = onComment,
                    modifier = Modifier.height(40.dp),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                ) {
                    Text(commentButtonLabel(flower.commentCount))
                }
            }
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
        placeName = PlaceNameResolver.resolve(context, latitude, longitude) ?: "Lieu partage"
    }
    Text(
        text = "\uD83D\uDCCD $placeName",
        style = MaterialTheme.typography.bodySmall,
    )
}
