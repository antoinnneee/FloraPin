package com.florapin.app.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.florapin.app.data.FloraDatabase
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.PhotoEntity
import com.florapin.app.data.PhotoRepository
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageCompressionEngineTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val directory = Files.createTempDirectory(context.cacheDir.toPath(), "compression").toFile()

    @After
    fun cleanUp() {
        directory.deleteRecursively()
    }

    @Test
    fun compresses16And50MegapixelJpegsToThePremiumSize() {
        val source16 = capture("16mp.jpg", 4608, 3456)
        val source50 = capture("50mp.jpg", 8192, 6144, ExifInterface.ORIENTATION_ROTATE_90)

        val first = compressImageVariants(source16, ImageQualityPolicy.premium, pixelBudget = 32_000_000)
        assertDimensions(first.full, 4000, 3000)
        assertDimensions(first.thumbnail, 400, 300)
        val second = compressImageVariants(source50, ImageQualityPolicy.premium, pixelBudget = 32_000_000)
        assertDimensions(second.full, 3000, 4000)
        assertDimensions(second.thumbnail, 300, 400)
        assertTrue(source16.exists() && source50.exists())

        val reduced = compressImageVariants(source50, ImageQualityPolicy.premium, pixelBudget = 16_000_000)
        assertDimensions(reduced.full, 1536, 2048)
        assertDimensions(reduced.thumbnail, 300, 400)
    }

    @Test
    fun resizesAndPreservesAllExifOrientationsInBothVariants() {
        val expectedCorners = listOf(
            listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW),
            listOf(Color.GREEN, Color.RED, Color.YELLOW, Color.BLUE),
            listOf(Color.YELLOW, Color.BLUE, Color.GREEN, Color.RED),
            listOf(Color.BLUE, Color.YELLOW, Color.RED, Color.GREEN),
            listOf(Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW),
            listOf(Color.BLUE, Color.RED, Color.YELLOW, Color.GREEN),
            listOf(Color.YELLOW, Color.GREEN, Color.BLUE, Color.RED),
            listOf(Color.GREEN, Color.YELLOW, Color.RED, Color.BLUE),
        )
        for ((index, corners) in expectedCorners.withIndex()) {
            val orientation = index + 1
            val source = capture("orientation-$orientation.jpg", 640, 480, orientation)
            val profile = ImageQualityPolicy.premium.copy(maxEdge = 600)
            val variants = compressImageVariants(source, profile)
            val portrait = orientation >= ExifInterface.ORIENTATION_TRANSPOSE
            assertDimensions(variants.full, if (portrait) 450 else 600, if (portrait) 600 else 450)
            assertDimensions(variants.thumbnail, if (portrait) 300 else 400, if (portrait) 400 else 300)
            assertEquals("Image EXIF $orientation", corners, cornersOf(variants.full))
            assertEquals("Miniature EXIF $orientation", corners, cornersOf(variants.thumbnail))
        }
    }

    @Test
    fun outOfMemoryOnOneCaptureRetainsItAndProcessesTheRest() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, FloraDatabase::class.java).build()
        try {
            val failed = capture("failed.jpg", 80, 60)
            val extra = capture("extra.jpg", 80, 60)
            val flowerId = db.flowerDao().insert(FlowerEntity(imagePath = failed.absolutePath, createdAt = 1))
            val photoId = db.photoDao().insert(PhotoEntity(flowerLocalId = flowerId, imagePath = extra.absolutePath))
            var profileReads = 0
            val engine = ImageCompressionEngine(FlowerRepository(db.flowerDao()), PhotoRepository(db.photoDao())) {
                if (profileReads++ == 0) throw OutOfMemoryError("Test de la pression mémoire")
                ImageQualityPolicy.premium
            }

            assertFalse(engine.compressPending())
            assertTrue(failed.exists())
            assertEquals(failed.absolutePath, db.flowerDao().getById(flowerId)?.imagePath)
            assertFalse(extra.exists())
            val result = PhotoStorage.webpFileFor(extra)
            assertEquals(result.absolutePath, db.photoDao().getById(photoId)?.imagePath)
            assertDimensions(result, 80, 60)
            assertDimensions(PhotoStorage.thumbnailFileFor(result), 80, 60)
            assertTrue(directory.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
        } finally {
            db.close()
        }
    }

    private fun capture(
        name: String,
        width: Int,
        height: Int,
        orientation: Int = ExifInterface.ORIENTATION_NORMAL,
    ): File {
        val file = File(directory, name)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
        try {
            val canvas = Canvas(bitmap)
            val paint = Paint()
            val midX = width / 2f
            val midY = height / 2f
            paint.color = Color.RED
            canvas.drawRect(0f, 0f, midX, midY, paint)
            paint.color = Color.GREEN
            canvas.drawRect(midX, 0f, width.toFloat(), midY, paint)
            paint.color = Color.BLUE
            canvas.drawRect(0f, midY, midX, height.toFloat(), paint)
            paint.color = Color.YELLOW
            canvas.drawRect(midX, midY, width.toFloat(), height.toFloat(), paint)
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        } finally {
            bitmap.recycle()
        }
        ExifInterface(file.absolutePath).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
        return file
    }

    private fun cornersOf(file: File): List<Int> {
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        assertNotNull(bitmap)
        try {
            val left = bitmap.width / 4
            val top = bitmap.height / 4
            val right = bitmap.width - 1 - left
            val bottom = bitmap.height - 1 - top
            return listOf(
                bitmap.getPixel(left, top), bitmap.getPixel(right, top),
                bitmap.getPixel(left, bottom), bitmap.getPixel(right, bottom),
            ).map { color ->
                Color.rgb(
                    if (Color.red(color) > 127) 255 else 0,
                    if (Color.green(color) > 127) 255 else 0,
                    if (Color.blue(color) > 127) 255 else 0,
                )
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun assertDimensions(file: File, width: Int, height: Int) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        assertEquals("image/webp", options.outMimeType)
        assertEquals(width, options.outWidth)
        assertEquals(height, options.outHeight)
    }
}
