package com.florapin.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationProviderTest {

    @Test
    fun isImmediateFresh_acceptsRecentAccurateFix() {
        assertTrue(LocationProvider.isImmediateFresh(ageMs = 5_000L, accuracyMeters = 12f))
        assertTrue(LocationProvider.isImmediateFresh(ageMs = 15_000L, accuracyMeters = 35f))
    }

    @Test
    fun isImmediateFresh_rejectsStaleOrInaccurateOrFutureFix() {
        assertFalse(LocationProvider.isImmediateFresh(ageMs = 15_001L, accuracyMeters = 10f))
        assertFalse(LocationProvider.isImmediateFresh(ageMs = 2_000L, accuracyMeters = 50f))
        assertFalse(LocationProvider.isImmediateFresh(ageMs = 2_000L, accuracyMeters = 0f))
        assertFalse(LocationProvider.isImmediateFresh(ageMs = -1_000L, accuracyMeters = 10f))
    }

    @Test
    fun isAcceptableFallback_acceptsUpToFiveMinutes() {
        assertTrue(LocationProvider.isAcceptableFallback(0L))
        assertTrue(LocationProvider.isAcceptableFallback(5 * 60_000L))
        assertFalse(LocationProvider.isAcceptableFallback(5 * 60_000L + 1L))
        assertFalse(LocationProvider.isAcceptableFallback(-1L))
    }

    @Test
    fun geoPoint_formatsCoordinatesAndAccuracy() {
        val point = GeoPoint(latitude = 44.15512, longitude = 4.05534, accuracyMeters = 6.4f)
        assertEquals("44.15512, 4.05534 (±6 m)", point.format())
    }
}
