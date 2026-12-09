package com.florapin.app.detail

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.florapin.app.capture.ImageDimensions
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoComparisonViewTest {
    @get:Rule val compose = createComposeRule()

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
                it.getPixel((it.width * fraction).toInt(), it.height / 4)
            }
            compose.waitUntil(5_000) { colorAt(0.25f) == Color.GREEN && colorAt(0.75f) == Color.BLUE }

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

    private fun sampleImage(context: Context, color: Int): File {
        val file = File.createTempFile("comparison", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(color)
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
        return file
    }
}
