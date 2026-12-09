package com.florapin.app.navigation

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.florapin.app.R
import com.florapin.app.data.AccountStorage
import com.florapin.app.data.FloraDatabase
import com.florapin.app.data.FlowerEntity
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.auth.AndroidSessionState
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.OfflineLoginProfile
import com.florapin.app.onboarding.OnboardingPrefs
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.HttpException

/**
 * Garde d'authentification du graphe de navigation (NODE-60) : sans session,
 * l'app démarre sur l'écran de connexion.
 */
@RunWith(AndroidJUnit4::class)
class NavAuthGateTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun startsOnLogin_whenLoggedOut() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        OnboardingPrefs(context).setDone()
        EncryptedTokenStore(context).clear()

        compose.setContent { FloraNavHost() }

        // L'en-tête « Connexion » de LoginScreen est la destination de départ.
        compose.onNodeWithText("Connexion").assertExists()
    }

    @Test
    fun expiredSessionReturnsToLoginThenServerOutageStillAllowsTheLocalGallery() {
        // Ce scénario utilise le coffre d'identifiants de l'application de test.
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolatedSessionTest") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tokens = EncryptedTokenStore(context)
        val profile = OfflineLoginProfile(
            id = UUID.randomUUID().toString(),
            email = "recette-session@example.invalid",
            displayName = "Recette hors ligne",
            createdAt = "2026-01-01T00:00:00Z",
            emailVerified = false,
            avatarUrl = null,
        )
        val password = "mot-de-passe-de-recette"
        val storage = AccountStorage.forAccount(profile.id, null)
        val directory = storage.photosDir(context).apply { mkdirs() }
        val image = File(directory, "recette.jpg")
        val database = FloraDatabase.getInstance(context, storage)

        try {
            OnboardingPrefs(context).setDone()
            tokens.clear()
            tokens.saveOfflineLogin(profile.email, password, profile)
            tokens.startSession("acces-recette", "renouvellement-recette", profile)
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bitmap.recycle()
            val flowerId = runBlocking {
                database.flowerDao().insert(FlowerEntity(imagePath = image.path, createdAt = 1L))
            }

            MockWebServer().use { server ->
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                        "/api/v1/users/me", "/api/v1/auth/refresh" -> MockResponse().setResponseCode(401)
                        "/api/v1/auth/login" -> MockResponse().setResponseCode(503)
                        else -> MockResponse().setHeader("Content-Type", "application/json").setBody("[]")
                    }
                }
                NetworkModule.resetAuthenticatedForTest()
                val apis = NetworkModule.createAuthenticated(tokens, server.url("/api/v1/").toString())
                compose.setContent { FloraNavHost() }
                compose.onNodeWithContentDescription("Ouvrir la carte").assertExists()

                val refused = runBlocking { runCatching { apis.auth.me() }.exceptionOrNull() }
                assertEquals(401, (refused as? HttpException)?.code())
                compose.onNodeWithText(context.getString(R.string.session_expired)).assertExists()
                compose.onNodeWithContentDescription("Ouvrir la carte").assertDoesNotExist()
                assertTrue(image.isFile)

                compose.onNodeWithText("Email").performTextInput(profile.email)
                compose.onNodeWithText("Mot de passe").performTextInput(password)
                compose.onNodeWithText("Se connecter").performScrollTo().performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithContentDescription("Ouvrir la carte").fetchSemanticsNodes().isNotEmpty()
                }

                assertEquals(AndroidSessionState.OFFLINE, tokens.sessionState.value)
                assertEquals(profile.id, tokens.userId())
                assertNull(tokens.refreshToken())
                assertEquals(image.path, runBlocking { database.flowerDao().getById(flowerId)?.imagePath })
                assertTrue(image.isFile)
                compose.onNodeWithText(context.getString(R.string.session_expired)).assertDoesNotExist()
            }
        } finally {
            tokens.clearDeletedAccount(profile.id)
            tokens.clear()
            NetworkModule.resetAuthenticatedForTest()
            database.close()
            context.deleteDatabase(storage.name(FloraDatabase.DB_NAME))
            image.delete()
            directory.delete()
        }
    }
}
