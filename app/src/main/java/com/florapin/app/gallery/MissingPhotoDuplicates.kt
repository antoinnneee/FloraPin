package com.florapin.app.gallery

import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.SyncState

/** Alerte locale, jamais une preuve d'identité ni une suppression automatique. */
internal fun missingPhotoDuplicates(
    flowers: List<FlowerEntity>,
    withExtraPhotos: Set<Long>,
    hasReadableImage: (String) -> Boolean,
): Map<Long, Long> {
    val groups = flowers.mapNotNull { flower ->
        val lat = flower.latitude ?: return@mapNotNull null
        val lon = flower.longitude ?: return@mapNotNull null
        val owner = flower.ownerId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        if (!lat.isFinite() || !lon.isFinite() || flower.createdAt <= 0 ||
            flower.serverId.isNullOrBlank() || flower.deletedAt != null || flower.sharedAlbumCopy ||
            flower.syncState != SyncState.SYNCED.name || flower.imagePendingUpload
        ) return@mapNotNull null
        CaptureKey(owner, flower.createdAt, lat, lon) to flower
    }.groupBy({ it.first }, { it.second })

    return buildMap {
        for (group in groups.values) {
            val missing = group.filter {
                it.remoteImageMissing && !it.mediaPendingDownload && it.imagePath.isBlank() &&
                    it.remoteThumbnailUrl.isNullOrBlank() && it.id !in withExtraPhotos
            }
            if (missing.isEmpty()) continue
            val readable = group.filter {
                !it.remoteImageMissing && it.imagePath.isNotBlank() && hasReadableImage(it.imagePath)
            }.singleOrNull() ?: continue
            for (flower in missing) {
                if (flower.serverId != readable.serverId) put(flower.id, readable.id)
            }
        }
    }
}

private data class CaptureKey(val owner: String, val date: Long, val latitude: Double, val longitude: Double)
