package com.florapin.app.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageDecodePlanTest {
    @Test
    fun keepsEnoughPixelsForPremiumOn16And50MegapixelSources() {
        assertEquals(1, ImageDimensions(4608, 3456).sampleSize(4000, 32_000_000, true))
        assertEquals(2, ImageDimensions(8192, 6144).sampleSize(4000, 32_000_000, true))
        assertEquals(ImageDimensions(4000, 3000), ImageDimensions(4096, 3072).fitInside(4000))
    }

    @Test
    fun accountsForSourceAndTransformedBitmapUnderLowMemory() {
        val normal = ImageDimensions(4000, 3000)
        assertEquals(1, normal.sampleSize(4000, 16_000_000, false))
        assertEquals(2, normal.sampleSize(4000, 16_000_000, true))
        assertEquals(2, ImageDimensions(7900, 7700).sampleSize(4000, 32_000_000, false))
        assertEquals(4, ImageDimensions(8192, 6144).sampleSize(4000, 16_000_000, false))
    }

    @Test
    fun thumbnailDecodesAtItsOwnScaleAndNeverEnlargesSmallSources() {
        assertEquals(16, ImageDimensions(8192, 6144).sampleSize(400, 32_000_000, false))
        assertEquals(ImageDimensions(150, 100), ImageDimensions(150, 100).fitInside(400))
    }
}
