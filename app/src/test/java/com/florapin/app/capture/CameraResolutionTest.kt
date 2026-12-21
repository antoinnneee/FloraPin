package com.florapin.app.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraResolutionTest {
    @Test
    fun `selectionne 4096x3072 et exclut les capteurs 16 et 50 Mpx`() {
        val sizes = listOf(
            ImageDimensions(8192, 6144), // 50,3 Mpx
            ImageDimensions(4608, 3456), // 15,9 Mpx
            ImageDimensions(4096, 3072), // 12,6 Mpx
            ImageDimensions(4000, 3000), // 12,0 Mpx
            ImageDimensions(3264, 2448), // 8,0 Mpx
        )
        assertEquals(
            listOf(
                ImageDimensions(4096, 3072),
                ImageDimensions(4000, 3000),
                ImageDimensions(3264, 2448),
            ),
            filterCaptureSizes(sizes),
        )
    }

    @Test
    fun `exclut une taille 16-9 dont le grand cote depasse 4096 px`() {
        val sizes = listOf(
            ImageDimensions(4608, 2592), // 11,9 Mpx mais grand côté > 4096
            ImageDimensions(3840, 2160), // 8,3 Mpx
            ImageDimensions(4032, 3024), // 12,2 Mpx
        )
        assertEquals(
            listOf(
                ImageDimensions(4032, 3024),
                ImageDimensions(3840, 2160),
            ),
            filterCaptureSizes(sizes),
        )
    }

    @Test
    fun `repli sur la plus petite taille si aucune ne tient dans le plafond`() {
        val sizes = listOf(
            ImageDimensions(8192, 6144),
            ImageDimensions(4608, 3456),
        )
        assertEquals(
            listOf(ImageDimensions(4608, 3456)),
            filterCaptureSizes(sizes),
        )
    }
}
