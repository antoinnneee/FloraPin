package com.florapin.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.florapin.app.R

internal enum class ViewerSheetTab { COMMENTS, DETAILS }

/** Feuille basse partielle : Commentaires & Infos tout en gardant la photo visible. */
@Composable
internal fun ViewerInfoCommentsSheet(
    selectedTab: ViewerSheetTab,
    expanded: Boolean,
    commentCount: Int?,
    commentsContent: (@Composable () -> Unit)?,
    detailsContent: (@Composable () -> Unit)?,
    onSelectTab: (ViewerSheetTab) -> Unit,
    onToggleExpanded: () -> Unit,
    onExpand: () -> Unit,
    onCollapseOrClose: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        tonalElevation = 2.dp,
        shadowElevation = 12.dp,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures { _, dragAmount ->
                            if (dragAmount < -14f) onExpand()
                            else if (dragAmount > 26f) onCollapseOrClose()
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                        .clickable(onClick = onToggleExpanded),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (commentsContent != null) {
                            val label = if (commentCount != null) {
                                stringResource(R.string.viewer_comments_count, commentCount)
                            } else {
                                stringResource(R.string.viewer_comments)
                            }
                            SheetTabPill(
                                text = label,
                                selected = selectedTab == ViewerSheetTab.COMMENTS,
                                onClick = { onSelectTab(ViewerSheetTab.COMMENTS) },
                            )
                        }
                        if (detailsContent != null) {
                            SheetTabPill(
                                text = stringResource(R.string.viewer_info),
                                selected = selectedTab == ViewerSheetTab.DETAILS,
                                onClick = { onSelectTab(ViewerSheetTab.DETAILS) },
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onToggleExpanded) {
                            Icon(
                                imageVector = if (expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ExpandLess,
                                contentDescription = stringResource(
                                    if (expanded) R.string.viewer_collapse_sheet else R.string.viewer_expand_sheet,
                                ),
                            )
                        }
                        IconButton(onClick = onClose) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.viewer_close))
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (selectedTab == ViewerSheetTab.COMMENTS && commentsContent != null) {
                    commentsContent()
                } else {
                    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        detailsContent?.invoke()
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetTabPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        onClick = onClick,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

/** Feuille Partager & Télécharger (Option A). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ViewerShareSheet(
    thumbnailModel: Any?,
    title: String?,
    currentPage: Int,
    totalCount: Int,
    onDownload: () -> Unit,
    onShareOtherApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ViewerPhotoHeader(
                thumbnailModel = thumbnailModel,
                heading = stringResource(R.string.viewer_share_photo_label, currentPage + 1, totalCount),
                subheading = title,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(
                    onClick = onDownload,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(vertical = 16.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.Download, contentDescription = null)
                        Text(stringResource(R.string.viewer_download), style = MaterialTheme.typography.labelLarge)
                    }
                }
                Button(
                    onClick = onShareOtherApp,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(vertical = 16.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.Share, contentDescription = null)
                        Text(stringResource(R.string.viewer_share_other_app), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Text(
                text = stringResource(R.string.viewer_share_save_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Confirmation de suppression unitaire d'une photo du groupe. */
@Composable
internal fun ViewerDeletePhotoDialog(
    thumbnailModel: Any?,
    currentPage: Int,
    totalCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isLast = totalCount <= 1
    val isCover = currentPage == 0 && !isLast
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ViewerPhotoHeader(
                    thumbnailModel = thumbnailModel,
                    heading = stringResource(R.string.viewer_delete_title),
                    subheading = if (isLast) {
                        stringResource(R.string.viewer_delete_last_subtitle)
                    } else {
                        stringResource(R.string.viewer_delete_subtitle, currentPage + 1, totalCount)
                    },
                )
                if (isCover) {
                    ViewerNoticeBanner(
                        icon = Icons.Outlined.Info,
                        iconTint = MaterialTheme.colorScheme.primary,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        text = stringResource(R.string.viewer_delete_cover_warning),
                    )
                }
                if (isLast) {
                    ViewerNoticeBanner(
                        icon = Icons.Outlined.WarningAmber,
                        iconTint = MaterialTheme.colorScheme.onErrorContainer,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        text = stringResource(R.string.viewer_delete_last_warning),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.delete_flower_cancel))
                    }
                    if (!isLast) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Button(
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            onClick = onConfirm,
                        ) {
                            Text(stringResource(R.string.viewer_delete_confirm))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerPhotoHeader(thumbnailModel: Any?, heading: String, subheading: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AsyncImage(
            model = thumbnailModel,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = heading, style = MaterialTheme.typography.titleMedium)
            if (!subheading.isNullOrBlank()) {
                Text(
                    text = subheading,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ViewerNoticeBanner(
    icon: ImageVector,
    iconTint: Color,
    containerColor: Color,
    contentColor: Color,
    text: String,
) {
    Surface(shape = RoundedCornerShape(16.dp), color = containerColor, contentColor = contentColor) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
            Text(text = text, style = MaterialTheme.typography.bodySmall)
        }
    }
}
