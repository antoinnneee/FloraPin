package com.florapin.app.capture

import kotlin.math.roundToInt

internal enum class PhotoStyle { RESTORE, NATURAL, VIVID }

internal data class PhotoSettings(
    val style: PhotoStyle = PhotoStyle.NATURAL,
    val intensity: Int = 100,
) {
    init { require(intensity in 0..100) }
}

/** Courbes partagées avec enhance.restore.render. Une estimation globale par photo. */
internal object PhotoTone {
    fun light(color: Int): Float =
        (.2126f * ((color ushr 16) and 255) + .7152f * ((color ushr 8) and 255) + .0722f * (color and 255)) / 255f

    fun lift(samples: FloatArray): Float {
        samples.sort()
        fun percentile(p: Double): Float {
            val position = samples.lastIndex * p
            val index = position.toInt()
            val next = samples[minOf(index + 1, samples.lastIndex)]
            return samples[index] + (next - samples[index]) * (position - index).toFloat()
        }
        return ((.4f - percentile(.5)) * 1.6f).coerceIn(0f, .48f) *
            ((.96f - percentile(.95)) / .24f).coerceIn(0f, 1f)
    }

    fun pixel(original: Int, restored: Int, settings: PhotoSettings, lift: Float): Int {
        if (settings.intensity == 0) return original
        if (settings.style == PhotoStyle.RESTORE && settings.intensity == 100) return restored
        val red = ((restored ushr 16) and 255) / 255f
        val green = ((restored ushr 8) and 255) / 255f
        val blue = (restored and 255) / 255f
        val y = light(restored)
        val max = maxOf(red, green, blue)
        val vivid = settings.style == PhotoStyle.VIVID
        val liftScale = if (settings.style == PhotoStyle.RESTORE) 0f else lift
        val contrast = if (vivid) .22f * (y - .45f) else 0f
        val scale = minOf(1f + (liftScale + contrast) * (1f - y), 1f / max.coerceAtLeast(1e-5f))
        val saturation = if (vivid) .16f * (1f - (max - minOf(red, green, blue))) * (1f - max) else 0f
        fun mix(channel: Float, shift: Int): Int {
            val start = (original ushr shift) and 255
            val end = ((channel + saturation * (channel - y)) * scale * 255f).coerceIn(0f, 255f)
            return (start + (end - start) * (settings.intensity / 100f)).roundToInt() shl shift
        }
        return (255 shl 24) or mix(red, 16) or mix(green, 8) or mix(blue, 0)
    }
}
