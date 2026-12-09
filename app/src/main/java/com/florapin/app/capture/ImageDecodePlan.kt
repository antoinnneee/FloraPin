package com.florapin.app.capture

import kotlin.math.roundToInt

internal data class ImageDimensions(val width: Int, val height: Int) {
    val edge: Int get() = maxOf(width, height)
    val pixels: Long get() = width.toLong() * height

    fun fitInside(maxEdge: Int): ImageDimensions {
        if (edge <= maxEdge) return this
        val ratio = maxEdge.toDouble() / edge
        return ImageDimensions(
            (width * ratio).roundToInt().coerceAtLeast(1),
            (height * ratio).roundToInt().coerceAtLeast(1),
        )
    }

    fun sampleSize(maxEdge: Int, pixelBudget: Long, needsOrientation: Boolean): Int {
        require(width > 0 && height > 0 && maxEdge > 0 && pixelBudget >= 2)
        var sample = 1
        while (edge / sample / 2 >= maxEdge) sample *= 2
        while (true) {
            // Arrondir au supérieur couvre les dimensions arrondies par le décodeur.
            val decoded = ImageDimensions(
                ((width.toLong() + sample - 1) / sample).toInt(),
                ((height.toLong() + sample - 1) / sample).toInt(),
            )
            val output = decoded.fitInside(maxEdge)
            val needsOutput = needsOrientation || output != decoded
            val peakPixels = decoded.pixels + if (needsOutput) output.pixels else 0
            if (peakPixels <= pixelBudget) return sample
            check(sample <= Int.MAX_VALUE / 2) { "Dimensions trop grandes" }
            sample *= 2
        }
    }
}
