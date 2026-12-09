package com.florapin.app.detail

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.florapin.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

@Composable
internal fun PhotoEnhancementDialog(target: EditablePhoto, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val enhancement = remember(context) { GalleryPhotoEnhancement(context) }
    val dismiss by rememberUpdatedState(onDismiss)
    var comparison by remember(target) { mutableStateOf<PhotoComparison?>(null) }
    var saving by remember(target) { mutableStateOf(false) }
    var failed by remember(target) { mutableStateOf(false) }
    val confirmation = remember(target) { CompletableDeferred<Unit>() }

    LaunchedEffect(target) {
        try {
            val saved = enhancement.edit(target) { prepared ->
                comparison = prepared
                confirmation.await()
                true
            }
            if (saved) dismiss()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed = true
            Log.w("PhotoEnhancement", "Photo indisponible", error)
        } catch (error: LinkageError) {
            failed = true
            Log.w("PhotoEnhancement", "LiteRT indisponible", error)
        } catch (error: OutOfMemoryError) {
            failed = true
            Log.w("PhotoEnhancement", "Mémoire insuffisante", error)
        } finally {
            saving = false
        }
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.photo_enhance),
                style = MaterialTheme.typography.titleLarge,
            )
            val current = comparison
            when {
                failed -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.photo_enhance_failed), textAlign = TextAlign.Center)
                }
                current != null -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.photo_enhance_original))
                        Text(stringResource(R.string.photo_enhance_improved))
                    }
                    PhotoComparisonView(current, Modifier.weight(1f).fillMaxWidth())
                }
                else -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.photo_enhance_processing))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !saving,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.photo_enhance_discard), textAlign = TextAlign.Center)
                }
                if (!failed && current != null) {
                    Button(
                        onClick = {
                            saving = true
                            confirmation.complete(Unit)
                        },
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(
                            if (saving) R.string.photo_enhance_saving else R.string.photo_enhance_apply,
                        ))
                    }
                }
            }
        }
    }
}

@Composable
internal fun PhotoComparisonView(comparison: PhotoComparison, modifier: Modifier = Modifier) {
    var divider by remember(comparison) { mutableFloatStateOf(0.5f) }
    val label = stringResource(R.string.photo_enhance_divider)
    val aspect = comparison.dimensions.width.toFloat() / comparison.dimensions.height
    BoxWithConstraints(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        val imageWidth = minOf(maxWidth, maxHeight * aspect)
        Box(
            Modifier
                .size(imageWidth, imageWidth / aspect)
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(1f - divider, 0f..1f)
                    setProgress { value ->
                        divider = (1f - value).coerceIn(0f, 1f)
                        true
                    }
                }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    val delta = when (event.key) {
                        Key.DirectionLeft -> -0.05f
                        Key.DirectionRight -> 0.05f
                        else -> return@onKeyEvent false
                    }
                    divider = (divider + delta).coerceIn(0f, 1f)
                    true
                }
                .focusable()
                .pointerInput(comparison) {
                    detectTapGestures { point -> divider = (point.x / size.width).coerceIn(0f, 1f) }
                }
                .pointerInput(comparison) {
                    detectHorizontalDragGestures(
                        onDragStart = { divider = (it.x / size.width).coerceIn(0f, 1f) },
                    ) { change, _ ->
                        divider = (change.position.x / size.width).coerceIn(0f, 1f)
                    }
                },
        ) {
            AsyncImage(
                model = comparison.original,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
            AsyncImage(
                model = comparison.improved,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().drawWithContent {
                    clipRect(left = size.width * divider) { this@drawWithContent.drawContent() }
                },
            )
            Canvas(Modifier.fillMaxSize()) {
                val x = size.width * divider
                val lineTop = Offset(x, 0f)
                val lineBottom = Offset(x, size.height)
                drawLine(Color.Black.copy(alpha = 0.7f), lineTop, lineBottom, 4.dp.toPx())
                drawLine(Color.White, lineTop, lineBottom, 2.dp.toPx())
                val radius = minOf(20.dp.toPx(), size.width / 2f, size.height / 2f)
                val handle = Offset(x.coerceIn(radius, size.width - radius), size.height / 2f)
                drawCircle(Color.Black.copy(alpha = 0.65f), radius, handle)
                drawCircle(Color.White, radius - minOf(2.dp.toPx(), radius), handle)
                val arrow = radius / 5f
                for (direction in listOf(-1f, 1f)) {
                    val tip = handle + Offset(arrow * 2f * direction, 0f)
                    val upper = handle + Offset(arrow * direction, -arrow)
                    val lower = handle + Offset(arrow * direction, arrow)
                    drawLine(Color.Black, upper, tip, 2.dp.toPx(), StrokeCap.Round)
                    drawLine(Color.Black, tip, lower, 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}
