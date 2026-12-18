package com.florapin.app.profile

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.florapin.app.BuildConfig
import com.florapin.app.ui.theme.FloraPinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileFeedbackTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun feedbackOpensMailWithOnlyRecipientAndSubject() {
        var draft: Intent? = null
        showProfileBar(darkTheme = false) { draft = it }

        compose.onNodeWithText("Donner mon avis").assertIsDisplayed().performClick()

        val intent = requireNotNull(draft)
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals(
            "mailto:${BuildConfig.SUPPORT_EMAIL}?subject=Mon avis sur FloraPin ${BuildConfig.VERSION_NAME}",
            Uri.decode(intent.dataString),
        )
        assertNull(intent.extras)
    }

    @Test
    fun missingMailAppOffersSupportAddress() {
        showProfileBar(darkTheme = true) { throw ActivityNotFoundException() }

        compose.onNodeWithText("Donner mon avis").assertIsDisplayed().performClick()

        compose.onNodeWithText(BuildConfig.SUPPORT_EMAIL, substring = true).assertIsDisplayed()
        compose.onNodeWithText("Copier l’adresse").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithText("Annuler").performClick()
        compose.onNodeWithText("Copier l’adresse").assertDoesNotExist()
    }

    private fun showProfileBar(darkTheme: Boolean, onStart: (Intent) -> Unit) {
        compose.setContent {
            val context = LocalContext.current
            val interceptor = remember(context) {
                object : ContextWrapper(context) {
                    override fun startActivity(intent: Intent) = onStart(intent)
                }
            }
            CompositionLocalProvider(LocalContext provides interceptor) {
                FloraPinTheme(darkTheme = darkTheme) { ProfileTopBar() }
            }
        }
    }
}
