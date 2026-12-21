package com.florapin.app.capture

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.ExperimentalZeroShutterLag
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import kotlin.math.abs

private const val HARDWARE_TAG = "CameraScreen"
internal const val CAPTURE_TIMING_TAG = "CaptureTiming"
internal val MAX_CAPTURE_EDGE = ImageQualityPolicy.premium.maxEdge
internal val MAX_CAPTURE_PIXELS = MAX_CAPTURE_EDGE.toLong() * (MAX_CAPTURE_EDGE * 3L / 4L)

internal enum class CameraMode {
    CLASSIC,
    PRO,
}

internal enum class FlashSetting(val captureMode: Int, val accessibilityLabel: String) {
    OFF(ImageCapture.FLASH_MODE_OFF, "désactivé"),
    AUTO(ImageCapture.FLASH_MODE_AUTO, "automatique"),
    ON(ImageCapture.FLASH_MODE_ON, "forcé"),
    ;

    fun next(): FlashSetting = entries[(ordinal + 1) % entries.size]
}

/**
 * Convertit un ratio optique vers la position linéaire CameraX. CameraX rend
 * linéaire le champ de vision (1 / ratio), pas directement le ratio de zoom.
 */
internal fun linearZoomForRatio(ratio: Float, minZoom: Float, maxZoom: Float): Float {
    if (minZoom <= 0f || maxZoom <= minZoom) return 0f
    val safeRatio = ratio.coerceIn(minZoom, maxZoom)
    val inverseMin = 1f / minZoom
    val inverseMax = 1f / maxZoom
    return ((inverseMin - 1f / safeRatio) / (inverseMin - inverseMax)).coerceIn(0f, 1f)
}

/**
 * Ajoute des crans magnétiques sans discrétiser le reste du curseur. ×1 garde
 * une zone d'attraction légèrement plus large ; ×2, ×3 et ×5 restent subtils.
 */
internal fun snapLinearZoomToStops(
    value: Float,
    minZoom: Float,
    maxZoom: Float,
    oneXThreshold: Float = 0.025f,
    secondaryThreshold: Float = 0.012f,
): Float {
    val safeValue = value.coerceIn(0f, 1f)
    if (maxZoom <= minZoom) return safeValue
    val nearestStop = listOf(
        1f to oneXThreshold,
        2f to secondaryThreshold,
        3f to secondaryThreshold,
        5f to secondaryThreshold,
    )
        .filter { (ratio, _) -> ratio in minZoom..maxZoom }
        .map { (ratio, threshold) ->
            val position = linearZoomForRatio(ratio, minZoom, maxZoom)
            Triple(position, threshold, abs(safeValue - position))
        }
        .filter { (_, threshold, distance) -> distance <= threshold }
        .minByOrNull { (_, _, distance) -> distance }

    return nearestStop?.first ?: safeValue
}

@OptIn(markerClass = [ExperimentalZeroShutterLag::class])
internal fun resolveCaptureMode(mode: CameraMode, zslSupported: Boolean): Int = when {
    mode == CameraMode.PRO -> ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
    zslSupported -> ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG
    else -> ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
}

/**
 * Filtre les résolutions CameraX pour plafonner la capture à 4 096 px de côté
 * et 12,6 Mpx (4 096 × 3 072), tout en privilégiant la plus grande taille dans
 * la limite. Si aucune taille n'entre dans le plafond, conserve la plus petite
 * taille supportée afin de ne jamais bloquer le bind caméra.
 */
internal fun filterCaptureSizes(
    supportedSizes: List<ImageDimensions>,
    maxEdge: Int = MAX_CAPTURE_EDGE,
    maxPixels: Long = MAX_CAPTURE_PIXELS,
): List<ImageDimensions> {
    if (supportedSizes.isEmpty()) return supportedSizes
    val withinLimit = supportedSizes.filter { size ->
        size.edge <= maxEdge && size.pixels <= maxPixels
    }
    val candidates = withinLimit.ifEmpty {
        listOf(supportedSizes.minBy { it.pixels })
    }
    return candidates.sortedByDescending { it.pixels }
}

internal fun buildPreviewResolutionSelector(): ResolutionSelector =
    ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .build()

internal fun buildCaptureResolutionSelector(): ResolutionSelector =
    ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .setResolutionFilter { supportedSizes, _ ->
            filterCaptureSizes(supportedSizes.map { ImageDimensions(it.width, it.height) })
                .map { Size(it.width, it.height) }
        }
        .build()

@OptIn(markerClass = [ExperimentalCamera2Interop::class])
internal fun readProCapabilities(camera: Camera): ProCapabilities {
    val cameraInfo = camera.cameraInfo
    return runCatching {
        val camera2Info = Camera2CameraInfo.from(cameraInfo)
        val availableCapabilities = camera2Info.getCameraCharacteristic(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES,
        ) ?: intArrayOf()
        val manualSensor = availableCapabilities.contains(
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
        )
        val sensorIsoRange = camera2Info.getCameraCharacteristic(
            CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE,
        )
        val sensorExposureRange = camera2Info.getCameraCharacteristic(
            CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE,
        )
        val maxFocus = camera2Info.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE,
        ) ?: 0f
        val exposureState = cameraInfo.exposureState
        val exposureRange = exposureState.exposureCompensationRange

        ProCapabilities(
            manualSensor = manualSensor && sensorIsoRange != null && sensorExposureRange != null,
            isoRange = if (sensorIsoRange != null) sensorIsoRange.lower..sensorIsoRange.upper else 100..3200,
            exposureTimeRangeNanos = if (sensorExposureRange != null) {
                sensorExposureRange.lower..sensorExposureRange.upper
            } else {
                125_000L..1_000_000_000L
            },
            maxFocusDiopters = maxFocus.coerceAtLeast(0f),
            exposureCompensationRange = exposureRange.lower..exposureRange.upper,
            exposureCompensationStep = exposureState.exposureCompensationStep.toFloat(),
        )
    }.getOrElse {
        Log.w(HARDWARE_TAG, "Capacités Pro indisponibles", it)
        ProCapabilities()
    }
}

@OptIn(markerClass = [ExperimentalCamera2Interop::class])
internal fun applyCameraSettings(
    camera: Camera,
    mode: CameraMode,
    macroEnabled: Boolean,
    settings: ProSettings,
    capabilities: ProCapabilities,
) {
    val cameraControl = camera.cameraControl
    val options = CaptureRequestOptions.Builder()

    if (mode == CameraMode.CLASSIC) {
        options
            .setCaptureRequestOption(
                CaptureRequest.CONTROL_AF_MODE,
                if (macroEnabled) CaptureRequest.CONTROL_AF_MODE_MACRO
                else CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
            )
            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
    } else {
        if (settings.manualFocus && capabilities.maxFocusDiopters > 0f) {
            options
                .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                .setCaptureRequestOption(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    settings.focusDiopters.coerceIn(0f, capabilities.maxFocusDiopters),
                )
        } else {
            options.setCaptureRequestOption(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
            )
        }
        options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, settings.whiteBalance.camera2Mode)
        if (settings.manualExposure && capabilities.manualSensor) {
            options
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, settings.iso.coerceIn(capabilities.isoRange))
                .setCaptureRequestOption(
                    CaptureRequest.SENSOR_EXPOSURE_TIME,
                    settings.exposureTimeNanos.coerceIn(capabilities.exposureTimeRangeNanos),
                )
        } else {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        }
    }

    runCatching {
        Camera2CameraControl.from(cameraControl).setCaptureRequestOptions(options.build())
    }.onFailure { Log.w(HARDWARE_TAG, "Réglages caméra non appliqués", it) }

    val exposureIndex = if (mode == CameraMode.PRO && !settings.manualExposure) {
        settings.exposureCompensationIndex.coerceIn(capabilities.exposureCompensationRange)
    } else {
        0
    }
    runCatching {
        cameraControl.setExposureCompensationIndex(exposureIndex)
    }.onFailure { Log.w(HARDWARE_TAG, "Compensation d'exposition non appliquée", it) }
}

@OptIn(markerClass = [ExperimentalCamera2Interop::class])
private fun restoreFocusModeAfterTap(camera: Camera, macroEnabled: Boolean) {
    if (!macroEnabled) return
    val cameraControl = camera.cameraControl
    runCatching {
        Camera2CameraControl.from(cameraControl).setCaptureRequestOptions(
            CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_MACRO)
                .build(),
        )
    }.onFailure { Log.w(HARDWARE_TAG, "Mode macro non restauré", it) }
}

internal fun tapToFocus(
    camera: Camera,
    previewView: PreviewView,
    x: Float,
    y: Float,
    macroEnabled: Boolean,
) {
    val cameraControl = camera.cameraControl
    val point = previewView.meteringPointFactory.createPoint(x, y)
    val action = FocusMeteringAction.Builder(point).build()
    runCatching {
        val future = cameraControl.startFocusAndMetering(action)
        future.addListener(
            { restoreFocusModeAfterTap(camera, macroEnabled) },
            ContextCompat.getMainExecutor(previewView.context),
        )
    }.onFailure { Log.w(HARDWARE_TAG, "Tap-to-focus non appliqué", it) }
}

internal fun takePhoto(
    imageCapture: ImageCapture,
    context: Context,
    shutterElapsedMs: Long,
    mode: CameraMode,
    flash: FlashSetting,
    macroEnabled: Boolean,
    onSaved: (File) -> Unit,
    onError: (Exception) -> Unit,
) {
    val photoFile = PhotoStorage.newPhotoFile(context)
    val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()
    Log.d(
        CAPTURE_TIMING_TAG,
        "shutter_triggered mode=$mode flash=$flash macro=$macroEnabled " +
            "captureMode=${imageCapture.captureMode} prepMs=${SystemClock.elapsedRealtime() - shutterElapsedMs}",
    )
    try {
        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onCaptureStarted() {
                    Log.d(
                        CAPTURE_TIMING_TAG,
                        "capture_started elapsedMs=${SystemClock.elapsedRealtime() - shutterElapsedMs}",
                    )
                }

                override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                    Log.d(
                        CAPTURE_TIMING_TAG,
                        "image_saved elapsedMs=${SystemClock.elapsedRealtime() - shutterElapsedMs} " +
                            "bytes=${photoFile.length()}",
                    )
                    onSaved(photoFile)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.w(
                        CAPTURE_TIMING_TAG,
                        "capture_error elapsedMs=${SystemClock.elapsedRealtime() - shutterElapsedMs}",
                        exception,
                    )
                    photoFile.delete()
                    onError(exception)
                }
            },
        )
    } catch (error: RuntimeException) {
        photoFile.delete()
        onError(error)
    }
}
