package com.florapin.app.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import kotlin.math.roundToInt

internal object QuickSrNet {
    private const val MODEL_ASSET = "models/quicksrnetsmall/quicksrnetsmall.tflite"
    private const val INPUT_SIZE = 128
    private const val SCALE = 4
    private const val OUTPUT_SIZE = INPUT_SIZE * SCALE
    private const val TILE_BORDER = 8
    private const val TILE_STEP = INPUT_SIZE - 2 * TILE_BORDER
    private const val MAX_SOURCE_EDGE = 960
    private const val RGB_CHANNELS = 3

    suspend fun writeEnhancedPhoto(context: Context, source: File, target: File) =
        withContext(Dispatchers.Default) {
            val bitmap = decodeSource(source)
            try {
                val model = loadModel(context, MODEL_ASSET)
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
                val options = Interpreter.Options().setNumThreads(threads).setUseXNNPACK(true)
                Interpreter(model, options).use { interpreter ->
                    val enhanced = Bitmap.createBitmap(
                        bitmap.width * SCALE, bitmap.height * SCALE, Bitmap.Config.ARGB_8888,
                    )
                    try {
                        renderTiles(interpreter, bitmap, enhanced) { ensureActive() }
                        target.outputStream().buffered().use { output ->
                            check(enhanced.compress(Bitmap.CompressFormat.JPEG, 96, output)) {
                                "Encodage de la photo améliorée impossible"
                            }
                        }
                    } finally {
                        enhanced.recycle()
                    }
                }
            } finally {
                bitmap.recycle()
            }
        }

    private fun decodeSource(source: File): Bitmap {
        val bounds = readBounds(source)
        val dimensions = ImageDimensions(bounds.outWidth, bounds.outHeight)
        val orientation = readOrientation(source)
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = dimensions.sampleSize(
                MAX_SOURCE_EDGE, MAX_SOURCE_EDGE.toLong() * MAX_SOURCE_EDGE * 5,
                needsOrientation = !orientation.isIdentity,
            )
        }
        val bitmap = checkNotNull(BitmapFactory.decodeFile(source.absolutePath, options))
        try {
            val target = ImageDimensions(bitmap.width, bitmap.height).fitInside(MAX_SOURCE_EDGE)
            orientation.preScale(target.width.toFloat() / bitmap.width, target.height.toFloat() / bitmap.height)
            if (orientation.isIdentity) return bitmap
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, orientation, true)
                .also { if (it !== bitmap) bitmap.recycle() }
        } catch (error: Throwable) {
            bitmap.recycle()
            throw error
        }
    }

    private fun renderTiles(
        interpreter: Interpreter,
        source: Bitmap,
        target: Bitmap,
        checkCancellation: () -> Unit,
    ) {
        val input = rgbBuffer(INPUT_SIZE, INPUT_SIZE)
        val output = rgbBuffer(OUTPUT_SIZE, OUTPUT_SIZE)
        val outputFloats = output.asFloatBuffer()
        val sourcePixels = IntArray(source.width * source.height)
        val tilePixels = IntArray(TILE_STEP * SCALE * TILE_STEP * SCALE)
        source.getPixels(sourcePixels, 0, source.width, 0, 0, source.width, source.height)

        for (top in 0 until source.height step TILE_STEP) {
            for (left in 0 until source.width step TILE_STEP) {
                checkCancellation()
                fillInput(input, sourcePixels, source.width, source.height, left, top)
                output.rewind()
                interpreter.run(input, output)

                val width = minOf(TILE_STEP, source.width - left) * SCALE
                val height = minOf(TILE_STEP, source.height - top) * SCALE
                // Écarte les pixels calculés au bord de chaque tuile pour éviter les coutures.
                val crop = TILE_BORDER * SCALE
                for (y in 0 until height) {
                    outputFloats.position(((y + crop) * OUTPUT_SIZE + crop) * RGB_CHANNELS)
                    for (x in 0 until width) {
                        tilePixels[y * width + x] = readPixel(outputFloats)
                    }
                }
                target.setPixels(tilePixels, 0, width, left * SCALE, top * SCALE, width, height)
            }
        }
    }

    private fun fillInput(
        input: ByteBuffer,
        pixels: IntArray,
        width: Int,
        height: Int,
        left: Int,
        top: Int,
    ) {
        input.rewind()
        val floats = input.asFloatBuffer()
        for (y in 0 until INPUT_SIZE) {
            val row = (top + y - TILE_BORDER).coerceIn(0, height - 1) * width
            for (x in 0 until INPUT_SIZE) {
                val color = pixels[row + (left + x - TILE_BORDER).coerceIn(0, width - 1)]
                floats.put(((color shr 16) and 255) / 255f)
                floats.put(((color shr 8) and 255) / 255f)
                floats.put((color and 255) / 255f)
            }
        }
    }

    private fun loadModel(context: Context, asset: String): ByteBuffer {
        val weights = context.assets.open(asset).use { it.readBytes() }
        return ByteBuffer.allocateDirect(weights.size).order(ByteOrder.nativeOrder()).apply {
            put(weights)
            rewind()
        }
    }

    private fun rgbBuffer(width: Int, height: Int): ByteBuffer =
        ByteBuffer.allocateDirect(width * height * RGB_CHANNELS * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())

    private fun readPixel(rgb: FloatBuffer): Int {
        val red = channel(rgb.get())
        val green = channel(rgb.get())
        val blue = channel(rgb.get())
        return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
    }

    private fun channel(value: Float): Int = (value.coerceIn(0f, 1f) * 255f).roundToInt()
}
