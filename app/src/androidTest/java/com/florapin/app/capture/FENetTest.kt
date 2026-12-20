package com.florapin.app.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FENetTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun bundledModelsMatchDesktopAtEdgesAndTileBoundaries() {
        val source = Bitmap.createBitmap(481, 325, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until source.height) for (x in 0 until source.width) {
                fun sample(c: Int): Int {
                    val seed = (x * 313L + y * 281L + x * y * 113L + c * 193L)
                    return 90 + (seed * seed % 71 * 24 / 71).toInt() + 15 * c
                }
                source.setPixel(x, y, Color.rgb(sample(0), sample(1), sample(2)))
            }
            // Référence ONNX Runtime PC, avant encodage WebP, tolérance d'un niveau par canal.
            val points = listOf(
                0 to 0, 163 to 163, 164 to 163, 163 to 164, 164 to 164,
                480 to 324, 113 to 33, 327 to 211, 328 to 211,
            )
            val expected = mapOf(
                FENetModel.NANO to listOf(
                    0x5a7884, 0x667878, 0x5b7e78, 0x5f6b7e, 0x66758a, 0x6e6a82, 0x6c7584, 0x676f7d, 0x5b7784,
                ),
            )
            for ((model, colors) in expected) {
                val result = FENet.restore(context, model, source) {}
                try {
                    points.forEachIndexed { index, (x, y) ->
                        val pixel = result.getPixel(x, y)
                        for (shift in listOf(16, 8, 0)) {
                            val actual = (pixel ushr shift) and 255
                            val reference = (colors[index] ushr shift) and 255
                            assertTrue("$model ($x,$y) $actual au lieu de $reference",
                                kotlin.math.abs(actual - reference) <= 1)
                        }
                    }
                } finally {
                    result.recycle()
                }
            }
        } finally {
            source.recycle()
        }
    }

    @Test
    fun nanoPreservesOrientedDimensionsAcrossTiles() = runBlocking {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "fenet-").toFile()
        try {
            val source = File(dir, "source.jpg")
            val target = File(dir, "output.webp")
            val bitmap = Bitmap.createBitmap(150, 135, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.rgb(38, 163, 72))
            source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it)) }
            bitmap.recycle()
            ExifInterface(source.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            FENet.withRestoration(context, FENetModel.NANO, source, ImageQualityPolicy.standard, progress = {}) { _, base ->
                encodeEditedPhoto(base, target, ImageQualityPolicy.standard)
            }
            val result = checkNotNull(BitmapFactory.decodeFile(target.absolutePath))
            try {
                assertEquals(135, result.width)
                assertEquals(150, result.height)
                for ((x, y) in listOf(0 to 0, 79 to 79, 80 to 80, 134 to 149)) {
                    val pixel = result.getPixel(x, y)
                    assertTrue("Vert attendu en ($x, $y)", Color.green(pixel) > Color.red(pixel) + 60)
                }
            } finally {
                result.recycle()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun previewIsTheCenterOfTheActualOutputAndPrecedesCompletion() {
        val source = Bitmap.createBitmap(489, 495, Bitmap.Config.ARGB_8888)
        var progress = -1
        var first = -1
        val previews = mutableListOf<FENetPreview>()
        try {
            val pixels = IntArray(source.width * source.height) { i ->
                Color.rgb(i % 191, (i / source.width) % 211, i % 23)
            }
            source.setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
            val out = FENet.restore(context, FENetModel.NANO, source, onPreview = {
                first = progress
                previews += it
            }) { progress = it }
            try {
                val preview = previews.single()
                assertTrue(first in 0..50)
                assertEquals(100, progress)
                val x0 = if (preview.original.width == 164) 164 else 124
                val y0 = if (preview.original.height == 168) 168 else 124
                for (y in 0 until preview.original.height step 17) {
                    for (x in 0 until preview.original.width step 17) {
                        assertEquals(source.getPixel(x0+x, y0+y), preview.original.getPixel(x, y))
                        assertEquals(out.getPixel(x0+x, y0+y), preview.improved.getPixel(x, y))
                    }
                }
            } finally {
                out.recycle()
            }
        } finally {
            source.recycle()
            for (p in previews) {
                p.original.recycle()
                p.improved.recycle()
            }
        }
    }

    @Test
    fun earlyExitPreservesSharpImageAndCompletes() {
        // Sur une tuile où mean(alpha_core) < 0,02 (ici noire uniforme, alpha = 0,000),
        // le graphe ONNX If emprunte la branche Identity sans altérer les pixels.
        val source = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
        }
        try {
            val result = FENet.restore(context, FENetModel.NANO, source) {}
            try {
                assertEquals(240, result.width)
                assertEquals(240, result.height)
                for ((x, y) in listOf(0 to 0, 119 to 119, 120 to 120, 239 to 239)) {
                    assertEquals(Color.BLACK, result.getPixel(x, y))
                }
            } finally {
                result.recycle()
            }
        } finally {
            source.recycle()
        }
    }

    @Test
    fun migrationOnlyDeletesFormerModelFiles() {
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "migration-").toFile()
        try {
            val dir = File(root, "deblur").apply { mkdirs() }
            listOf("rt.onnx", "restormer.pth", "restormer.onnx", "rt.onnx.part", "photo.webp")
                .forEach { File(dir, it).writeText("test") }
            repeat(2) { removeLegacyPhotoModels(root) }
            assertEquals(listOf("photo.webp"), dir.list()?.toList())
        } finally {
            root.deleteRecursively()
        }
    }
}
