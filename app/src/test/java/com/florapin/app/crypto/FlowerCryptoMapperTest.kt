package com.florapin.app.crypto

import com.florapin.app.network.dto.FlowerCommentDto
import com.florapin.app.network.dto.FlowerDto
import com.florapin.app.network.dto.PhotoDto
import com.florapin.app.network.dto.SpeciesProposalDto
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FlowerCryptoMapperTest {

    @After
    fun tearDown() {
        MediaKeyRegistry.clear()
    }

    @Test
    fun decryptFlower_v1_unwrapsMetaGpsAndRegistersMediaUrls() {
        val kp = CryptoEngine.generateIdentityKeyPair()
        val contentKey = CryptoEngine.generateAesKey()
        val gpsKey = CryptoEngine.generateAesKey()

        val raw = FlowerDto(
            id = "flower-1",
            ownerId = "user-1",
            imageUrl = "https://cdn.test/photos/f1.enc?sig=old",
            thumbnailUrl = "https://cdn.test/photos/f1-thumb.enc?sig=old",
            latitude = null,
            longitude = null,
            accuracyM = null,
            takenAt = "2026-08-01T10:00:00Z",
            notes = "",
            visibility = "friends",
            species = null,
            tags = emptyList(),
            photos = listOf(
                PhotoDto(
                    id = "p-1",
                    url = "https://cdn.test/photos/p1.enc?sig=old",
                    thumbnailUrl = "https://cdn.test/photos/p1-thumb.enc?sig=old",
                    position = 0,
                    isCover = false,
                ),
            ),
            createdAt = "2026-08-01T10:00:00Z",
            updatedAt = "2026-08-01T10:00:00Z",
            encryptionVersion = 1,
            encryptedPayload = FlowerCryptoMapper.encryptMeta("Au bord du chemin", "Coquelicot", listOf("rouge"), contentKey),
            encryptedGps = FlowerCryptoMapper.encryptGps(48.8566, 2.3522, 12.0, gpsKey),
            wrappedContentKey = CryptoEngine.wrapKey(contentKey, kp.publicKeyB64),
            wrappedGpsKey = CryptoEngine.wrapKey(gpsKey, kp.publicKeyB64),
        )

        val decrypted = FlowerCryptoMapper.decryptFlower(raw, kp)
        assertEquals("Au bord du chemin", decrypted.notes)
        assertEquals("Coquelicot", decrypted.species)
        assertEquals(listOf("rouge"), decrypted.tags)
        assertEquals(48.8566, decrypted.latitude!!, 0.0001)
        assertEquals(2.3522, decrypted.longitude!!, 0.0001)
        assertEquals(12.0, decrypted.accuracyM!!, 0.01)

        // Même avec une nouvelle signature SigV4, la clé média reste retrouvée par chemin.
        val lookedUp = MediaKeyRegistry.keyForUrl("https://cdn.test/photos/p1.enc?sig=new")
        assertNotNull(lookedUp)
        assertArrayEquals(contentKey, lookedUp)
        assertNull(MediaKeyRegistry.keyForUrl("https://cdn.test/photos/other.enc"))
    }

    @Test
    fun decryptCommentAndProposal_v1_roundTripAndMentions() {
        val key = CryptoEngine.generateAesKey()
        val u1 = "11111111-1111-1111-1111-111111111111"
        val bodyText = "Bravo @[$u1] pour cette photo !"
        assertEquals(listOf(u1), FlowerCryptoMapper.extractMentionUserIds(bodyText))

        val encComment = FlowerCommentDto(
            id = "c-1",
            flowerId = "f-1",
            authoredBy = "u-2",
            body = "",
            createdAt = "2026-08-01T10:05:00Z",
            encryptionVersion = 1,
            encryptedBody = FlowerCryptoMapper.encryptComment(bodyText, key),
        )
        val decComment = FlowerCryptoMapper.decryptComment(encComment, key)
        assertEquals(bodyText, decComment.body)

        val encProposal = SpeciesProposalDto(
            id = "prop-1",
            flowerId = "f-1",
            proposedBy = "u-2",
            species = "",
            status = "pending",
            createdAt = "2026-08-01T10:06:00Z",
            encryptionVersion = 1,
            encryptedSpecies = FlowerCryptoMapper.encryptProposal("Papaver rhoeas", key),
        )
        val decProposal = FlowerCryptoMapper.decryptProposal(encProposal, key)
        assertEquals("Papaver rhoeas", decProposal.species)
    }
}
