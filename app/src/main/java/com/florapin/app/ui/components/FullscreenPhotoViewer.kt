package com.florapin.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import com.florapin.app.R
import com.florapin.app.ui.theme.Green80
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Visionneuse plein écran Option A (barre épurée) :
 * - 1 appui sur la photo masque/affiche tous les contrôles et barres système
 *   (sans texte d'incitation persistant) ; double-tap / pincement pour zoomer.
 * - Bandeau de miniatures, feuille basse Commentaires / Infos gardant la photo
 *   visible, partage & téléchargement, Retouche (si expérimentale activée), et
 *   suppression unitaire dans un groupe via `⋯`.
 */
@Composable
fun FullscreenPhotoViewer(
    models: List<Any?>,
    startIndex: Int,
    onDismiss: () -> Unit,
    thumbnailModels: List<Any?> = models,
    title: String? = null,
    subtitle: String? = null,
    showCoverBadge: Boolean = false,
    commentCount: Int? = null,
    commentsContent: (@Composable () -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
    onEnhancePhoto: ((Int) -> Unit)? = null,
    onDeletePhoto: ((index: Int, onUndoAvailable: (() -> Unit)?) -> Unit)? = null,
    canUndoDelete: Boolean = false,
    onUndoDelete: (() -> Unit)? = null,
    onMakeCoverPhoto: ((Int) -> Boolean)? = null,
    canMakeCoverAt: ((Int) -> Boolean)? = null,
) {
    if (models.isEmpty()) return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val savedGalleryText = stringResource(R.string.viewer_saved_gallery)
        val saveFailedText = stringResource(R.string.viewer_save_failed)
        val shareTitleText = stringResource(R.string.viewer_share_title)
        val shareFailedText = stringResource(R.string.viewer_share_failed)
        val coverUpdatedText = stringResource(R.string.viewer_cover_updated)
        val photoDeletedText = stringResource(R.string.viewer_photo_deleted)
        val pagerState = rememberPagerState(
            initialPage = startIndex.coerceIn(0, models.size - 1),
            pageCount = { models.size },
        )

        var zoomed by remember { mutableStateOf(false) }
        var controlsVisible by remember { mutableStateOf(true) }
        var menuExpanded by remember { mutableStateOf(false) }
        var sheetOpen by remember { mutableStateOf(false) }
        var sheetExpanded by remember { mutableStateOf(false) }
        var sheetTab by remember {
            mutableStateOf(if (commentsContent != null) ViewerSheetTab.COMMENTS else ViewerSheetTab.DETAILS)
        }
        var shareSheetOpen by remember { mutableStateOf(false) }
        var deleteDialogOpen by remember { mutableStateOf(false) }
        var busyAction by remember { mutableStateOf(false) }
        var toastMessage by remember { mutableStateOf<String?>(null) }
        var toastShowUndo by remember { mutableStateOf(false) }
        var resetZoomSignal by remember { mutableIntStateOf(0) }

        val safePage = pagerState.currentPage.coerceIn(0, models.lastIndex)
        val currentModel = models.getOrNull(safePage)
        val fileNameHint = title?.takeIf { it.isNotBlank() } ?: "florapin"

        LaunchedEffect(models.size) {
            if (pagerState.currentPage >= models.size && models.isNotEmpty()) {
                pagerState.scrollToPage(models.lastIndex)
            }
        }

        ViewerSystemBarsEffect(
            showBars = controlsVisible || sheetOpen || shareSheetOpen || deleteDialogOpen,
        )

        LaunchedEffect(toastMessage, toastShowUndo) {
            if (toastMessage != null) {
                delay(if (toastShowUndo) 4500L else 2400L)
                toastMessage = null
                toastShowUndo = false
            }
        }

        val photoFraction by animateFloatAsState(
            targetValue = when {
                !sheetOpen -> 1f
                sheetExpanded -> 0.24f
                else -> 0.46f
            },
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "viewerPhotoFraction",
        )

        val showTopChrome = (controlsVisible && !zoomed) || sheetOpen
        val showBottomChrome = controlsVisible && !zoomed && !sheetOpen
        val canDownloadOrShare = currentModel != null && !busyAction

        fun showToast(message: String, withUndo: Boolean = false) {
            toastShowUndo = withUndo
            toastMessage = message
        }

        fun triggerDownload() {
            if (!canDownloadOrShare) return
            busyAction = true
            scope.launch {
                val ok = savePhotoToGallery(context, currentModel, fileNameHint).isSuccess
                busyAction = false
                showToast(if (ok) savedGalleryText else saveFailedText)
            }
        }

        fun triggerShareIntent() {
            if (!canDownloadOrShare) return
            busyAction = true
            scope.launch {
                val result = sharePhotoToApp(
                    context = context,
                    model = currentModel,
                    nameHint = fileNameHint,
                    chooserTitle = shareTitleText,
                )
                busyAction = false
                if (result is PhotoActionResult.Error) {
                    showToast(shareFailedText)
                }
            }
        }

        fun openSheet(tab: ViewerSheetTab) {
            sheetTab = tab
            sheetExpanded = false
            sheetOpen = true
            controlsVisible = true
            resetZoomSignal++
            zoomed = false
        }

        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            // Zone photo (toujours visible en partie haute quand la feuille est ouverte).
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(photoFraction)
                    .align(Alignment.TopCenter),
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !zoomed,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    ZoomableImage(
                        model = models.getOrNull(page),
                        resetSignal = resetZoomSignal,
                        onSingleTap = {
                            when {
                                sheetOpen -> { sheetOpen = false; sheetExpanded = false }
                                menuExpanded -> menuExpanded = false
                                !zoomed -> controlsVisible = !controlsVisible
                            }
                        },
                        onZoomChange = { zoomed = it },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                ViewerScrims(showTop = showTopChrome, showBottom = showBottomChrome)

                AnimatedVisibility(
                    visible = zoomed && !sheetOpen,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
                ) {
                    Surface(
                        color = ViewerGlassStrongBg,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, ViewerGlassBorder),
                        onClick = { resetZoomSignal++; zoomed = false },
                    ) {
                        Text(
                            text = stringResource(R.string.viewer_reset_zoom),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = showTopChrome,
                enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { -it / 2 },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 2 },
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                ViewerTopBar(
                    currentPage = safePage,
                    totalCount = models.size,
                    showCoverBadge = showCoverBadge,
                    menuExpanded = menuExpanded,
                    canDownloadOrShare = canDownloadOrShare,
                    canSetCover = onMakeCoverPhoto != null && safePage > 0 && (canMakeCoverAt?.invoke(safePage) ?: true),
                    hasDetails = detailsContent != null,
                    hasDelete = onDeletePhoto != null,
                    onDismiss = onDismiss,
                    onToggleMenu = { menuExpanded = it },
                    onDownload = ::triggerDownload,
                    onShare = ::triggerShareIntent,
                    onMakeCover = {
                        if (onMakeCoverPhoto?.invoke(safePage) == true) {
                            showToast(coverUpdatedText)
                        }
                    },
                    onOpenDetails = { openSheet(ViewerSheetTab.DETAILS) },
                    onRequestDelete = { deleteDialogOpen = true },
                )
            }

            AnimatedVisibility(
                visible = showBottomChrome,
                enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 2 },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            ) {
                ViewerBottomDock(
                    models = models,
                    thumbnailModels = thumbnailModels,
                    currentPage = safePage,
                    title = title,
                    subtitle = subtitle,
                    showCoverBadge = showCoverBadge,
                    commentCount = commentCount,
                    hasComments = commentsContent != null,
                    hasDetails = detailsContent != null,
                    hasEnhance = onEnhancePhoto != null && currentModel != null,
                    canShare = canDownloadOrShare,
                    busy = busyAction,
                    onSelectPage = { index ->
                        scope.launch {
                            resetZoomSignal++
                            zoomed = false
                            pagerState.animateScrollToPage(index)
                        }
                    },
                    onOpenComments = { openSheet(ViewerSheetTab.COMMENTS) },
                    onOpenDetails = { openSheet(ViewerSheetTab.DETAILS) },
                    onEnhance = { onEnhancePhoto?.invoke(safePage) },
                    onOpenShareSheet = { shareSheetOpen = true },
                )
            }

            AnimatedVisibility(
                visible = sheetOpen && (commentsContent != null || detailsContent != null),
                enter = slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it },
                exit = slideOutVertically(tween(240)) { it },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .fillMaxHeight(if (sheetExpanded) 0.78f else 0.56f),
            ) {
                ViewerInfoCommentsSheet(
                    selectedTab = sheetTab,
                    expanded = sheetExpanded,
                    commentCount = commentCount,
                    commentsContent = commentsContent,
                    detailsContent = detailsContent,
                    onSelectTab = { sheetTab = it },
                    onToggleExpanded = { sheetExpanded = !sheetExpanded },
                    onExpand = { sheetExpanded = true },
                    onCollapseOrClose = {
                        if (sheetExpanded) sheetExpanded = false else sheetOpen = false
                    },
                    onClose = { sheetOpen = false; sheetExpanded = false },
                )
            }

            ViewerToast(
                message = toastMessage,
                showUndo = toastShowUndo && canUndoDelete && onUndoDelete != null,
                bottomPadding = if (sheetOpen) 24.dp else 132.dp,
                onUndo = {
                    toastMessage = null
                    toastShowUndo = false
                    onUndoDelete?.invoke()
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )

            if (shareSheetOpen && currentModel != null) {
                ViewerShareSheet(
                    thumbnailModel = thumbnailModels.getOrNull(safePage) ?: currentModel,
                    title = title,
                    currentPage = safePage,
                    totalCount = models.size,
                    onDownload = { shareSheetOpen = false; triggerDownload() },
                    onShareOtherApp = { shareSheetOpen = false; triggerShareIntent() },
                    onDismiss = { shareSheetOpen = false },
                )
            }

            if (deleteDialogOpen && onDeletePhoto != null) {
                ViewerDeletePhotoDialog(
                    thumbnailModel = thumbnailModels.getOrNull(safePage) ?: currentModel,
                    currentPage = safePage,
                    totalCount = models.size,
                    onConfirm = {
                        deleteDialogOpen = false
                        val targetIndex = safePage
                        onDeletePhoto(targetIndex) {
                            showToast(photoDeletedText, withUndo = true)
                        }
                        if (toastMessage == null) {
                            showToast(photoDeletedText, withUndo = onUndoDelete != null)
                        }
                    },
                    onDismiss = { deleteDialogOpen = false },
                )
            }
        }
    }
}

@Composable
private fun ViewerSystemBarsEffect(showBars: Boolean) {
    val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
    LaunchedEffect(dialogWindow, showBars) {
        val window = dialogWindow ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (showBars) controller.show(WindowInsetsCompat.Type.systemBars())
        else controller.hide(WindowInsetsCompat.Type.systemBars())
    }
    DisposableEffect(dialogWindow) {
        onDispose {
            val window = dialogWindow ?: return@onDispose
            WindowCompat.getInsetsController(window, window.decorView)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.ViewerScrims(
    showTop: Boolean,
    showBottom: Boolean,
) {
    AnimatedVisibility(
        visible = showTop,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(180)),
        modifier = Modifier.align(Alignment.TopCenter),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(112.dp).background(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.68f), Color.Transparent)),
            ),
        )
    }
    AnimatedVisibility(
        visible = showBottom,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(180)),
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(180.dp).background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.42f), Color.Black.copy(alpha = 0.82f)),
                ),
            ),
        )
    }
}

@Composable
private fun ViewerToast(
    message: String?,
    showUndo: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 2 },
        exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 2 },
        modifier = modifier.navigationBarsPadding().padding(bottom = bottomPadding, start = 16.dp, end = 16.dp),
    ) {
        Surface(
            color = ViewerGlassStrongBg,
            shape = CircleShape,
            border = BorderStroke(1.dp, ViewerGlassBorder),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = message.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (showUndo) {
                    Text(
                        text = stringResource(R.string.viewer_undo),
                        color = Green80,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(onClick = onUndo),
                    )
                }
            }
        }
    }
}

/**
 * Image zoomable par pincement + double-tap, avec déplacement quand zoomée.
 * Un simple appui déclenche [onSingleTap] pour masquer/afficher les contrôles.
 */
@Composable
private fun ZoomableImage(
    model: Any?,
    resetSignal: Int,
    onSingleTap: () -> Unit,
    onZoomChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    fun reset() {
        scale = 1f; offsetX = 0f; offsetY = 0f
        onZoomChange(false)
    }

    LaunchedEffect(resetSignal) {
        if (resetSignal > 0 && scale > 1f) reset()
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (scale > 1f) reset() else { scale = 2.5f; onZoomChange(true) }
                    },
                )
            }
            .pointerInput(Unit) {
                // Capture uniquement le pincement (>= 2 doigts) ou le pan quand zoomée
                // pour préserver le swipe horizontal du HorizontalPager parent.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val multiTouch = event.changes.count { it.pressed } >= 2
                        if (multiTouch || scale > 1f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            if (scale > 1f) {
                                offsetX += pan.x
                                offsetY += pan.y
                                onZoomChange(true)
                            } else {
                                offsetX = 0f; offsetY = 0f
                                onZoomChange(false)
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = model,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offsetX, translationY = offsetY),
        )
    }
}
