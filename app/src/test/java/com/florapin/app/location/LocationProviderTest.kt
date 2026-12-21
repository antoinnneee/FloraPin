package com.florapin.app.location

import com.florapin.app.capture.isFreshPrefetchedFix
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
    fun locationAgeMs_prefersMonotonicElapsedRealtimeNanos() {
        val age = LocationProvider.locationAgeMs(
            elapsedRealtimeNanos = 100_000_000_000L,
            nowElapsedNanos = 108_500_000_000L,
            locationTimeMs = 1_000L,
            nowMs = 999_999_999L,
        )
        assertEquals(8_500L, age)
    }

    @Test
    fun locationAgeMs_fallsBackToWallClockWhenMonotonicUnavailable() {
        val age = LocationProvider.locationAgeMs(
            elapsedRealtimeNanos = 0L,
            nowElapsedNanos = 108_500_000_000L,
            locationTimeMs = 10_000L,
            nowMs = 14_200L,
        )
        assertEquals(4_200L, age)
    }

    @Test
    fun isValidCoordinate_rejectsOutOfBoundsAndNaN() {
        assertTrue(LocationProvider.isValidCoordinate(43.6047, 1.4442))
        assertFalse(LocationProvider.isValidCoordinate(91.0, 1.4442))
        assertFalse(LocationProvider.isValidCoordinate(43.6047, -181.0))
        assertFalse(LocationProvider.isValidCoordinate(Double.NaN, 1.4442))
        assertFalse(LocationProvider.isValidCoordinate(43.6047, Double.POSITIVE_INFINITY))
    }

    @Test
    fun isFreshPrefetchedFix_expiresAfterMaxAge() {
        assertTrue(isFreshPrefetchedFix(fixedAtElapsedMs = 10_000L, nowElapsedMs = 20_000L))
        assertTrue(isFreshPrefetchedFix(fixedAtElapsedMs = 10_000L, nowElapsedMs = 25_000L))
        assertFalse(isFreshPrefetchedFix(fixedAtElapsedMs = 10_000L, nowElapsedMs = 25_001L))
        assertFalse(isFreshPrefetchedFix(fixedAtElapsedMs = null, nowElapsedMs = 20_000L))
        assertFalse(isFreshPrefetchedFix(fixedAtElapsedMs = 30_000L, nowElapsedMs = 20_000L))
    }

    @Test
    fun geoPoint_formatsCoordinatesAndAccuracy() {
        val point = GeoPoint(latitude = 44.15512, longitude = 4.05534, accuracyMeters = 6.4f)
        assertEquals("44.15512, 4.05534 (±6 m)", point.format())
    }
}
