package com.florapin.app.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FENetGridTest {
    @Test
    fun tiledOnceWithContiguousPreview() {
        for (edge in listOf(128, 240)) {
            for ((width, height) in listOf(
                1 to 1, 1 to 3601, 239 to 240, 241 to 479, 480 to 321,
                481 to 481, 1920 to 1080, 4000 to 3000, 3000 to 4000,
            )) {
                val grid = FENetGrid(width, height, edge)
                for (s in listOf(grid.stepX, grid.stepY)) {
                    assertTrue(s in 4..edge)
                    assertEquals(0, s % 4)
                }
                assertEquals(grid.order.indices.toList(), grid.order.sorted())
                var area = 0
                var preview = 0
                for ((i, tile) in grid.order.withIndex()) {
                    val x = tile % grid.columns * grid.stepX
                    val y = tile / grid.columns * grid.stepY
                    val w = minOf(width - x, grid.stepX)
                    val h = minOf(height - y, grid.stepY)
                    area += w * h
                    if (i < grid.centerCount) {
                        assertTrue(x >= grid.centerX && x + w <= grid.centerX + grid.centerWidth)
                        assertTrue(y >= grid.centerY && y + h <= grid.centerY + grid.centerHeight)
                        preview += w * h
                    }
                }
                assertEquals(width * height, area)
                assertEquals(grid.centerWidth * grid.centerHeight, preview)
            }
        }
    }

    @Test
    fun twelveMegapixels() {
        val grid = FENetGrid(4000, 3000, 240)
        assertEquals(221, grid.order.size)
        assertEquals(1, grid.centerCount)
        assertEquals(236, grid.stepX)
        assertEquals(232, grid.stepY)
    }
}
