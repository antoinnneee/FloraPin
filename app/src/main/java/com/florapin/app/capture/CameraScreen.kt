package com.florapin.app.capture

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ZoomState
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.florapin.app.MainActivity
import com.florapin.app.R
import com.florapin.app.location.GpsFixState
import com.florapin.app.permission.findActivity
import com.florapin.app.util.Haptics
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val TAG = "CameraScreen"
private const val CAMERA_URI_FLAGS =
    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

private val NativeTakePicture = object : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent =
        super.createIntent(context, input).apply {
            addFlags(CAMERA_URI_FLAGS)
            clipData = ClipData.newRawUri("Photo", input)
        }
}

/**
 * Viseur FloraPin.
 *
 * Le mode Classique garde uniquement les aides immédiates. Le mode Pro expose
 * les réglages réellement applicables par le capteur : ISO, temps de pose,
 * focus manuel, balance des blancs, compensation d'exposition et zoom.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun CameraScreen(
    onPhotoSaved: (Uri) -> Unit,
    gpsFix: GpsFixState = GpsFixState.Searching,
    modifier: Modifier = Modifier,
    isSavingPhoto: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val deliverPhoto by rememberUpdatedState(onPhotoSaved)

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(LifecycleCameraController.IMAGE_CAPTURE)
            isTapToFocusEnabled = false
        }
    }

    var mode by remember { mutableStateOf(CameraMode.CLASSIC) }
    var flash by remember { mutableStateOf(FlashSetting.OFF) }
    var torchEnabled by remember { mutableStateOf(false) }
    var gridEnabled by remember { mutableStateOf(false) }
    var macroEnabled by remember { mutableStateOf(false) }
    var selectedProParameter by remember { mutableStateOf(ProParameter.ISO) }
    var proSettings by remember { mutableStateOf(ProSettings()) }
    var capabilities by remember { mutableStateOf(ProCapabilities()) }

    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var linearZoom by remember { mutableFloatStateOf(0f) }
    var cameraReady by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var nativePhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
    var savingCameraPhoto by remember { mutableStateOf(false) }
    val nativeCameraOpen = nativePhotoPath != null
    val isCapturing = savingCameraPhoto || nativeCameraOpen || pendingPhotoPath != null || isSavingPhoto

    DisposableEffect(lifecycleOwner, nativeCameraOpen) {
        val zoomObserver = Observer<ZoomState?> { state ->
            if (state != null) {
                cameraReady = true
                minZoom = state.minZoomRatio
                maxZoom = state.maxZoomRatio
                zoomRatio = state.zoomRatio
                linearZoom = state.linearZoom
            }
        }
        if (!nativeCameraOpen) {
            controller.bindToLifecycle(lifecycleOwner)
            controller.zoomState.observe(lifecycleOwner, zoomObserver)
        } else {
            cameraReady = false
        }
        onDispose {
            controller.zoomState.removeObserver(zoomObserver)
            controller.unbind()
        }
    }

    LaunchedEffect(cameraReady) {
        if (!cameraReady) return@LaunchedEffect
        capabilities = readProCapabilities(controller)
        proSettings = proSettings.coercedTo(capabilities)
    }

    LaunchedEffect(mode, macroEnabled, proSettings, capabilities, cameraReady) {
        if (!cameraReady) return@LaunchedEffect
        applyCameraSettings(controller, mode, macroEnabled, proSettings, capabilities)
    }

    LaunchedEffect(mode) {
        controller.imageCaptureMode = if (mode == CameraMode.PRO) {
            ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
        } else {
            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        }
    }

    LaunchedEffect(flash) {
        controller.imageCaptureFlashMode = flash.captureMode
    }

    LaunchedEffect(torchEnabled, cameraReady) {
        if (cameraReady) {
            runCatching { controller.enableTorch(torchEnabled) }
                .onFailure { Log.w(TAG, "Torche non appliquée", it) }
        }
    }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(900)
            focusPoint = null
        }
    }

    val nativeLauncher = rememberLauncherForActivityResult(NativeTakePicture) { saved ->
        val photo = nativePhotoPath?.let(::File) ?: return@rememberLauncherForActivityResult
        context.revokeUriPermission(nativePhotoUri(context, photo), CAMERA_URI_FLAGS)
        nativePhotoPath = null
        if (saved) pendingPhotoPath = photo.absolutePath else photo.delete()
    }

    LaunchedEffect(pendingPhotoPath) {
        val photo = pendingPhotoPath?.let(::File) ?: return@LaunchedEffect
        val validPhoto = withContext(Dispatchers.IO) {
            val bounds = readBounds(photo)
            photo.parentFile == PhotoStorage.photosDir(context) &&
                bounds.outWidth > 0 && bounds.outHeight > 0
        }
        if (!validPhoto) {
            photo.delete()
            pendingPhotoPath = null
            Toast.makeText(context, R.string.camera_capture_failed, Toast.LENGTH_SHORT).show()
            return@LaunchedEffect
        }
        deliverPhoto(Uri.fromFile(photo))
        pendingPhotoPath = null
    }

    val onShutter = {
        if (cameraReady && !isCapturing) {
            savingCameraPhoto = true
            Haptics.tap(haptic)
            takePhoto(
                controller = controller,
                context = context,
                onSaved = { photo ->
                    pendingPhotoPath = photo.absolutePath
                    savingCameraPhoto = false
                },
                onError = { exc ->
                    savingCameraPhoto = false
                    Log.e(TAG, "Échec de la capture", exc)
                    Toast.makeText(context, R.string.camera_capture_failed, Toast.LENGTH_SHORT).show()
                },
            )
        }
    }

    val onNativeCamera = {
        if (!isCapturing) {
            val photo = PhotoStorage.newPhotoFile(context)
            try {
                nativePhotoPath = photo.absolutePath
                nativeLauncher.launch(nativePhotoUri(context, photo))
            } catch (_: ActivityNotFoundException) {
                nativePhotoPath = null
                photo.delete()
                Toast.makeText(context, R.string.camera_native_unavailable, Toast.LENGTH_SHORT).show()
            } catch (error: Exception) {
                nativePhotoPath = null
                photo.delete()
                Log.w(TAG, "Ouverture de l’appareil photo du téléphone impossible", error)
                Toast.makeText(context, R.string.camera_capture_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val currentShutter = rememberUpdatedState(onShutter)
    val activity = context.findActivity() as? MainActivity
    DisposableEffect(activity) {
        activity?.setVolumeCaptureHandler { currentShutter.value() }
        onDispose { activity?.setVolumeCaptureHandler(null) }
    }

    val currentMode = rememberUpdatedState(mode)
    val currentMacro = rememberUpdatedState(macroEnabled)
    val currentManualFocus = rememberUpdatedState(proSettings.manualFocus)
    val previewView = remember {
        PreviewView(context).apply {
            this.controller = controller
            val tapDetector = GestureDetector(
                context,
                object : GestureDetector.SimpleOnGestureListener() {
                    override fun onSingleTapUp(event: MotionEvent): Boolean {
                        if (currentMode.value == CameraMode.CLASSIC || !currentManualFocus.value) {
                            tapToFocus(
                                controller = controller,
                                previewView = this@apply,
                                x = event.x,
                                y = event.y,
                                macroEnabled = currentMode.value == CameraMode.CLASSIC && currentMacro.value,
                            )
                            focusPoint = Offset(event.x, event.y)
                        }
                        return false
                    }
                },
            )
            setOnTouchListener { _, event ->
                tapDetector.onTouchEvent(event)
                false
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CameraInk)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { previewView })

        if (gridEnabled) {
            CompositionGridOverlay(modifier = Modifier.fillMaxSize())
        }

        focusPoint?.let {
            FocusReticleOverlay(
                point = it,
                proMode = mode == CameraMode.PRO,
                modifier = Modifier.fillMaxSize(),
            )
        }

        CameraTopBar(
            gpsFix = gpsFix,
            mode = mode,
            flash = flash,
            torchEnabled = torchEnabled,
            gridEnabled = gridEnabled,
            macroEnabled = macroEnabled,
            onFlash = { flash = flash.next() },
            onTorch = { torchEnabled = !torchEnabled },
            onGrid = { gridEnabled = !gridEnabled },
            onMacro = { macroEnabled = !macroEnabled },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )

        if (gpsFix is GpsFixState.Unavailable) {
            MissingLocationNotice(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (mode == CameraMode.PRO) 328.dp else 230.dp),
            )
        }

        CameraBottomControls(
            mode = mode,
            selectedProParameter = selectedProParameter,
            settings = proSettings,
            capabilities = capabilities,
            minZoom = minZoom,
            maxZoom = maxZoom,
            zoomRatio = zoomRatio,
            linearZoom = linearZoom,
            isCapturing = isCapturing,
            onModeChange = { nextMode ->
                mode = nextMode
                if (nextMode == CameraMode.PRO) {
                    macroEnabled = false
                    if (!isProParameterEnabled(selectedProParameter, proSettings, capabilities)) {
                        selectedProParameter = ProParameter.WHITE_BALANCE
                    }
                }
            },
            onSelectProParameter = { selectedProParameter = it },
            onSettingsChange = { proSettings = it },
            onLinearZoom = { value ->
                linearZoom = value
                controller.setLinearZoom(value)
            },
            onShutter = onShutter,
            onNativeCamera = onNativeCamera,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun CompositionGridOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val lineColor = CameraWhite.copy(alpha = 0.32f)
        val strokeWidth = 0.8.dp.toPx()
        for (i in 1..2) {
            val x = size.width * i / 3f
            val y = size.height * i / 3f
            drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth)
            drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth)
        }
    }
}

@Composable
private fun FocusReticleOverlay(
    point: Offset,
    proMode: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val color = if (proMode) CameraAmber else CameraGreen
        val radius = 25.dp.toPx()
        val gap = 9.dp.toPx()
        val tick = 8.dp.toPx()
        drawCircle(
            color = color.copy(alpha = 0.88f),
            radius = radius,
            center = point,
            style = Stroke(width = 1.2.dp.toPx()),
        )
        drawLine(color, point + Offset(0f, -radius - gap), point + Offset(0f, -radius + tick))
        drawLine(color, point + Offset(radius + gap, 0f), point + Offset(radius - tick, 0f))
        drawLine(color, point + Offset(0f, radius + gap), point + Offset(0f, radius - tick))
        drawLine(color, point + Offset(-radius - gap, 0f), point + Offset(-radius + tick, 0f))
    }
}

private fun nativePhotoUri(context: Context, photo: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photo)
