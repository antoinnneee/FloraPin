package com.florapin.app.capture

import android.hardware.camera2.CaptureRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

internal enum class ProParameter(val shortLabel: String) {
    ISO("ISO"),
    SHUTTER("S"),
    FOCUS("F"),
    WHITE_BALANCE("WB"),
    EXPOSURE("EV"),
    ZOOM("ZM"),
}

internal enum class WhiteBalance(
    val shortValue: String,
    val camera2Mode: Int,
) {
    AUTO("A", CaptureRequest.CONTROL_AWB_MODE_AUTO),
    TUNGSTEN("3200K", CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT),
    FLUORESCENT("4000K", CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT),
    DAYLIGHT("5200K", CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT),
    CLOUDY("6000K", CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT),
    SHADE("7000K", CaptureRequest.CONTROL_AWB_MODE_SHADE),
}

internal data class ProCapabilities(
    val manualSensor: Boolean = false,
    val isoRange: IntRange = 100..3200,
    val exposureTimeRangeNanos: LongRange = 125_000L..1_000_000_000L,
    val maxFocusDiopters: Float = 0f,
    val exposureCompensationRange: IntRange = 0..0,
    val exposureCompensationStep: Float = 0f,
)

internal data class ProSettings(
    val manualExposure: Boolean = false,
    val iso: Int = 100,
    val exposureTimeNanos: Long = 8_000_000L,
    val manualFocus: Boolean = false,
    val focusDiopters: Float = 0f,
    val whiteBalance: WhiteBalance = WhiteBalance.AUTO,
    val exposureCompensationIndex: Int = 0,
) {
    fun coercedTo(capabilities: ProCapabilities): ProSettings = copy(
        iso = iso.coerceIn(capabilities.isoRange),
        exposureTimeNanos = exposureTimeNanos.coerceIn(capabilities.exposureTimeRangeNanos),
        focusDiopters = focusDiopters.coerceIn(0f, capabilities.maxFocusDiopters),
        exposureCompensationIndex = exposureCompensationIndex.coerceIn(capabilities.exposureCompensationRange),
    )
}

@Composable
internal fun ProParameterStrip(
    selected: ProParameter,
    settings: ProSettings,
    capabilities: ProCapabilities,
    zoomRatio: Float,
    onSelect: (ProParameter) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CameraGlass)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ProParameter.entries.forEach { parameter ->
            val enabled = isProParameterEnabled(parameter, settings, capabilities)
            ParameterItem(
                parameter = parameter,
                value = proParameterValue(parameter, settings, capabilities, zoomRatio),
                selected = selected == parameter,
                enabled = enabled,
                onClick = { if (enabled) onSelect(parameter) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ParameterItem(
    parameter: ProParameter,
    value: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) CameraAmber.copy(alpha = 0.16f) else Color.Transparent)
            .then(
                if (selected) {
                    Modifier.border(1.dp, CameraAmber.copy(alpha = 0.48f), RoundedCornerShape(14.dp))
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = parameter.shortLabel,
            color = if (enabled) CameraMuted else CameraMuted.copy(alpha = 0.35f),
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp,
            maxLines = 1,
        )
        Text(
            text = value,
            color = when {
                !enabled -> CameraMuted.copy(alpha = 0.35f)
                selected -> CameraAmber
                else -> CameraWhite
            },
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
internal fun ProAdjustmentPanel(
    parameter: ProParameter,
    settings: ProSettings,
    capabilities: ProCapabilities,
    minZoom: Float,
    maxZoom: Float,
    zoomRatio: Float,
    linearZoom: Float,
    onSettingsChange: (ProSettings) -> Unit,
    onLinearZoom: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(CameraGlassLight)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        if (!isProParameterEnabled(parameter, settings, capabilities)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(48.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = parameter.shortLabel,
                    color = CameraAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(32.dp),
                )
                Text(
                    text = "Non pris en charge par ce capteur",
                    color = CameraMuted,
                    fontSize = 11.sp,
                )
            }
            return
        }

        when (parameter) {
            ProParameter.ISO -> SliderAdjustment(
                title = "Sensibilité",
                value = settings.iso.toString(),
                sliderValue = logarithmicPosition(
                    settings.iso.toDouble(),
                    capabilities.isoRange.first.toDouble(),
                    capabilities.isoRange.last.toDouble(),
                ),
                onSliderValue = { position ->
                    onSettingsChange(
                        settings.copy(
                            manualExposure = true,
                            iso = logarithmicValue(
                                position,
                                capabilities.isoRange.first.toDouble(),
                                capabilities.isoRange.last.toDouble(),
                            ).roundToInt(),
                        ),
                    )
                },
                resetLabel = "A",
                onReset = { onSettingsChange(settings.copy(manualExposure = false)) },
            )

            ProParameter.SHUTTER -> SliderAdjustment(
                title = "Temps de pose",
                value = formatExposure(settings.exposureTimeNanos),
                sliderValue = logarithmicPosition(
                    settings.exposureTimeNanos.toDouble(),
                    capabilities.exposureTimeRangeNanos.first.toDouble(),
                    capabilities.exposureTimeRangeNanos.last.toDouble(),
                ),
                onSliderValue = { position ->
                    onSettingsChange(
                        settings.copy(
                            manualExposure = true,
                            exposureTimeNanos = logarithmicValue(
                                position,
                                capabilities.exposureTimeRangeNanos.first.toDouble(),
                                capabilities.exposureTimeRangeNanos.last.toDouble(),
                            ).toLong(),
                        ),
                    )
                },
                resetLabel = "A",
                onReset = { onSettingsChange(settings.copy(manualExposure = false)) },
            )

            ProParameter.FOCUS -> SliderAdjustment(
                title = "Mise au point",
                value = if (settings.manualFocus) formatFocus(settings.focusDiopters) else "AF",
                sliderValue = if (capabilities.maxFocusDiopters > 0f) {
                    settings.focusDiopters / capabilities.maxFocusDiopters
                } else {
                    0f
                },
                onSliderValue = { position ->
                    onSettingsChange(
                        settings.copy(
                            manualFocus = true,
                            focusDiopters = position * capabilities.maxFocusDiopters,
                        ),
                    )
                },
                resetLabel = "AF",
                onReset = { onSettingsChange(settings.copy(manualFocus = false)) },
            )

            ProParameter.WHITE_BALANCE -> WhiteBalanceAdjustment(
                selected = settings.whiteBalance,
                onSelect = { onSettingsChange(settings.copy(whiteBalance = it)) },
            )

            ProParameter.EXPOSURE -> {
                val range = capabilities.exposureCompensationRange
                val position = if (range.first == range.last) {
                    0.5f
                } else {
                    (settings.exposureCompensationIndex - range.first).toFloat() /
                        (range.last - range.first).toFloat()
                }
                SliderAdjustment(
                    title = "Exposition",
                    value = formatEv(settings.exposureCompensationIndex, capabilities.exposureCompensationStep),
                    sliderValue = position,
                    onSliderValue = { sliderPosition ->
                        val index = (range.first + sliderPosition * (range.last - range.first)).roundToInt()
                        onSettingsChange(settings.copy(exposureCompensationIndex = index))
                    },
                    resetLabel = "0",
                    onReset = { onSettingsChange(settings.copy(exposureCompensationIndex = 0)) },
                )
            }

            ProParameter.ZOOM -> SliderAdjustment(
                title = "Zoom",
                value = formatZoom(zoomRatio),
                sliderValue = linearZoom,
                onSliderValue = { value -> onLinearZoom(snapLinearZoomToStops(value, minZoom, maxZoom)) },
                resetLabel = "1×",
                onReset = { onLinearZoom(linearZoomForRatio(1f, minZoom, maxZoom)) },
            )
        }
    }
}

@Composable
private fun SliderAdjustment(
    title: String,
    value: String,
    sliderValue: Float,
    onSliderValue: (Float) -> Unit,
    resetLabel: String,
    onReset: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.width(78.dp)) {
            Text(text = title, color = CameraMuted, fontSize = 9.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(text = value, color = CameraAmber, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Slider(
            value = sliderValue.coerceIn(0f, 1f),
            onValueChange = onSliderValue,
            colors = cameraSliderColors(CameraAmber),
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .border(1.dp, CameraAmber.copy(alpha = 0.55f), CircleShape)
                .clickable(onClick = onReset),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = resetLabel, color = CameraAmber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun WhiteBalanceAdjustment(
    selected: WhiteBalance,
    onSelect: (WhiteBalance) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "WB",
            color = CameraMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(24.dp),
        )
        WhiteBalance.entries.forEach { option ->
            Text(
                text = option.shortValue,
                color = if (selected == option) CameraInk else CameraMuted,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected == option) CameraAmber else CameraInk.copy(alpha = 0.35f))
                    .clickable { onSelect(option) }
                    .padding(vertical = 10.dp),
            )
        }
    }
}

internal fun proParameterValue(
    parameter: ProParameter,
    settings: ProSettings,
    capabilities: ProCapabilities,
    zoomRatio: Float,
): String = when (parameter) {
    ProParameter.ISO -> if (settings.manualExposure) settings.iso.toString() else "AUTO"
    ProParameter.SHUTTER -> if (settings.manualExposure) formatExposure(settings.exposureTimeNanos) else "AUTO"
    ProParameter.FOCUS -> if (settings.manualFocus) formatFocus(settings.focusDiopters) else "AF"
    ProParameter.WHITE_BALANCE -> settings.whiteBalance.shortValue
    ProParameter.EXPOSURE -> formatEv(settings.exposureCompensationIndex, capabilities.exposureCompensationStep)
    ProParameter.ZOOM -> formatZoom(zoomRatio)
}

internal fun isProParameterEnabled(
    parameter: ProParameter,
    settings: ProSettings,
    capabilities: ProCapabilities,
): Boolean = when (parameter) {
    ProParameter.ISO, ProParameter.SHUTTER -> capabilities.manualSensor
    ProParameter.FOCUS -> capabilities.maxFocusDiopters > 0f
    ProParameter.EXPOSURE -> !settings.manualExposure &&
        capabilities.exposureCompensationRange.first != capabilities.exposureCompensationRange.last
    ProParameter.WHITE_BALANCE, ProParameter.ZOOM -> true
}

internal fun formatZoom(value: Float): String =
    if (value >= 10f) "${value.roundToInt()}×" else String.format(Locale.ROOT, "%.1f×", value)

private fun formatExposure(nanos: Long): String {
    val seconds = nanos / 1_000_000_000.0
    return when {
        seconds >= 1.0 -> String.format(Locale.ROOT, "%.1fs", seconds).replace(".0s", "s")
        seconds <= 0.0 -> "—"
        else -> "1/${(1.0 / seconds).roundToInt()}"
    }
}

private fun formatFocus(diopters: Float): String {
    if (diopters <= 0.02f) return "∞"
    val centimeters = (100f / diopters).roundToInt()
    return if (centimeters >= 100) String.format(Locale.ROOT, "%.1fm", centimeters / 100f) else "${centimeters}cm"
}

private fun formatEv(index: Int, step: Float): String {
    val ev = index * step
    return when {
        step == 0f || index == 0 -> "0.0"
        ev > 0f -> String.format(Locale.ROOT, "+%.1f", ev)
        else -> String.format(Locale.ROOT, "%.1f", ev)
    }
}

private fun logarithmicPosition(value: Double, minimum: Double, maximum: Double): Float {
    if (minimum <= 0.0 || maximum <= minimum) return 0f
    return (ln(value.coerceIn(minimum, maximum) / minimum) / ln(maximum / minimum))
        .toFloat()
        .coerceIn(0f, 1f)
}

private fun logarithmicValue(position: Float, minimum: Double, maximum: Double): Double {
    if (minimum <= 0.0 || maximum <= minimum) return minimum
    return minimum * exp(ln(maximum / minimum) * position.coerceIn(0f, 1f))
}
