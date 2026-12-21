package com.florapin.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.florapin.app.R
import com.florapin.app.ui.theme.Green80
import com.florapin.app.ui.theme.md_light_onPrimaryContainer

internal val ViewerGlassBg = Color(0xFF101612).copy(alpha = 0.62f)
internal val ViewerGlassStrongBg = Color(0xFF101612).copy(alpha = 0.78f)
internal val ViewerGlassBorder = Color.White.copy(alpha = 0.16f)

@Composable
internal fun ViewerTopBar(
    currentPage: Int,
    totalCount: Int,
    showCoverBadge: Boolean,
    menuExpanded: Boolean,
    canDownloadOrShare: Boolean,
    canSetCover: Boolean,
    hasDetails: Boolean,
    hasDelete: Boolean,
    onDismiss: () -> Unit,
    onToggleMenu: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onMakeCover: () -> Unit,
    onOpenDetails: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        GlassIconButton(
            onClick = onDismiss,
            contentDescription = stringResource(R.string.viewer_close),
        ) {
            Icon(Icons.Outlined.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }

        if (totalCount > 1 || (showCoverBadge && currentPage == 0)) {
            Surface(
                color = ViewerGlassBg,
                shape = CircleShape,
                border = BorderStroke(1.dp, ViewerGlassBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (totalCount > 1) {
                        Text(
                            text = stringResource(R.string.viewer_counter, currentPage + 1, totalCount),
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (showCoverBadge && currentPage == 0) {
                        Surface(color = Green80.copy(alpha = 0.24f), shape = CircleShape) {
                            Text(
                                text = stringResource(R.string.viewer_cover_badge),
                                color = Green80,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(modifier = Modifier.size(48.dp))
        }

        Box {
            GlassIconButton(
                onClick = { onToggleMenu(true) },
                contentDescription = stringResource(R.string.viewer_more_actions),
            ) {
                Icon(Icons.Filled.MoreVert, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { onToggleMenu(false) },
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.viewer_download_device)) },
                    leadingIcon = { Icon(Icons.Outlined.Download, null, tint = MaterialTheme.colorScheme.primary) },
                    enabled = canDownloadOrShare,
                    onClick = { onToggleMenu(false); onDownload() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.viewer_share_app)) },
                    leadingIcon = { Icon(Icons.Outlined.Share, null, tint = MaterialTheme.colorScheme.primary) },
                    enabled = canDownloadOrShare,
                    onClick = { onToggleMenu(false); onShare() },
                )
                if (canSetCover) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_make_cover)) },
                        leadingIcon = { Icon(Icons.Outlined.StarOutline, null, tint = MaterialTheme.colorScheme.primary) },
                        onClick = { onToggleMenu(false); onMakeCover() },
                    )
                }
                if (hasDetails) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.viewer_details_location)) },
                        leadingIcon = { Icon(Icons.Outlined.Info, null) },
                        onClick = { onToggleMenu(false); onOpenDetails() },
                    )
                }
                if (hasDelete) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    val canDelete = totalCount > 1
                    val tint = if (canDelete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (canDelete) {
                                    stringResource(R.string.viewer_delete_photo_index, currentPage + 1)
                                } else {
                                    stringResource(R.string.viewer_delete_last_label)
                                },
                                color = tint,
                            )
                        },
                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = tint) },
                        onClick = { onToggleMenu(false); onRequestDelete() },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ViewerBottomDock(
    models: List<Any?>,
    thumbnailModels: List<Any?>,
    currentPage: Int,
    title: String?,
    subtitle: String?,
    showCoverBadge: Boolean,
    commentCount: Int?,
    hasComments: Boolean,
    hasDetails: Boolean,
    hasEnhance: Boolean,
    canShare: Boolean,
    busy: Boolean,
    onSelectPage: (Int) -> Unit,
    onOpenComments: () -> Unit,
    onOpenDetails: () -> Unit,
    onEnhance: () -> Unit,
    onOpenShareSheet: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!title.isNullOrBlank() || !subtitle.isNullOrBlank()) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                if (!title.isNullOrBlank()) {
                    Text(
                        text = title,
                        color = Color.White,
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = Color.White.copy(alpha = 0.78f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (models.size > 1) {
            ViewerFilmstrip(
                models = models,
                thumbnailModels = thumbnailModels,
                currentPage = currentPage,
                showCoverBadge = showCoverBadge,
                onSelectPage = onSelectPage,
            )
        }

        // Barre d'actions flottante Option A (épurée).
        Surface(
            color = ViewerGlassStrongBg,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, ViewerGlassBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (hasComments) {
                    val label = commentCount?.toString() ?: stringResource(R.string.viewer_comments)
                    val cd = if (commentCount != null) {
                        stringResource(R.string.viewer_comments_count, commentCount)
                    } else {
                        stringResource(R.string.viewer_comments)
                    }
                    DockGhostButton(onClick = onOpenComments, contentDescription = cd, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.ChatBubbleOutline, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                } else if (hasDetails) {
                    val cd = stringResource(R.string.viewer_info)
                    DockGhostButton(onClick = onOpenDetails, contentDescription = cd, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.Info, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text(cd, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }

                if (hasEnhance) {
                    DockGhostButton(
                        onClick = onEnhance,
                        contentDescription = stringResource(R.string.photo_enhance),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.viewer_enhance),
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                }

                val soloShare = !hasComments && !hasDetails && !hasEnhance
                Surface(
                    color = Green80,
                    contentColor = md_light_onPrimaryContainer,
                    shape = RoundedCornerShape(18.dp),
                    onClick = onOpenShareSheet,
                    enabled = canShare,
                    modifier = Modifier.height(48.dp).then(if (soloShare) Modifier.fillMaxWidth() else Modifier),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = md_light_onPrimaryContainer,
                            )
                        } else {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Text(
                            text = stringResource(R.string.viewer_share),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerFilmstrip(
    models: List<Any?>,
    thumbnailModels: List<Any?>,
    currentPage: Int,
    showCoverBadge: Boolean,
    onSelectPage: (Int) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(currentPage) { listState.animateScrollToItem(currentPage) }

    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp),
    ) {
        itemsIndexed(models) { index, model ->
            val selected = index == currentPage
            val cd = stringResource(R.string.viewer_thumbnail_cd, index + 1)
            Box(
                modifier = Modifier
                    .size(if (selected) 46.dp else 42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) Green80 else Color.White.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    .graphicsLayer { alpha = if (selected) 1f else 0.62f }
                    .semantics { contentDescription = cd }
                    .clickable(role = Role.Button) { onSelectPage(index) },
            ) {
                AsyncImage(
                    model = thumbnailModels.getOrNull(index) ?: model,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (showCoverBadge && index == 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(3.dp)
                            .size(7.dp)
                            .background(Green80, CircleShape)
                            .border(1.dp, Color.Black.copy(alpha = 0.6f), CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    content: @Composable () -> Unit,
) {
    Surface(
        color = ViewerGlassBg,
        shape = CircleShape,
        border = BorderStroke(1.dp, ViewerGlassBorder),
        onClick = onClick,
        modifier = Modifier.size(48.dp).semantics { this.contentDescription = contentDescription },
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun DockGhostButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(18.dp))
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = Color.White),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        content()
    }
}
