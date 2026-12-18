package com.florapin.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoToneTest {
    @Test
    fun endpointsAndMidpoint() {
        val original = 0xff143c64.toInt()
        val restored = 0xff78a0c8.toInt()
        for (style in PhotoStyle.entries) {
            assertEquals(original, PhotoTone.pixel(original, restored, PhotoSettings(style, 0), .4f))
        }
        assertEquals(restored, PhotoTone.pixel(original, restored, PhotoSettings(PhotoStyle.RESTORE), .4f))
        assertEquals(0xff466e96.toInt(), PhotoTone.pixel(original, restored, PhotoSettings(PhotoStyle.RESTORE, 50), .4f))
    }

    @Test
    fun balancedExposureAndWhiteProtection() {
        assertEquals(PhotoSettings(PhotoStyle.NATURAL, 100), PhotoSettings())
        assertEquals(0f, PhotoTone.lift(floatArrayOf(.6f, .8f)), 1e-6f)
        assertEquals(.32f, PhotoTone.lift(floatArrayOf(.1f, .2f, .3f)), 1e-6f)
        for (style in PhotoStyle.entries) {
            assertEquals(-1, PhotoTone.pixel(0, -1, PhotoSettings(style), .48f))
        }
        val dim = 0xff404040.toInt()
        val natural = PhotoTone.pixel(dim, dim, PhotoSettings(), .32f)
        val vivid = PhotoTone.pixel(dim, dim, PhotoSettings(PhotoStyle.VIVID), .32f)
        assertTrue(natural > dim)
        assertTrue(vivid < natural)
        assertEquals(natural and 255, (natural ushr 16) and 255)
    }
}
