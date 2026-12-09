package com.florapin.app.push

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.auth.EncryptedTokenStore
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationPollWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val tokens = EncryptedTokenStore(context)
    private val notifications = requireNotNull(context.getSystemService(NotificationManager::class.java))

    @After
    fun cleanUp() {
        tokens.clear()
        NotificationScheduler.stop(context)
        NetworkModule.resetAuthenticatedForTest()
    }

    @Test
    fun afficheUneNouvelleNotificationUneSeuleFois() = runBlocking {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
        notifications.cancelAll()
        MockWebServer().use { server ->
            server.start()
            tokens.save("test-access", "test-refresh")
            tokens.saveUserId(UUID.randomUUID().toString())
            NetworkModule.resetAuthenticatedForTest()
            NetworkModule.createAuthenticated(tokens, server.url("/").toString())

            val old = notification("old", "2026-12-09T12:00:00Z")
            val fresh = notification("new", "2026-12-09T12:01:00Z")
            server.enqueue(json("[$old]"))
            assertEquals(ListenableWorker.Result.success(), poll())
            assertTrue(notifications.activeNotifications.isEmpty())

            server.enqueue(json("[$fresh,$old]"))
            assertEquals(ListenableWorker.Result.success(), poll())
            withTimeout(5_000) {
                while (notifications.activeNotifications.none {
                        it.notification.extras.getString(Notification.EXTRA_TITLE) == "Nouveau cœur"
                    }) {
                    delay(50)
                }
            }

            notifications.cancelAll()
            withTimeout(5_000) {
                while (notifications.activeNotifications.isNotEmpty()) delay(50)
            }
            server.enqueue(json("[$fresh,$old]"))
            assertEquals(ListenableWorker.Result.success(), poll())
            assertTrue(notifications.activeNotifications.isEmpty())

            tokens.clear()
            assertEquals(ListenableWorker.Result.success(), poll())
            assertEquals(3, server.requestCount)
        }
    }

    private suspend fun poll(): ListenableWorker.Result =
        TestListenableWorkerBuilder<NotificationPollWorker>(context).build().doWork()

    private fun notification(id: String, createdAt: String) =
        """{"id":"$id","type":"flower_liked","data":{"flowerId":"test-flower"},"createdAt":"$createdAt"}"""

    private fun json(body: String) = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body)
}
