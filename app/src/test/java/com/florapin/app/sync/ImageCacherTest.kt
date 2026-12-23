package com.florapin.app.sync

import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.crypto.MediaKeyRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImageCacherTest {
    @get:Rule val temp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var cacher: ImageCacher

    @Before
    fun setUp() {
        MediaKeyRegistry.clear()
        server = MockWebServer().apply { start() }
        cacher = ImageCacher(OkHttpClient(), File(temp.root, "photos"))
    }

    @After
    fun tearDown() {
        MediaKeyRegistry.clear()
        server.shutdown()
    }

    @Test
    fun http404And410ReturnRemoteObjectMissing() = runBlocking {
        for (code in listOf(404, 410)) {
            server.enqueue(MockResponse().setResponseCode(code))
            val result = cacher.cacheResult(
                key = "srv-$code",
                url = server.url("/bucket/missing-$code.webp").toString(),
            )
            assertEquals(ImageCacheResult.RemoteObjectMissing, result)
        }
    }

    @Test
    fun http403ReturnsTransientFailure() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403))
        val result = cacher.cacheResult(
            key = "srv-403",
            url = server.url("/bucket/expired.webp").toString(),
        )
        assertEquals(ImageCacheResult.TransientFailure, result)
    }

    @Test
    fun encryptedBlobWithoutKeyReturnsPermanentlyUnavailable() = runBlocking {
        val cipher = CryptoEngine.encryptBlob(
            byteArrayOf(1, 2, 3, 4),
            CryptoEngine.generateAesKey(),
            CryptoEngine.AAD_MEDIA,
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(cipher)),
        )
        val result = cacher.cacheResult(
            key = "srv-e2ee",
            url = server.url("/bucket/encrypted.enc").toString(),
        )
        assertEquals(ImageCacheResult.PermanentlyUnavailable, result)
    }
}
