package com.florapin.desktop.core

import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.crypto.MediaKeyRegistry
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

class ImageStoreE2eeTest {

    @AfterTest
    fun tearDown() {
        MediaKeyRegistry.clear()
    }

    @Test
    fun `cacheKey normalise extension enc vers webp`() {
        val key = ImageStore.cacheKey("https://cdn.test/florapin/flowers/abc.enc?X-Amz-Signature=1")
        assertTrue(key.endsWith(".webp"))
    }

    @Test
    fun `CryptoEngine et MediaKeyRegistry dechiffrent un media sur JVM desktop`() {
        val aesKey = CryptoEngine.generateAesKey()
        val plain = "webp-demo-desktop".toByteArray()
        val encrypted = CryptoEngine.encryptBlob(plain, aesKey, CryptoEngine.AAD_MEDIA)

        val url1 = "https://cdn.test/florapin/flowers/f1/cover.enc?X-Amz-Signature=111"
        val url2 = "https://cdn.test/florapin/flowers/f1/cover.enc?X-Amz-Signature=222"
        MediaKeyRegistry.registerFlowerKeys("f1", aesKey, urls = listOf(url1))

        val keyForRenewedUrl = MediaKeyRegistry.keyForUrl(url2)!!
        assertContentEquals(plain, CryptoEngine.decryptBlob(encrypted, keyForRenewedUrl, CryptoEngine.AAD_MEDIA))
    }
}
