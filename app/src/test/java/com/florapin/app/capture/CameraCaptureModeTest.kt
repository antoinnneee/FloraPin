package com.florapin.app.capture

import androidx.camera.core.ImageCapture
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraCaptureModeTest {
    @Test
    fun `le mode classique utilise ZSL quand le capteur le supporte`() {
        assertEquals(
            ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG,
            resolveCaptureMode(CameraMode.CLASSIC, zslSupported = true),
        )
    }

    @Test
    fun `le mode classique se replie sur la latence minimale sans ZSL`() {
        assertEquals(
            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            resolveCaptureMode(CameraMode.CLASSIC, zslSupported = false),
        )
    }

    @Test
    fun `le mode pro conserve la qualite maximale`() {
        assertEquals(
            ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
            resolveCaptureMode(CameraMode.PRO, zslSupported = true),
        )
        assertEquals(
            ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY,
            resolveCaptureMode(CameraMode.PRO, zslSupported = false),
        )
    }
}
