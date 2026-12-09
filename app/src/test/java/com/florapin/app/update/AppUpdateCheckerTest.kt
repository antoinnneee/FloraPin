package com.florapin.app.update

import com.florapin.app.network.NetworkModule
import com.florapin.app.network.dto.AppVersionDto
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppUpdateCheckerTest {

    @Before
    fun setUp() {
        AppUpdateChecker.resetCacheForTest()
    }

    @After
    fun tearDown() {
        AppUpdateChecker.resetCacheForTest()
    }

    @Test
    fun `evaluate retourne null si le serveur n'est pas configure ou si l'app est a jour`() {
        val unconfigured = AppVersionDto(latestVersionCode = 0, latestVersionName = "")
        assertNull(
            AppUpdateChecker.evaluate(
                remote = unconfigured,
                currentVersionCode = 43,
                dismissedVersionCode = UpdatePromptPreferences.NO_VERSION,
            ),
        )

        val sameVersion = AppVersionDto(latestVersionCode = 43, latestVersionName = "1.25.3")
        assertNull(
            AppUpdateChecker.evaluate(
                remote = sameVersion,
                currentVersionCode = 43,
                dismissedVersionCode = UpdatePromptPreferences.NO_VERSION,
            ),
        )
    }

    @Test
    fun `evaluate retourne la mise a jour disponible et respecte le masquage utilisateur`() {
        val remote = AppVersionDto(
            latestVersionCode = 44,
            latestVersionName = "1.25.4",
            minVersionCode = 40,
            releaseNotes = "Améliorations hors ligne.",
            storeUrl = "https://florapin.pattounecorp.ovh/download",
        )

        val shown = AppUpdateChecker.evaluate(
            remote = remote,
            currentVersionCode = 43,
            dismissedVersionCode = UpdatePromptPreferences.NO_VERSION,
        )
        assertNotNull(shown)
        assertEquals(44, shown!!.versionCode)
        assertEquals("1.25.4", shown.versionName)
        assertEquals("Améliorations hors ligne.", shown.releaseNotes)
        assertEquals("https://florapin.pattounecorp.ovh/download", shown.storeUrl)
        assertFalse(shown.isRequired)

        val dismissed = AppUpdateChecker.evaluate(
            remote = remote,
            currentVersionCode = 43,
            dismissedVersionCode = 44,
        )
        assertNull(dismissed)
    }

    @Test
    fun `evaluate ignore le masquage lorsque minVersionCode depasse la version installee`() {
        val remote = AppVersionDto(
            latestVersionCode = 45,
            latestVersionName = "1.26.0",
            minVersionCode = 44,
            storeUrl = "",
        )

        val update = AppUpdateChecker.evaluate(
            remote = remote,
            currentVersionCode = 43,
            dismissedVersionCode = 45,
        )
        assertNotNull(update)
        assertTrue(update!!.isRequired)
        assertEquals(AppUpdateChecker.DEFAULT_PLAY_STORE_URL, update.storeUrl)
    }

    @Test
    fun `sanitizeStoreUrl rejette les schemas non HTTPS`() {
        assertEquals(
            AppUpdateChecker.DEFAULT_PLAY_STORE_URL,
            AppUpdateChecker.sanitizeStoreUrl("javascript:alert(1)"),
        )
        assertEquals(
            AppUpdateChecker.DEFAULT_PLAY_STORE_URL,
            AppUpdateChecker.sanitizeStoreUrl("http://insecure.example/app.apk"),
        )
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.florapin.app",
            AppUpdateChecker.sanitizeStoreUrl(
                "https://play.google.com/store/apps/details?id=com.florapin.app",
            ),
        )
    }

    @Test
    fun `check interroge GET app-version android, met en cache et gere les erreurs HTTP`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "platform": "android",
                          "latestVersionCode": 44,
                          "latestVersionName": "1.25.4",
                          "minVersionCode": 1,
                          "releaseNotes": "Cartes plus fluides",
                          "storeUrl": "https://play.google.com/store/apps/details?id=com.florapin.app"
                        }
                        """.trimIndent(),
                    ),
            )
            val api = NetworkModule.createPublicAppVersionApi(server.url("/api/v1/").toString())

            val first = AppUpdateChecker.check(
                api = api,
                currentVersionCode = 43,
                dismissedVersionCode = UpdatePromptPreferences.NO_VERSION,
                nowMs = 1_000L,
            )
            assertNotNull(first)
            assertEquals("1.25.4", first!!.versionName)
            assertEquals("/api/v1/app-version/android", server.takeRequest().path)

            // Deuxième appel dans la fenêtre de cache : aucun nouvel appel HTTP.
            val cached = AppUpdateChecker.check(
                api = api,
                currentVersionCode = 43,
                dismissedVersionCode = UpdatePromptPreferences.NO_VERSION,
                nowMs = 2_000L,
            )
            assertEquals(first, cached)
            assertEquals(1, server.requestCount)

            // Erreur serveur après expiration du cache : retour silencieux null.
            server.enqueue(MockResponse().setResponseCode(503))
            val failed = AppUpdateChecker.check(
                api = api,
                currentVersionCode = 43,
                dismissedVersionCode = UpdatePromptPreferences.NO_VERSION,
                nowMs = 20 * 60 * 1_000L,
            )
            assertNull(failed)
        } finally {
            server.shutdown()
        }
    }
}
