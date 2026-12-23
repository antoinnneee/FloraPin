package com.florapin.app.sync

import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.IdentityKeyPair
import com.florapin.app.data.AlbumRepository
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.applyTo
import com.florapin.app.data.toEntity
import com.florapin.app.network.api.AlbumsApi
import com.florapin.app.network.dto.AddFlowerToAlbumRequest
import com.florapin.app.network.dto.CreateAlbumRequest
import com.florapin.app.network.dto.SetAlbumCoverRequest
import com.florapin.app.network.dto.UpdateAlbumRequest
import retrofit2.HttpException

/**
 * Synchronisation des albums (NODE-102), offline-first comme [SyncEngine].
 * Déchiffre les fleurs E2EE v1 importées dans les albums collaboratifs.
 */
class AlbumSyncEngine(
    private val albums: AlbumRepository,
    private val flowers: FlowerRepository,
    private val albumsApi: AlbumsApi,
    /** Met en cache les images importées d'un album partagé (best-effort). */
    private val cacheRemoteImage: suspend (serverId: String, url: String) -> String? =
        { _, _ -> null },
    /** Compte courant : distingue mes albums de ceux des autres membres. */
    private val currentUserId: String? = null,
    private val identityKeyPairProvider: () -> IdentityKeyPair? = { null },
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun sync() {
        push()
        pull()
    }

    suspend fun push() {
        val myServerIds = flowers.allForBackup()
            .filterNot { it.sharedAlbumCopy }
            .mapNotNull { it.serverId }
            .toSet()
        for (album in albums.pendingSync()) {
            val serverId = album.serverId
            val mine = album.ownerId == null || album.ownerId == currentUserId
            try {
                when {
                    serverId == null && album.deletedAt == null -> {
                        val dto = albumsApi.create(
                            CreateAlbumRequest(
                                name = album.name,
                                clientId = album.clientId,
                                groupId = album.groupId,
                                permissionMode = album.groupId?.let { album.permissionMode },
                            ),
                        )
                        reconcileMembers(
                            dto.id,
                            albums.memberFlowerServerIds(album.id),
                            myServerIds,
                        )
                        if (!syncCover(dto.id, album.coverFlowerId)) continue
                        albums.markSynced(album.id, dto.id, now())
                    }
                    serverId != null && album.deletedAt != null -> {
                        if (mine) albumsApi.delete(serverId)
                        albums.hardDelete(album)
                    }
                    serverId != null -> {
                        if (mine) {
                            albumsApi.rename(serverId, UpdateAlbumRequest(album.name))
                        }
                        reconcileMembers(
                            serverId,
                            albums.memberFlowerServerIds(album.id),
                            myServerIds,
                        )
                        if (!syncCover(serverId, album.coverFlowerId)) continue
                        albums.markSynced(album.id, serverId, now())
                    }
                }
            } catch (e: HttpException) {
                when {
                    e.code() == 404 && serverId != null -> albums.hardDelete(album)
                    e.code() == 403 && serverId != null ->
                        albums.markSynced(album.id, serverId, now())
                }
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun syncCover(
        serverAlbumId: String,
        coverFlowerLocalId: Long?,
    ): Boolean {
        val coverServerId = coverFlowerLocalId?.let { flowers.getById(it)?.serverId }
        if (coverFlowerLocalId != null && coverServerId == null) return false
        albumsApi.setCover(serverAlbumId, SetAlbumCoverRequest(coverServerId))
        return true
    }

    private suspend fun reconcileMembers(
        serverAlbumId: String,
        desiredFlowerServerIds: List<String>,
        myServerIds: Set<String>,
    ) {
        val current = albumsApi.get(serverAlbumId).flowerIds.toSet()
        val desired = desiredFlowerServerIds.toSet()
        (desired - current).forEach {
            albumsApi.addFlower(serverAlbumId, AddFlowerToAlbumRequest(it))
        }
        ((current - desired) intersect myServerIds).forEach {
            albumsApi.removeFlower(serverAlbumId, it)
        }
    }

    suspend fun pull() {
        val keyPair = identityKeyPairProvider()
        val remote = albumsApi.list()
        for (dto in remote) {
            val existing = albums.findByServerId(dto.id)
                ?: dto.clientId?.let { albums.findByClientId(it) }
            val localId: Long
            when {
                existing == null -> {
                    localId = albums.insert(dto.toEntity())
                }
                existing.serverId == null -> {
                    albums.update(existing.copy(serverId = dto.id))
                    localId = existing.id
                }
                existing.syncState != com.florapin.app.data.SyncState.SYNCED.name -> {
                    continue
                }
                else -> {
                    albums.update(dto.applyTo(existing))
                    localId = existing.id
                }
            }
            dto.flowers.forEach { rawRemoteFlower ->
                val remoteFlower = FlowerCryptoMapper.decryptFlower(rawRemoteFlower, keyPair)
                    .copy(speciesExplicit = true)
                val localFlower = flowers.findByServerId(remoteFlower.id)
                when {
                    localFlower == null -> {
                        val insertedId = flowers.insert(
                            remoteFlower.toEntity().copy(
                                sharedAlbumCopy =
                                    currentUserId != null &&
                                        remoteFlower.ownerId != currentUserId,
                            ),
                        )
                        cacheSharedImage(insertedId, remoteFlower.id, remoteFlower.imageUrl)
                    }
                    localFlower.syncState == com.florapin.app.data.SyncState.SYNCED.name -> {
                        val path = resolveRemoteImage(
                            remoteFlower.id, remoteFlower.imageUrl, localFlower.remoteImageUrl,
                            localFlower.imagePath, localFlower.imagePendingUpload, cacheRemoteImage,
                        )
                        if (flowers.getById(localFlower.id) == localFlower) {
                            flowers.update(remoteFlower.applyTo(localFlower).copy(
                                imagePath = path ?: localFlower.imagePath,
                                remoteImageUrl = if (path == null && localFlower.imagePath.isNotEmpty()) {
                                    localFlower.remoteImageUrl
                                } else remoteFlower.imageUrl,
                            ))
                        }
                    }
                }
            }
            val memberLocalIds = dto.flowerIds.mapNotNull {
                flowers.findByServerId(it)?.id
            }
            albums.setMembers(localId, memberLocalIds)
            val coverLocalId = dto.coverFlowerId?.let {
                flowers.findByServerId(it)?.id
            }
            albums.setCoverFromSync(localId, coverLocalId)
        }

        val serverIds = remote.map { it.id }.toSet()
        albums.allActive()
            .filter { it.serverId != null && it.serverId !in serverIds }
            .forEach { albums.hardDelete(it) }
    }

    private suspend fun cacheSharedImage(
        localId: Long,
        serverId: String,
        remoteUrl: String,
    ) {
        val path = runCatching { cacheRemoteImage(serverId, remoteUrl) }
            .getOrNull()
            ?: return
        flowers.cacheImagePath(localId, path)
    }
}
