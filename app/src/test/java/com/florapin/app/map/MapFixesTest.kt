package com.florapin.app.map

import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.crypto.MediaKeyRegistry
import com.florapin.app.network.dto.FlowerDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class MapFixesTest {

    @Test
    fun toFriendMarkers_decryptsE2eeFriendFlowerAndRegistersMediaKey() {
        MediaKeyRegistry.clear()
        val keyPair = CryptoEngine.generateIdentityKeyPair()
        val contentKey = CryptoEngine.generateAesKey()
        val gpsKey = CryptoEngine.generateAesKey()
        val imageUrl = "https://cdn.example/friend/e2ee.enc?sig=1"

        val encryptedPayload = CryptoEngine.encryptText(
            """{"species":"Orchis purpurea","notes":"Vue en forêt","tags":["orchidée"]}""",
            contentKey,
            CryptoEngine.AAD_FLOWER_META,
        )
        val encryptedGps = CryptoEngine.encryptText(
            """{"latitude":45.764,"longitude":4.8357,"accuracyM":6.5}""",
            gpsKey,
            CryptoEngine.AAD_FLOWER_GPS,
        )

        val dto = FlowerDto(
            id = "srv-friend-e2ee",
            ownerId = "friend-1",
            imageUrl = imageUrl,
            thumbnailUrl = "https://cdn.example/friend/e2ee-thumb.enc?sig=1",
            latitude = null,
            longitude = null,
            accuracyM = null,
            takenAt = "2026-12-20T10:00:00Z",
            notes = "",
            visibility = "friends",
            species = null,
            tags = emptyList(),
            encryptionVersion = 1,
            encryptedPayload = encryptedPayload,
            encryptedGps = encryptedGps,
            wrappedContentKey = CryptoEngine.wrapKey(contentKey, keyPair.publicKeyB64),
            wrappedGpsKey = CryptoEngine.wrapKey(gpsKey, keyPair.publicKeyB64),
            createdAt = "2026-12-20T10:00:00Z",
            updatedAt = "2026-12-20T10:00:00Z",
        )

        val markers = listOf(dto).toFriendMarkers(keyPair)

        assertEquals(1, markers.size)
        val marker = markers.single()
        assertEquals(45.764, marker.latitude, 0.0001)
        assertEquals(4.8357, marker.longitude, 0.0001)
        assertEquals("Orchis purpurea", marker.species)
        assertEquals("Vue en forêt", marker.notes)
        assertEquals(listOf("orchidée"), marker.tags)
        assertNotNull(MediaKeyRegistry.keyForUrl(imageUrl))
        MediaKeyRegistry.clear()
    }

    @Test
    fun toFriendMarkers_skipsE2eeFlowerWhenKeyPairMissing() {
        val dto = FlowerDto(
            id = "srv-friend-locked",
            ownerId = "friend-1",
            imageUrl = "https://cdn.example/friend/locked.enc",
            latitude = null,
            longitude = null,
            accuracyM = null,
            takenAt = "2026-12-20T10:00:00Z",
            notes = "",
            visibility = "friends",
            encryptionVersion = 1,
            encryptedPayload = "cipher",
            encryptedGps = "cipher",
            createdAt = "2026-12-20T10:00:00Z",
            updatedAt = "2026-12-20T10:00:00Z",
        )

        assertEquals(emptyList<FlowerMarker>(), listOf(dto).toFriendMarkers(null))
    }

    @Test
    fun photoIcon_ignoresPresignedQueryString() {
        val base = FlowerMarker(
            id = 1L,
            key = "friend-abc",
            latitude = 45.0,
            longitude = 4.0,
            navigable = false,
            thumbnailModel = "https://cdn.example/photo-sha.enc?X-Amz-Signature=111",
        )
        val renewed = base.copy(
            thumbnailModel = "https://cdn.example/photo-sha.enc?X-Amz-Signature=222",
        )
        val replaced = base.copy(
            thumbnailModel = "https://cdn.example/photo-sha-v2.enc?X-Amz-Signature=333",
        )

        assertEquals(base.photoIcon, renewed.photoIcon)
        assertNotEquals(base.photoIcon, replaced.photoIcon)
    }

    @Test
    fun styleImageCache_evictsLruAndRetainsOnlyActive() {
        val cache = StyleImageCache(maxEntries = 2)

        assertEquals(emptyList<String>(), cache.touch("a"))
        assertEquals(emptyList<String>(), cache.touch("b"))
        // Réutilise "a" : "b" devient le moins récemment utilisé.
        assertEquals(emptyList<String>(), cache.touch("a"))
        assertEquals(listOf("b"), cache.touch("c"))
        assertEquals(2, cache.size())

        assertEquals(listOf("a"), cache.retainOnly(setOf("c")))
        assertEquals(1, cache.size())
    }
}
