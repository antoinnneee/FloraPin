package com.florapin.app.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickSrNetTest {
    @Test
    fun bundledModel_enlargesOrientedPhotoAcrossTileBoundaries() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("quicksr-source", ".jpg", context.cacheDir)
        val target = File.createTempFile("quicksr-output", ".jpg", context.cacheDir)
        try {
            val bitmap = Bitmap.createBitmap(150, 135, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.rgb(38, 163, 72))
            source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it)) }
            bitmap.recycle()
            ExifInterface(source.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }

            QuickSrNet.writeEnhancedPhoto(context, source, target)

            val result = checkNotNull(BitmapFactory.decodeFile(target.absolutePath))
            try {
                assertEquals(540, result.width)
                assertEquals(600, result.height)
                for ((x, y) in listOf(0 to 0, 447 to 447, 448 to 448, 539 to 599)) {
                    val pixel = result.getPixel(x, y)
                    assertTrue("Vert attendu en ($x, $y)", Color.green(pixel) > Color.red(pixel) + 60)
                }
            } finally {
                result.recycle()
            }
        } finally {
            source.delete()
            target.delete()
        }
    }
}
