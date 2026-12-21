package com.florapin.app.detail

import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.toUpdateRequest
import com.florapin.app.data.withEnsuredGpsKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationEditorTest {

    @Test
    fun parseManualCoordinates_acceptsDotCommaAndPastedPair() {
        val dot = parseManualCoordinates("43.6047", "1.4442")
        assertNotNull(dot)
        assertEquals(43.6047, dot!!.latitude, 0.000001)
        assertEquals(1.4442, dot.longitude, 0.000001)

        val comma = parseManualCoordinates("43,6047", "1,4442")
        assertNotNull(comma)
        assertEquals(43.6047, comma!!.latitude, 0.000001)
        assertEquals(1.4442, comma.longitude, 0.000001)

        val pasted = parseManualCoordinates("43.6047, 1.4442", "")
        assertNotNull(pasted)
        assertEquals(43.6047, pasted!!.latitude, 0.000001)
        assertEquals(1.4442, pasted.longitude, 0.000001)
    }

    @Test
    fun parseManualCoordinates_rejectsInvalidOrIncompleteInputs() {
        assertNull(parseManualCoordinates("", ""))
        assertNull(parseManualCoordinates("43.6047", ""))
        assertNull(parseManualCoordinates("95.0", "1.4442"))
        assertNull(parseManualCoordinates("43.6047", "181.0"))
        assertNull(parseManualCoordinates("abc", "def"))
    }

    @Test
    fun toUpdateRequest_plaintextSendsCoordinatesOrClearGpsFlag() {
        val moved = FlowerEntity(
            imagePath = "",
            latitude = 43.6047,
            longitude = 1.4442,
            accuracyMeters = 5f,
            createdAt = 1L,
        ).toUpdateRequest(null)
        assertEquals(43.6047, moved.latitude)
        assertEquals(1.4442, moved.longitude)
        assertEquals(5.0, moved.accuracyM)
        assertNull(moved.clearGps)

        val cleared = FlowerEntity(
            imagePath = "",
            latitude = null,
            longitude = null,
            gpsKeyB64 = "",
            createdAt = 1L,
        ).toUpdateRequest(null)
        assertTrue(cleared.clearGps == true)
        assertNull(cleared.latitude)
        assertNull(cleared.longitude)

        val untouched = FlowerEntity(
            imagePath = "",
            latitude = null,
            longitude = null,
            gpsKeyB64 = null,
            createdAt = 1L,
        ).toUpdateRequest(null)
        assertNull(untouched.clearGps)
    }

    @Test
    fun e2ee_withEnsuredGpsKeyAndUpdateRequest_encryptAndClearExplicitly() {
        val kp = CryptoEngine.generateIdentityKeyPair()
        val contentKey = CryptoEngine.encodeBase64(CryptoEngine.generateAesKey())
        val base = FlowerEntity(
            imagePath = "",
            latitude = 43.6047,
            longitude = 1.4442,
            accuracyMeters = 0f,
            createdAt = 1L,
            encryptionVersion = 1,
            contentKeyB64 = contentKey,
            gpsKeyB64 = null,
        )
        val ensured = base.withEnsuredGpsKey()
        assertFalse(ensured.gpsKeyB64.isNullOrBlank())

        val req = ensured.toUpdateRequest(kp)
        assertNotNull(req.encryptedGps)
        assertNotNull(req.wrappedGpsKey)
        assertNull(req.clearGps)

        val clearedReq = ensured.copy(
            latitude = null,
            longitude = null,
            accuracyMeters = null,
            gpsKeyB64 = "",
        ).toUpdateRequest(kp)
        assertTrue(clearedReq.clearGps == true)
        assertNull(clearedReq.encryptedGps)
    }
}
