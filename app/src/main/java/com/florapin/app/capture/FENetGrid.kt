package com.florapin.app.capture

/** Répartit les pixels entre les tuiles en respectant le pas de quatre du diagnostic. */
internal class FENetGrid(width: Int, height: Int, private val maxStep: Int) {
    private fun ceilDiv(n: Int, d: Int) = (n + d - 1) / d
    private fun step(size: Int) = 4 * ceilDiv(size, 4 * ceilDiv(size, maxStep))

    val stepX = step(width)
    val stepY = step(height)
    val columns = ceilDiv(width, stepX)
    private val rows = ceilDiv(height, stepY)
    private val middleColumns = (columns - 1) / 2..columns / 2
    private val middleRows = (rows - 1) / 2..rows / 2
    val centerX = middleColumns.first * stepX
    val centerY = middleRows.first * stepY
    val centerWidth = minOf(width - centerX, middleColumns.count() * stepX)
    val centerHeight = minOf(height - centerY, middleRows.count() * stepY)
    val centerCount = middleRows.count() * middleColumns.count()

    // Calculer une fois le centre pour l’aperçu, puis compléter la photo ligne par ligne.
    val order = IntArray(columns * rows).also { result ->
        var first = 0
        var next = centerCount
        for (row in 0 until rows) for (col in 0 until columns) {
            val position = if (row in middleRows && col in middleColumns) first++ else next++
            result[position] = row * columns + col
        }
    }
}
