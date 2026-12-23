package com.florapin.app.gallery

import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MissingPhotoDuplicatesTest {
    private val good = FlowerEntity(
        id = 1, imagePath = "readable", createdAt = 123456L, latitude = 44.1, longitude = 4.2,
        serverId = "good", ownerId = "me", syncState = SyncState.SYNCED.name,
    )
    private val missing = good.copy(id = 2, serverId = "missing", imagePath = "", remoteImageMissing = true)

    @Test
    fun onlyOffersTheMissingRow() {
        assertEquals(mapOf(2L to 1L), detected(good, missing))
    }

    @Test
    fun excludesUnknownOrPendingMediaAndNonExactMatches() {
        listOf(
            missing.copy(remoteImageMissing = false),
            missing.copy(mediaPendingDownload = true),
            missing.copy(imagePendingUpload = true),
            missing.copy(createdAt = good.createdAt + 1),
            missing.copy(latitude = 44.100001),
            missing.copy(latitude = null),
            missing.copy(ownerId = "other"),
            missing.copy(serverId = null),
            missing.copy(serverId = good.serverId),
            missing.copy(remoteThumbnailUrl = "https://example.test/preview"),
            missing.copy(deletedAt = 10),
            missing.copy(sharedAlbumCopy = true),
        ).forEach { assertTrue(detected(good, it).isEmpty()) }
    }

    @Test
    fun requiresAReadableUnambiguousMatchAndNoExtraPhotoOnTheMissingRow() {
        assertTrue(detected(good.copy(imagePath = "broken"), missing).isEmpty())
        assertTrue(detected(good, good.copy(id = 3, serverId = "other-good"), missing).isEmpty())
        assertTrue(missingPhotoDuplicates(listOf(good, missing), setOf(2)) { true }.isEmpty())
    }

    private fun detected(vararg flowers: FlowerEntity) =
        missingPhotoDuplicates(flowers.toList(), emptySet()) { it == "readable" }
}
