package com.florapin.app.capture

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** Durée de vie limitée à withRestoration, y compris si l’utilisateur change de rendu. */
internal class PhotoRendition(private val original: Bitmap, private val base: Bitmap) {
    private val width = base.width
    private val height = base.height
    val dimensions = ImageDimensions(width, height)
    private val lift by lazy {
        val samples = FloatArray(((width + 3) / 4) * ((height + 3) / 4))
        val row = IntArray(width)
        var sample = 0
        for (y in 0 until height step 4) {
            base.getPixels(row, 0, width, 0, y, width, 1)
            for (x in row.indices step 4) samples[sample++] = PhotoTone.light(row[x])
        }
        PhotoTone.lift(samples)
    }

    suspend fun encode(
        settings: PhotoSettings,
        file: File,
        profile: ImageEncodingProfile,
    ): CompressedImageVariants {
        require(settings.intensity > 0)
        val amount = if (settings.style == PhotoStyle.RESTORE) 0f else lift
        if (settings.intensity == 100 && amount == 0f && settings.style != PhotoStyle.VIVID) {
            return encodeEditedPhoto(base, file, profile)
        }
        val stripe = minOf(height, 32)
        val pixels = IntArray(width * stripe)
        val old = IntArray(width * stripe)
        val result = createBitmap(width, height)
        try {
            for (top in 0 until height step stripe) {
                coroutineContext.ensureActive()
                val h = minOf(stripe, height - top)
                base.getPixels(pixels, 0, width, 0, top, width, h)
                if (settings.intensity < 100) original.getPixels(old, 0, width, 0, top, width, h)
                for (i in 0 until width * h) {
                    pixels[i] = PhotoTone.pixel(old[i], pixels[i], settings, amount)
                }
                result.setPixels(pixels, 0, width, 0, top, width, h)
            }
            coroutineContext.ensureActive()
            return encodeEditedPhoto(result, file, profile)
        } finally {
            result.recycle()
        }
    }
}
