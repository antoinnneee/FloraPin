package com.florapin.app.map

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapPhotoWheelsTest {
    private val center = Offset(180f, 290f)

    @Test
    fun freeSpaceAllowsAllSmallGroupsAndUpToSixSlots() {
        for (size in 2..12) {
            val slots = wheelSlots(center, size, 360f, 600f, listOf(center))
            assertEquals(minOf(6, size), slots.size)
            for (slot in slots) {
                assertTrue(slots.none { it != slot && (slot - it).getDistance() < 52f })
            }
        }
    }

    @Test
    fun avoidsOtherMarkersAndExistingWheels() {
        val first = wheelSlots(center, 7, 360f, 600f, emptyList())
        val reduced = wheelSlots(center, 7, 360f, 600f, listOf(first.first()))
        assertTrue(reduced.size < first.size)
        assertTrue(reduced.none { (it - first.first()).getDistance() < 62f })
        assertTrue(wheelSlots(center, 7, 360f, 600f, first).isEmpty())
    }

    @Test
    fun noWheelAtAnEdgeOrUnderControls() {
        assertTrue(wheelSlots(Offset(12f, 320f), 7, 360f, 600f, emptyList()).isEmpty())
        assertTrue(wheelSlots(Offset(300f, 52f), 7, 360f, 600f, emptyList()).isEmpty())
    }
}
