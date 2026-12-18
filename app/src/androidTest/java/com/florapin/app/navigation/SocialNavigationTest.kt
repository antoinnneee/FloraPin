package com.florapin.app.navigation

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.florapin.app.feed.SocialOverview
import com.florapin.app.gallery.GalleryControls
import com.florapin.app.gallery.GalleryDisplayMode
import com.florapin.app.gallery.GallerySort
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.OfflineLoginProfile
import com.florapin.app.onboarding.OnboardingPrefs
import com.florapin.app.profile.FriendsShortcut
import com.florapin.app.ui.theme.FloraPinTheme
import java.util.UUID
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class SocialNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun galleryKeepsSearchAndDisplaySettingsAvailableWithoutNewRequests() {
        var mode = GalleryDisplayMode.COMFORTABLE
        compose.setContent {
            var query by remember { mutableStateOf("") }
            FloraPinTheme(darkTheme = true) {
                GalleryControls(
                    label = "Juin 2026", query = query, onQueryChange = { query = it },
                    sort = GallerySort.DATE_DESC, onSort = {}, mode = mode, onMode = { mode = it },
                    identifyBadge = 0, onOpenIdentify = {},
                )
            }
        }
        compose.onNodeWithText("demande", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Rechercher une plante").performClick()
        compose.onNodeWithText("Rechercher une plante").performTextInput("iris")
        compose.onNodeWithText("iris").assertIsDisplayed()
        compose.onNodeWithContentDescription("Fermer la recherche").performClick()
        compose.onNodeWithText("Juin 2026").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tri et affichage").performClick()
        compose.onNodeWithText("Liste").performClick()
        assertEquals(GalleryDisplayMode.LIST, mode)
    }

    @Test
    fun identificationBannerOpensRequestsAndFeedRemainsReachable() {
        // Exécution réservée à l’émulateur éphémère, comme NavAuthGateTest.
        assumeTrue(InstrumentationRegistry.getArguments().getString("isolatedSessionTest") == "true")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tokens = EncryptedTokenStore(context)
        val now = "2026-06-01T10:00:00Z"
        val profile = OfflineLoginProfile(
            id = UUID.randomUUID().toString(),
            email = "test@example.invalid",
            displayName = "Recette",
            createdAt = now,
            emailVerified = true,
            avatarUrl = null,
        )
        val banner = "1 nouvelle demande d’identification"
        var flower = "iris"
        try {
            OnboardingPrefs(context).setDone()
            tokens.startSession("test-access", "test-refresh", profile)
            MockWebServer().use { server ->
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val json = when (request.requestUrl?.encodedPath) {
                            "/api/v1/identification-requests" -> """
                                [{"id":"$flower","ownerId":"friend","imageUrl":"",
                                  "takenAt":"$now","notes":"","visibility":"friends",
                                  "createdAt":"$now","updatedAt":"$now"}]
                            """.trimIndent()
                            "/api/v1/friendships" -> """
                                [{"id":"friendship","status":"pending","direction":"incoming",
                                  "user":{"id":"friend","displayName":"Léa","email":"lea@example.invalid"},
                                  "createdAt":"$now"}]
                            """.trimIndent()
                            else -> "[]"
                        }
                        return MockResponse().setHeader("Content-Type", "application/json").setBody(json)
                    }
                }
                NetworkModule.resetAuthenticatedForTest()
                NetworkModule.createAuthenticated(tokens, server.url("/api/v1/").toString())
                compose.setContent { FloraPinTheme { FloraNavHost() } }
                waitForText(banner)
                compose.onNodeWithText(banner).performClick()
                compose.onNodeWithText("Identification").assertIsSelected()
                compose.onNodeWithText("À identifier").performClick()
                compose.onNodeWithText("Mes demandes").performClick()
                compose.onNodeWithText("Accueil").performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText(banner).fetchSemanticsNodes().isEmpty()
                }
                compose.onNodeWithText("Partagées").performClick()
                compose.onNodeWithText("Fil").assertIsSelected()
                compose.onNodeWithText("Identification").performClick().assertIsSelected()
                compose.onNodeWithText("À identifier").performClick()
                compose.onNodeWithText("Mes demandes").performClick()
                flower = "rose"
                compose.onNodeWithText("Accueil").performClick()
                waitForText(banner)
                compose.onNodeWithText(banner).performClick()
                compose.onNodeWithText("À identifier").assertIsDisplayed()
                compose.onNodeWithText("Profil").performClick()
                waitForText("1 invitation en attente")
                compose.onNodeWithText("Mes amis").performClick()
                waitForText("Demandes reçues")
            }
        } finally {
            tokens.clearDeletedAccount(profile.id)
            tokens.clear()
            NetworkModule.resetAuthenticatedForTest()
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun friendsStayAccessibleWithOrWithoutPendingInvitations() {
        var clicked = false
        val count = mutableStateOf(2)
        compose.setContent {
            FloraPinTheme(darkTheme = true) {
                FriendsShortcut(SocialOverview(invitations = count.value)) { clicked = true }
            }
        }
        compose.onNodeWithText("2 invitations en attente").assertIsDisplayed()
        compose.runOnIdle { count.value = 0 }
        compose.onNodeWithText("2 invitations en attente").assertDoesNotExist()
        compose.onNodeWithText("Mes amis").performClick()
        assertTrue(clicked)
    }
}
