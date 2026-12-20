package com.florapin.app.profile

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.florapin.app.R
import com.florapin.app.capture.ExperimentalFeaturesPreferences
import com.florapin.app.ui.theme.FloraPinTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExperimentalFeaturesTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    @After
    fun clearPrefs() {
        context.getSharedPreferences(ExperimentalFeaturesPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun photoEnhancementDefaultsOffAndTogglesInLightTheme() {
        val prefs = ExperimentalFeaturesPreferences(context)
        assertFalse(prefs.isPhotoEnhancementEnabled())
        assertFalse(runBlocking { prefs.photoEnhancementFlow().first() })

        compose.setContent {
            FloraPinTheme(darkTheme = false) {
                ExperimentalFeaturesSection()
            }
        }

        val title = context.getString(R.string.experimental_features_title)
        val label = context.getString(R.string.experimental_photo_enhance_label)
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.onNodeWithText(label).assertIsDisplayed().assertIsOff()

        compose.onNodeWithText(label).performClick()
        compose.onNodeWithText(label).assertIsOn()
        assertTrue(prefs.isPhotoEnhancementEnabled())
        assertTrue(runBlocking { prefs.photoEnhancementFlow().first() })

        compose.onNodeWithText(label).performClick()
        compose.onNodeWithText(label).assertIsOff()
        assertFalse(prefs.isPhotoEnhancementEnabled())
    }

    @Test
    fun sectionRendersOffByDefaultInDarkTheme() {
        val prefs = ExperimentalFeaturesPreferences(context)
        assertFalse(prefs.isPhotoEnhancementEnabled())

        compose.setContent {
            FloraPinTheme(darkTheme = true) {
                ExperimentalFeaturesSection()
            }
        }

        val title = context.getString(R.string.experimental_features_title)
        val label = context.getString(R.string.experimental_photo_enhance_label)
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.onNodeWithText(label).assertIsDisplayed().assertIsOff()
    }
}
