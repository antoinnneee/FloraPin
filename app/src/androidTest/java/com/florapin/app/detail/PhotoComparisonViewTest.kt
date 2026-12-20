package com.florapin.app.detail

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.florapin.app.capture.ImageDimensions
import com.florapin.app.capture.FENetPreview
import com.florapin.app.ui.theme.FloraPinTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoComparisonViewTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun chooseInLightTheme() = checkModes(false)

    @Test
    fun chooseInDarkTheme() = checkModes(true)

    private fun checkModes(dark: Boolean) {
        val context: Context = ApplicationProvider.getApplicationContext()
        val editor = PhotoEditorViewModel(GalleryPhotoEnhancement(context))
        editor.open(EditablePhoto(0))
        compose.setContent {
            FloraPinTheme(darkTheme = dark) {
                PhotoEnhancementDialog(editor)
            }
        }
        compose.onNodeWithText("FENet Nano V9.1").assertIsDisplayed()
        compose.onNodeWithText("FENet Large V8.1").assertDoesNotExist()
        compose.onNodeWithText("Changer de mode").assertDoesNotExist()
        compose.onNodeWithText("Agrandir la photo").assertDoesNotExist()
        compose.onNodeWithText("Garder l’originale").performClick()
        compose.runOnIdle { assertTrue(editor.target == null) }
    }

    @Test
    fun previewInLightTheme() = checkPreview(false)

    @Test
    fun previewInDarkTheme() = checkPreview(true)

    private fun checkPreview(dark: Boolean) {
        val before = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        val after = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        compose.setContent {
            FloraPinTheme(darkTheme = dark) {
                CenterComparison(FENetPreview(before, after), 12, Modifier.fillMaxSize())
            }
        }
        compose.onNodeWithText("Aperçu du centre", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Amélioration · 12 %").assertIsDisplayed()
        compose.onNodeWithText("Appliquer").assertDoesNotExist()
        val slider = compose.onNodeWithContentDescription("Curseur de comparaison")
        compose.waitUntil(10_000) {
            val image = slider.captureToImage().asAndroidBitmap()
                image.getPixel(image.width / 4, image.height / 2) == Color.GREEN &&
                    image.getPixel(3 * image.width / 4, image.height / 2) == Color.BLUE
        }
    }

    @Test
    fun zoomedPortraitCanFillLandscapeViewport() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val before = sampleImage(context, Color.GREEN, 80, 160)
        val after = sampleImage(context, Color.BLUE, 80, 160)
        val position = ComparisonPosition()
        try {
            val comparison = PhotoComparison(before, after, ImageDimensions(80, 160))
            compose.setContent { PhotoComparisonView(comparison, Modifier.size(320.dp, 160.dp), position) }
            val slider = compose.onNodeWithContentDescription("Curseur de comparaison")
            fun colorAt(fraction: Float): Int = slider.captureToImage().asAndroidBitmap().let {
                it.getPixel((it.width * fraction).toInt(), it.height / 4)
            }
            compose.waitUntil(10_000) { colorAt(.45f) == Color.GREEN }
            assertTrue(colorAt(.1f) == Color.BLACK)
            compose.runOnIdle { position.scale = 5f }
            compose.waitUntil(10_000) { colorAt(.1f) == Color.GREEN && colorAt(.9f) == Color.BLUE }
            slider.performTouchInput { swipe(center, Offset(width * .06f, center.y)) }
            assertTrue(colorAt(.2f) == Color.BLUE)
        } finally {
            before.delete()
            after.delete()
        }
    }

    @Test
    fun draggingShowsMoreOfEitherVersion() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val before = sampleImage(context, Color.GREEN)
        val after = sampleImage(context, Color.BLUE)
        try {
            val sample = PhotoComparison(before, after, ImageDimensions(80, 60))
            compose.setContent { PhotoComparisonView(sample, Modifier.fillMaxSize()) }
            val slider = compose.onNodeWithContentDescription("Curseur de comparaison")
            fun colorAt(fraction: Float): Int = slider.captureToImage().asAndroidBitmap().let {
                it.getPixel((it.width * fraction).toInt(), it.height / 2 - 40)
            }
            compose.waitUntil(5_000) { colorAt(0.25f) == Color.GREEN && colorAt(0.75f) == Color.BLUE }

            slider.performTouchInput {
                down(0, Offset(width * 0.4f, center.y))
                down(1, Offset(width * 0.6f, center.y))
                updatePointerTo(0, Offset(width * 0.2f, center.y))
                updatePointerTo(1, Offset(width * 0.8f, center.y))
                move()
                up(0)
                up(1)
            }
            assertTrue(colorAt(0.25f) == Color.GREEN && colorAt(0.75f) == Color.BLUE)

            slider.performTouchInput { swipe(center, Offset(width * 0.15f, center.y)) }
            val moreImproved = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
            assertTrue(moreImproved > 0.75f)
            assertTrue(colorAt(0.25f) == Color.BLUE)

            slider.performTouchInput { swipe(Offset(width * 0.15f, center.y), Offset(width * 0.85f, center.y)) }
            val moreOriginal = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
            assertTrue(moreOriginal < 0.25f)
            assertTrue(colorAt(0.75f) == Color.GREEN)
        } finally {
            before.delete()
            after.delete()
        }
    }

    private fun sampleImage(context: Context, color: Int, width: Int = 80, height: Int = 60): File {
        val file = File.createTempFile("comparison", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(color)
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
        return file
    }
}
