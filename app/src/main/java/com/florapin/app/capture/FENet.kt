package com.florapin.app.capture

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class FENetModel(val asset: String) {
    NANO("models/fenet/nano-v9.1.onnx"),
}

// Seuls les téléchargements de l'ancien éditeur et leurs fichiers temporaires sont concernés.
internal fun removeLegacyPhotoModels(noBackupDir: File) {
    val directory = File(noBackupDir, "deblur")
    if (!directory.isDirectory) return
    for (name in listOf("rt.onnx", "restormer.pth", "restormer.onnx")) {
        for (suffix in listOf("", ".part")) {
            val file = File(directory, name + suffix)
            if (file.isFile) file.delete()
        }
    }
    directory.delete() // Un répertoire non vide est préservé.
}

internal data class FENetPreview(val original: Bitmap, val improved: Bitmap)

internal object FENet {
    private const val MARGIN = 32
    private val lock = Mutex()

    suspend fun <T> withRestoration(
        context: Context,
        model: FENetModel,
        source: File,
        profile: ImageEncodingProfile,
        onPreview: ((FENetPreview) -> Unit)? = null,
        progress: (Int) -> Unit,
        use: suspend (Bitmap, Bitmap) -> T,
    ): T = withContext(Dispatchers.Default) {
        progress(0)
        val pixelBudget = pixelBudgetFor(context)
        val bitmap = decodePhoto(source, profile.maxEdge, pixelBudget)
        try {
            val output = lock.withLock {
                restore(context, model, bitmap, onPreview) {
                    ensureActive()
                    if (it > 0) progress(it)
                }
            }
            try {
                ensureActive()
                use(bitmap, output)
            } finally {
                output.recycle()
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** Réduit le budget mémoire sur les appareils contraints (`isLowRamDevice`). */
    private fun pixelBudgetFor(context: Context): Long {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val lowRam = activityManager?.isLowRamDevice == true
        val ceiling = if (lowRam) 12L * 1024 * 1024 else 32L * 1024 * 1024
        val heapBudget = Runtime.getRuntime().maxMemory() / 4 / 4L
        return minOf(ceiling, maxOf(4L * 1024 * 1024, heapBudget))
    }

    /** Le réseau reçoit des tuiles RVB NCHW de taille constante pour toute la photo. */
    internal fun restore(
        context: Context,
        model: FENetModel,
        source: Bitmap,
        onPreview: ((FENetPreview) -> Unit)? = null,
        progress: (Int) -> Unit,
    ): Bitmap {
        val env = OrtEnvironment.getEnvironment()
        val graph = context.assets.openFd(model.asset).use { asset ->
            asset.createInputStream().use {
                it.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length)
            }
        }
        val lowRam = context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
        val grid = FENetGrid(source.width, source.height, if (lowRam) 128 else 240)
        val width = grid.stepX + 2 * MARGIN
        val height = grid.stepY + 2 * MARGIN
        val destination = createBitmap(source.width, source.height)
        try {
            OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
                options.setInterOpNumThreads(1)
                env.createSession(graph, options).use { session ->
                    val shape = longArrayOf(1, 3, height.toLong(), width.toLong())
                    val input = buffer(width * height)
                    val output = buffer(width * height)
                    OnnxTensor.createTensor(env, input, shape).use { x ->
                        OnnxTensor.createTensor(env, output, shape).use { y ->
                            val inputs = mapOf("input" to x)
                            val outputs = mapOf("output" to y)
                            tiles(source, destination, grid, input, output, onPreview, progress) {
                                session.run(inputs, outputs).close()
                            }
                        }
                    }
                }
            }
            return destination
        } catch (error: Throwable) {
            destination.recycle()
            throw error
        }
    }

    private fun buffer(plane: Int) = ByteBuffer.allocateDirect(3 * plane * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    private fun tiles(
        source: Bitmap,
        destination: Bitmap,
        grid: FENetGrid,
        input: FloatBuffer,
        output: FloatBuffer,
        onPreview: ((FENetPreview) -> Unit)?,
        progress: (Int) -> Unit,
        infer: () -> Unit,
    ) {
        val stride = grid.stepX + 2 * MARGIN
        val rows = grid.stepY + 2 * MARGIN
        val plane = stride * rows
        val pixels = IntArray(plane)
        val rgb = FloatArray(3 * plane)
        val xs = IntArray(stride)
        val w = minOf(source.width, stride)
        val h = minOf(source.height, rows)
        for ((done, tile) in grid.order.withIndex()) {
            progress(100 * done / grid.order.size)
            val top = tile / grid.columns * grid.stepY
            val left = tile % grid.columns * grid.stepX
            val y0 = (top - MARGIN).coerceIn(0, source.height - h)
            val x0 = (left - MARGIN).coerceIn(0, source.width - w)
            source.getPixels(pixels, 0, stride, x0, y0, w, h)
            for (x in xs.indices) xs[x] = reflect(left + x - MARGIN, source.width) - x0
            for (y in 0 until rows) {
                val row = (reflect(top + y - MARGIN, source.height) - y0) * stride
                for (x in xs.indices) {
                    val color = pixels[row + xs[x]]
                    val i = y * stride + x
                    rgb[i] = ((color ushr 16) and 255) / 255f
                    rgb[plane + i] = ((color ushr 8) and 255) / 255f
                    rgb[2 * plane + i] = (color and 255) / 255f
                }
            }
            input.rewind()
            input.put(rgb)
            input.rewind()
            infer()
            output.rewind()
            output.get(rgb)
            val width = minOf(grid.stepX, source.width - left)
            val height = minOf(grid.stepY, source.height - top)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val i = (y + MARGIN) * stride + x + MARGIN
                    pixels[y * width + x] = (255 shl 24) or (channel(rgb[i]) shl 16) or
                        (channel(rgb[plane + i]) shl 8) or channel(rgb[2 * plane + i])
                }
            }
            destination.setPixels(pixels, 0, width, left, top, width, height)
            if (onPreview != null && done + 1 == grid.centerCount && grid.order.size >= 6) {
                // Copier uniquement la zone terminée. Le moteur continue à écrire dans destination.
                fun crop(bitmap: Bitmap) = Bitmap.createBitmap(
                    bitmap, grid.centerX, grid.centerY, grid.centerWidth, grid.centerHeight,
                )
                onPreview(FENetPreview(crop(source), crop(destination)))
            }
        }
        progress(100)
    }

    private fun reflect(index: Int, size: Int): Int {
        if (size == 1) return 0
        val period = 2 * (size - 1)
        val position = kotlin.math.abs(index) % period
        return minOf(position, period - position)
    }

    private fun channel(value: Float) = (value.coerceIn(0f, 1f) * 255f).roundToInt()
}
