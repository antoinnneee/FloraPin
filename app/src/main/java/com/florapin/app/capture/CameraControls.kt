package com.florapin.app.capture

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.florapin.app.R
import com.florapin.app.location.GpsFixState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal val CameraInk = Color(0xFF0A0D0B)
internal val CameraGlass = Color(0xD9141916)
internal val CameraGlassLight = Color(0xE6252C27)
internal val CameraWhite = Color(0xFFF4F7F3)
internal val CameraMuted = Color(0xFFAEB8B0)
internal val CameraGreen = Color(0xFFB8E0C6)
internal val CameraAmber = Color(0xFFF6C453)
internal val CameraDanger = Color(0xFFFFA69B)

@Composable
internal fun CameraTopBar(
    gpsFix: GpsFixState,
    mode: CameraMode,
    flash: FlashSetting,
    torchEnabled: Boolean,
    gridEnabled: Boolean,
    macroEnabled: Boolean,
    onFlash: () -> Unit,
    onTorch: () -> Unit,
    onGrid: () -> Unit,
    onMacro: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        GpsFixIndicator(gpsFix)

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlashControlButton(
                flash = flash,
                proMode = mode == CameraMode.PRO,
                onClick = onFlash,
            )
            CameraIconButton(
                icon = R.drawable.ic_camera_torch,
                contentDescription = if (torchEnabled) "Éteindre la torche" else "Allumer la torche",
                active = torchEnabled,
                proMode = mode == CameraMode.PRO,
                onClick = onTorch,
            )
            CameraIconButton(
                icon = R.drawable.ic_camera_grid,
                contentDescription = if (gridEnabled) "Masquer la grille" else "Afficher la grille",
                active = gridEnabled,
                proMode = mode == CameraMode.PRO,
                onClick = onGrid,
            )
            if (mode == CameraMode.CLASSIC) {
                CameraIconButton(
                    icon = R.drawable.ic_camera_macro,
                    contentDescription = if (macroEnabled) "Désactiver le mode macro" else "Activer le mode macro",
                    active = macroEnabled,
                    proMode = false,
                    onClick = onMacro,
                )
            }
        }
    }
}

private fun Modifier.cameraRoundButton(active: Boolean, accent: Color): Modifier = this
    .size(42.dp)
    .clip(CircleShape)
    .background(if (active) accent.copy(alpha = 0.22f) else CameraGlass)
    .then(if (active) Modifier.border(1.dp, accent.copy(alpha = 0.62f), CircleShape) else Modifier)

@Composable
private fun FlashControlButton(
    flash: FlashSetting,
    proMode: Boolean,
    onClick: () -> Unit,
) {
    val accent = if (proMode) CameraAmber else CameraGreen
    val active = flash != FlashSetting.OFF
    Box {
        IconButton(onClick = onClick, modifier = Modifier.cameraRoundButton(active, accent)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_camera_flash),
                    contentDescription = "Flash ${flash.accessibilityLabel}",
                    tint = if (active) accent else CameraWhite,
                    modifier = Modifier.size(23.dp),
                )
                if (flash == FlashSetting.OFF) {
                    Canvas(modifier = Modifier.size(25.dp)) {
                        drawLine(
                            color = CameraWhite,
                            start = Offset(size.width * 0.18f, size.height * 0.18f),
                            end = Offset(size.width * 0.82f, size.height * 0.82f),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
        }
        if (flash == FlashSetting.AUTO) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .border(1.5.dp, CameraInk, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "A",
                    color = CameraInk,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun CameraIconButton(
    icon: Int,
    contentDescription: String,
    active: Boolean,
    proMode: Boolean,
    onClick: () -> Unit,
) {
    val accent = if (proMode) CameraAmber else CameraGreen
    IconButton(onClick = onClick, modifier = Modifier.cameraRoundButton(active, accent)) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            tint = if (active) accent else CameraWhite,
            modifier = Modifier.size(21.dp),
        )
    }
}

@Composable
private fun GpsFixIndicator(state: GpsFixState, modifier: Modifier = Modifier) {
    val (label, color) = when (state) {
        GpsFixState.Searching -> "…" to CameraMuted
        is GpsFixState.Fixed -> "±${state.point.accuracyMeters.toInt()} m" to CameraGreen
        GpsFixState.Unavailable -> "—" to CameraDanger
    }
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(21.dp))
            .background(CameraGlass)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_camera_location),
            contentDescription = "État de la localisation",
            tint = color,
            modifier = Modifier.size(17.dp),
        )
        Text(text = label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun MissingLocationNotice(modifier: Modifier = Modifier) {
    Text(
        text = "GPS indisponible · photo non localisée",
        color = CameraWhite,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(CameraGlass)
            .padding(horizontal = 13.dp, vertical = 7.dp),
    )
}

@Composable
internal fun CameraBottomControls(
    mode: CameraMode,
    selectedProParameter: ProParameter,
    settings: ProSettings,
    capabilities: ProCapabilities,
    minZoom: Float,
    maxZoom: Float,
    zoomRatio: Float,
    linearZoom: Float,
    isCapturing: Boolean,
    onModeChange: (CameraMode) -> Unit,
    onSelectProParameter: (ProParameter) -> Unit,
    onSettingsChange: (ProSettings) -> Unit,
    onLinearZoom: (Float) -> Unit,
    onShutter: () -> Unit,
    onNativeCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = if (mode == CameraMode.PRO) CameraAmber else CameraGreen
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (mode == CameraMode.PRO) {
            ProAdjustmentPanel(
                parameter = selectedProParameter,
                settings = settings,
                capabilities = capabilities,
                minZoom = minZoom,
                maxZoom = maxZoom,
                zoomRatio = zoomRatio,
                linearZoom = linearZoom,
                onSettingsChange = onSettingsChange,
                onLinearZoom = onLinearZoom,
            )
            Spacer(Modifier.height(6.dp))
            ProParameterStrip(
                selected = selectedProParameter,
                settings = settings,
                capabilities = capabilities,
                zoomRatio = zoomRatio,
                onSelect = onSelectProParameter,
            )
        } else if (maxZoom > minZoom) {
            ClassicZoomControl(
                minZoom = minZoom,
                maxZoom = maxZoom,
                zoomRatio = zoomRatio,
                linearZoom = linearZoom,
                onLinearZoom = onLinearZoom,
            )
        }

        Spacer(Modifier.height(if (mode == CameraMode.PRO) 8.dp else 12.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            ShutterButton(isCapturing = isCapturing, accent = accent, onClick = onShutter)
            Box(Modifier.weight(1f).padding(start = 4.dp), contentAlignment = Alignment.Center) {
                TextButton(
                    enabled = !isCapturing,
                    onClick = onNativeCamera,
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = CameraGlass,
                        contentColor = CameraWhite,
                    ),
                ) {
                    Text(
                        stringResource(R.string.camera_native),
                        textAlign = TextAlign.Center,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        CameraModeSelector(selected = mode, onSelect = onModeChange)
    }
}

@Composable
internal fun ClassicZoomControl(
    minZoom: Float,
    maxZoom: Float,
    zoomRatio: Float,
    linearZoom: Float,
    onLinearZoom: (Float) -> Unit,
) {
    val quickZoomRatio = 10f.coerceIn(minZoom, maxZoom)
    val quickZoomLinear = linearZoomForRatio(quickZoomRatio, minZoom, maxZoom)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(CameraGlass)
            .padding(horizontal = 14.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatZoom(minZoom),
            color = CameraMuted,
            fontSize = 10.sp,
            modifier = Modifier.width(32.dp),
        )
        Slider(
            value = linearZoom.coerceIn(0f, 1f),
            onValueChange = { value ->
                onLinearZoom(snapLinearZoomToStops(value, minZoom, maxZoom))
            },
            colors = cameraSliderColors(CameraGreen),
            modifier = Modifier.weight(1f),
        )
        Text(
            text = formatZoom(zoomRatio),
            color = CameraGreen,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            modifier = Modifier.width(42.dp),
        )
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (abs(linearZoom - quickZoomLinear) < 0.01f) {
                        CameraGreen.copy(alpha = 0.24f)
                    } else {
                        CameraInk.copy(alpha = 0.38f)
                    },
                )
                .border(1.dp, CameraGreen.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .semantics {
                    contentDescription = "Régler le zoom sur ${formatZoom(quickZoomRatio)}"
                    role = Role.Button
                }
                .clickable { onLinearZoom(quickZoomLinear) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formatZoom(quickZoomRatio),
                color = CameraGreen,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun CameraModeSelector(
    selected: CameraMode,
    onSelect: (CameraMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(CameraGlass)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ModeItem("CLASSIQUE", selected == CameraMode.CLASSIC, CameraGreen) {
            onSelect(CameraMode.CLASSIC)
        }
        ModeItem("PRO", selected == CameraMode.PRO, CameraAmber) {
            onSelect(CameraMode.PRO)
        }
    }
}

@Composable
private fun ModeItem(text: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Text(
        text = text,
        color = if (selected) CameraInk else CameraMuted,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 7.dp),
    )
}

@Composable
internal fun ShutterButton(
    isCapturing: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val currentOnClick by rememberUpdatedState(onClick)
    Box(
        modifier = Modifier
            .size(78.dp)
            .clip(CircleShape)
            .border(2.dp, CameraWhite, CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .background(if (isCapturing) CameraMuted else CameraWhite)
            .semantics {
                contentDescription = if (isCapturing) "Photo en cours" else "Prendre la photo"
                role = Role.Button
                if (!isCapturing) {
                    onClick {
                        currentOnClick()
                        true
                    }
                }
            }
            .pointerInput(isCapturing) {
                if (!isCapturing) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        currentOnClick()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(58.dp)) {
            drawCircle(
                color = accent.copy(alpha = if (isCapturing) 0.35f else 0.95f),
                radius = size.minDimension * 0.11f,
            )
            val tickWidth = 2.dp.toPx()
            val inner = size.minDimension * 0.31f
            val outer = size.minDimension * 0.42f
            listOf(0f, 90f, 180f, 270f).forEach { degrees ->
                val radians = Math.toRadians(degrees.toDouble())
                val cosine = cos(radians).toFloat()
                val sine = sin(radians).toFloat()
                drawLine(
                    color = accent,
                    start = center + Offset(cosine * inner, sine * inner),
                    end = center + Offset(cosine * outer, sine * outer),
                    strokeWidth = tickWidth,
                )
            }
        }
    }
}

@Composable
internal fun cameraSliderColors(accent: Color) = SliderDefaults.colors(
    thumbColor = accent,
    activeTrackColor = accent,
    inactiveTrackColor = CameraMuted.copy(alpha = 0.28f),
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent,
)
