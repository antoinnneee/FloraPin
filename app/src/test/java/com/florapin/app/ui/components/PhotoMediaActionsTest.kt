package com.florapin.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoMediaActionsTest {

    @Test
    fun `mimeTypeForPath infere le format image meme avec query string`() {
        assertEquals("image/png", mimeTypeForPath("photo.PNG?sig=123"))
        assertEquals("image/webp", mimeTypeForPath("https://cdn.example.com/a/b.webp?token=abc"))
        assertEquals("image/jpeg", mimeTypeForPath("capture.jpg"))
        assertEquals("image/jpeg", mimeTypeForPath("capture"))
    }

    @Test
    fun `extensionForMime mappe les formats pris en charge`() {
        assertEquals("png", extensionForMime("image/png"))
        assertEquals("webp", extensionForMime("image/webp"))
        assertEquals("jpg", extensionForMime("image/jpeg"))
        assertEquals("jpg", extensionForMime("application/octet-stream"))
    }

    @Test
    fun `sanitizeBaseName nettoie les accents et espaces`() {
        assertEquals("ophrys_abeille", sanitizeBaseName("Ophrys abeille !"))
        assertEquals("florapin", sanitizeBaseName("   "))
        assertEquals(40, sanitizeBaseName("a".repeat(60)).length)
    }
}
