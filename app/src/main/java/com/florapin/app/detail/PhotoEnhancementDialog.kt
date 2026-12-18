package com.florapin.app.detail

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.material3.Slider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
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
import com.florapin.app.capture.FENetModel
import com.florapin.app.capture.FENetPreview
import com.florapin.app.capture.PhotoStyle
import kotlin.math.roundToInt

private enum class Mode(val label: Int, val description: Int, val model: FENetModel) {
    NANO(R.string.photo_nano, R.string.photo_nano_info, FENetModel.NANO),
    LARGE(R.string.photo_large, R.string.photo_large_info, FENetModel.LARGE),
}

@Composable
private fun ModePicker(modifier: Modifier, choose: (Mode) -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.photo_mode_info))
        Mode.entries.forEach { mode ->
            OutlinedButton(onClick = { choose(mode) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(mode.label), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(mode.description),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Text(stringResource(R.string.photo_mode_warning), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PhotoEnhancementDialog(editor: PhotoEditorViewModel) {
    val session = editor.session
    val saving = session?.saving == true
    val mode = Mode.entries.find { it.model == session?.model }
    Dialog(
        onDismissRequest = editor::dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                .windowInsetsPadding(WindowInsets.systemBars).padding(12.dp),
        ) {
            val landscape = maxWidth > maxHeight && maxWidth >= 500.dp
            val panelWidth = minOf(316.dp, maxWidth * .42f)
            val panelHeight = maxHeight * .35f
            val header: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(mode?.label ?: R.string.photo_enhance),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (mode != null) {
                        TextButton(onClick = editor::reset, enabled = !saving) {
                            Text(stringResource(R.string.photo_change_mode))
                        }
                    }
                }
            }
            val actions: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = editor::dismiss, enabled = !saving, modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.photo_enhance_discard), textAlign = TextAlign.Center)
                    }
                    if (session?.comparison != null && !session.failed) {
                        val settings by session.settings.collectAsState()
                        Button(
                            onClick = session::apply,
                            enabled = !saving && settings.intensity > 0 && session.confirmation != null &&
                                session.comparison?.settings == settings,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(if (saving) R.string.photo_enhance_saving else R.string.photo_enhance_apply))
                        }
                    }
                }
            }
            if (session != null && landscape) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    EditorPreview(session, Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(panelWidth).verticalScroll(rememberScrollState())) {
                        header()
                        RenderControls(session)
                        actions()
                    }
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    header()
                    val area = Modifier.weight(1f).fillMaxWidth()
                    if (session == null) {
                        ModePicker(area) { editor.select(it.model) }
                    } else {
                        EditorPreview(session, area)
                        Column(Modifier.heightIn(max = panelHeight).verticalScroll(rememberScrollState())) {
                            RenderControls(session)
                        }
                    }
                    actions()
                }
            }
        }
    }
}

@Composable
private fun RenderControls(session: PhotoEditorViewModel.Session) {
    val comparison = session.comparison ?: return
    val settings by session.settings.collectAsState()
    val intensity = stringResource(R.string.photo_intensity)
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        for (style in PhotoStyle.entries) {
            val label = when (style) {
                PhotoStyle.RESTORE -> R.string.photo_style_restore
                PhotoStyle.NATURAL -> R.string.photo_style_natural
                PhotoStyle.VIVID -> R.string.photo_style_vivid
            }
            val selected = settings.style == style
            val colors = MaterialTheme.colorScheme
            Box(
                Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                    .background(if (selected) colors.primaryContainer else colors.surface)
                    .selectable(
                        selected = selected, enabled = !session.saving, role = Role.RadioButton,
                        onClick = { session.settings.value = settings.copy(style = style) },
                    )
                    .heightIn(min = 48.dp).padding(horizontal = 2.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(label), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(intensity, style = MaterialTheme.typography.labelLarge)
        Slider(
            value = settings.intensity.toFloat(),
            valueRange = 0f..100f,
            enabled = !session.saving,
            onValueChange = { session.settings.value = settings.copy(intensity = it.roundToInt()) },
            modifier = Modifier.weight(1f).semantics { contentDescription = intensity },
        )
        Text(stringResource(R.string.photo_intensity_value, settings.intensity))
    }
    Text(
        stringResource(
            if (!session.saving && (settings != comparison.settings || session.confirmation == null))
                R.string.photo_style_updating else R.string.photo_zoom_hint,
        ),
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun EditorPreview(session: PhotoEditorViewModel.Session, modifier: Modifier) {
    val current = session.comparison
    val center = session.preview
    val percent = session.rendering
    when {
        session.failed -> Box(modifier, contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.photo_enhance_failed), textAlign = TextAlign.Center)
        }
        current != null -> Column(modifier) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.photo_enhance_original))
                Text(stringResource(R.string.photo_enhance_improved))
            }
            PhotoComparisonView(current, Modifier.weight(1f).fillMaxWidth(), session.position)
        }
        center != null -> CenterComparison(center, percent ?: 0, modifier, session.previewPosition)
        else -> Box(modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (percent == null || percent == 100) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.photo_enhance_processing))
                } else {
                    CircularProgressIndicator(progress = { percent / 100f })
                    Text(stringResource(R.string.photo_rendering, percent))
                }
            }
        }
    }
}

@Composable
internal fun PhotoComparisonView(
    comparison: PhotoComparison, modifier: Modifier = Modifier,
    position: ComparisonPosition = remember(comparison.original) { ComparisonPosition() },
) {
    ComparisonSlider(
        comparison.original, comparison.improved,
        comparison.dimensions.width.toFloat() / comparison.dimensions.height, modifier, position,
    )
}

@Composable
internal fun CenterComparison(
    center: FENetPreview, percent: Int, modifier: Modifier = Modifier,
    position: ComparisonPosition = remember(center) { ComparisonPosition() },
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.photo_enhance_original))
            Text(stringResource(R.string.photo_enhance_improved))
        }
        ComparisonSlider(
            center.original, center.improved, center.original.width.toFloat() / center.original.height,
            Modifier.weight(1f).fillMaxWidth(), position,
        )
        Text(stringResource(R.string.photo_center_preview), style = MaterialTheme.typography.bodySmall)
        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
        Text(
            if (percent == 100) stringResource(R.string.photo_enhance_processing)
            else stringResource(R.string.photo_rendering, percent),
        )
    }
}

@Composable
private fun ComparisonSlider(
    original: Any, improved: Any, aspect: Float, modifier: Modifier, position: ComparisonPosition,
) {
    val label = stringResource(R.string.photo_enhance_divider)
    BoxWithConstraints(
        modifier = modifier.background(Color.Black).clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        if (width <= 0f || height <= 0f) return@BoxWithConstraints
        val fit = Offset(minOf(width, height * aspect), minOf(height, width / aspect))
        fun limit(zoom: Float) = Offset(
            ((fit.x * zoom - width) / 2f).coerceAtLeast(0f),
            ((fit.y * zoom - height) / 2f).coerceAtLeast(0f),
        )
        fun shift(): Offset {
            val bound = limit(position.scale)
            return Offset(bound.x * position.pan.x, bound.y * position.pan.y)
        }
        fun imageSpan() = minOf(width, fit.x * position.scale)
        fun boundary() = width / 2f + (position.divider - .5f) * imageSpan()
        val zoom = Modifier.graphicsLayer {
            scaleX = position.scale
            scaleY = position.scale
            translationX = shift().x
            translationY = shift().y
        }
        Box(
            Modifier.fillMaxSize()
                .semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(1f - position.divider, 0f..1f)
                    setProgress { value ->
                        position.divider = (1f - value).coerceIn(0f, 1f)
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
                    position.divider = (position.divider + delta).coerceIn(0f, 1f)
                    true
                }
                .focusable()
                .pointerInput(position, width, height, aspect) {
                    awaitEachGesture {
                        val start = awaitFirstDown()
                        val handle = kotlin.math.abs(start.position.x - boundary()) <= 28.dp.toPx()
                        var pinch = false
                        do {
                            val event = awaitPointerEvent()
                            val fingers = event.changes.count { it.pressed }
                            if (fingers >= 2 || (position.scale > 1f && !handle && !pinch && fingers == 1)) {
                                if (fingers >= 2) pinch = true
                                val next = (position.scale * event.calculateZoom()).coerceIn(1f, 8f)
                                val center = Offset(width / 2f, height / 2f)
                                val pivot = event.calculateCentroid(useCurrent = false) - center
                                if (pivot.x.isFinite() && pivot.y.isFinite()) {
                                    val moved = pivot + (shift() - pivot) * (next / position.scale) + event.calculatePan()
                                    val bound = limit(next)
                                    position.scale = next
                                    position.pan = Offset(
                                        if (bound.x > 0) (moved.x / bound.x).coerceIn(-1f, 1f) else 0f,
                                        if (bound.y > 0) (moved.y / bound.y).coerceIn(-1f, 1f) else 0f,
                                    )
                                }
                            } else if (!pinch && (position.scale == 1f || handle)) {
                                val x = event.changes.first().position.x
                                position.divider = (.5f + (x - width / 2f) / imageSpan()).coerceIn(0f, 1f)
                            }
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                },
        ) {
            AsyncImage(
                model = original, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().then(zoom),
            )
            AsyncImage(
                model = improved, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().drawWithContent {
                    clipRect(left = boundary()) { this@drawWithContent.drawContent() }
                }.then(zoom),
            )
            Canvas(Modifier.fillMaxSize()) {
                val x = boundary()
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
