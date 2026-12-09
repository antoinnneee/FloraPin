package com.florapin.app.sync

import com.florapin.app.capture.PhotoStorage
import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.IdentityKeyPair
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.SyncState
import com.florapin.app.data.applyTo
import com.florapin.app.data.registerLocalKeys
import com.florapin.app.data.toEncryptedPushItem
import com.florapin.app.data.toEntity
import com.florapin.app.data.toUpdateRequest
import com.florapin.app.network.api.FlowersApi
import com.florapin.app.network.api.SyncApi
import com.florapin.app.network.dto.SyncPushRequest
import java.io.File
import java.io.FileNotFoundException
import java.time.Instant
import retrofit2.HttpException

/**
 * Orchestration offline-first (NODE-44) : pousse les changements locaux, tire le
 * delta serveur, applique les suppressions, persiste le curseur de sync.
 *
 * Prend en charge le chiffrement de bout en bout (v1) quand [identityKeyPairProvider]
 * fournit la paire de clés E2EE déverrouillée.
 */
class SyncEngine(
    private val repository: FlowerRepository,
    private val syncApi: SyncApi,
    private val flowersApi: FlowersApi,
    /** Téléverse les variantes WebP finales d'une fleur (serverId). */
    private val uploadFlowerImage: suspend (serverId: String, file: File) -> Unit,
    private val lastSyncStore: LastSyncStore,
    private val cacheRemoteImage: suspend (serverId: String, url: String) -> String? =
        { _, _ -> null },
    private val autoShareFlower: suspend (serverId: String) -> Unit = {},
    private val now: () -> Long = { System.currentTimeMillis() },
    /** Sync des albums (NODE-102) ; optionnel pour rester rétrocompatible. */
    private val albumSync: AlbumSyncEngine? = null,
    /** Sync des photos additionnelles (NODE-107) ; optionnel. */
    private val photoSync: PhotoSyncEngine? = null,
    private val identityKeyPairProvider: () -> IdentityKeyPair? = { null },
    private val onSyncComplete: suspend () -> Unit = {},
) {
    suspend fun sync() {
        push()
        pull()
        // Les photos additionnelles se poussent après les fleurs (id serveur connu).
        photoSync?.push { localId -> repository.getById(localId)?.serverId }
        // Les albums se synchronisent après les fleurs : l'appartenance se
        // résout sur des fleurs déjà dotées de leur serverId.
        albumSync?.sync()
        runCatching { onSyncComplete() }
    }

    /** Envoie créations, mises à jour et suppressions locales en attente. */
    suspend fun push() {
        val keyPair = identityKeyPairProvider()
        retryPendingImageUploads()

        val pending = repository.pendingSync()
        val created = pending.filter { it.serverId == null && it.deletedAt == null }
        val updated = pending.filter { it.serverId != null && it.deletedAt == null }
        val deleted = pending.filter { it.serverId != null && it.deletedAt != null }

        if (created.isNotEmpty()) {
            // Découpe les lots de création (50 fleurs max par requête) pour
            // rester sous les limites JSON/timeout sur 4G lors d'une 1re sync.
            created.chunked(PUSH_CHUNK_SIZE).forEach { chunk ->
                val prepared = chunk.map { it.toEncryptedPushItem(keyPair) }
                val updatedByLocalId = prepared.associate { (item, entity) ->
                    entity.id to entity
                }
                // Persiste d'abord les clés générées localement dans Room avant le push.
                prepared.forEach { (_, entity) ->
                    if (entity.encryptionVersion == 1) {
                        repository.update(entity)
                    }
                }

                val results = syncApi.push(SyncPushRequest(prepared.map { it.first }))
                    .associateBy { it.localId }

                chunk.forEach { orig ->
                    val local = updatedByLocalId[orig.id] ?: orig
                    val result = results[local.id.toString()] ?: return@forEach
                    val serverUpdatedAt = runCatching { isoToMillis(result.flower.updatedAt) }
                        .getOrDefault(now())

                    repository.findByServerId(result.flower.id)?.let { duplicate ->
                        if (duplicate.id != local.id) purgeLocal(duplicate)
                    }
                    repository.markSynced(
                        local.id,
                        result.flower.id,
                        serverUpdatedAt,
                        local.updatedAt,
                    )
                    local.copy(serverId = result.flower.id).registerLocalKeys()

                    if (local.imagePath.isNotEmpty()) {
                        val uploadResult = runCatching {
                            uploadFlowerImage(result.flower.id, File(local.imagePath))
                        }
                        val error = uploadResult.exceptionOrNull()
                        if (error != null && !isPermanentMissingImageError(error)) {
                            repository.setImagePendingUpload(local.id, true)
                        }
                    }
                    runCatching { autoShareFlower(result.flower.id) }
                }
            }
        }

        updated.forEach { flower ->
            try {
                flower.registerLocalKeys()
                flowersApi.update(
                    flower.serverId!!,
                    flower.toUpdateRequest(keyPair),
                )
                repository.markSynced(flower.id, flower.serverId, now(), flower.updatedAt)
            } catch (e: Exception) {
                handlePushFailure(flower, e)
            }
        }

        deleted.forEach { flower ->
            try {
                val response = flowersApi.delete(flower.serverId!!)
                when {
                    response.isSuccessful -> purgeLocal(flower)
                    response.code() == 404 -> purgeLocal(flower)
                    else -> throw HttpException(response)
                }
            } catch (e: Exception) {
                if (e is HttpException && e.code() == 404) {
                    purgeLocal(flower)
                } else {
                    handlePushFailure(flower, e)
                }
            }
        }
    }

    /** Retente les uploads d'image marqués en souffrance (I9), best-effort. */
    private suspend fun retryPendingImageUploads() {
        repository.pendingImageUploads().forEach { flower ->
            val serverId = flower.serverId ?: return@forEach
            flower.registerLocalKeys()
            if (flower.imagePath.isEmpty()) {
                repository.setImagePendingUpload(flower.id, false)
                return@forEach
            }
            val result = runCatching {
                uploadFlowerImage(serverId, File(flower.imagePath))
            }
            val error = result.exceptionOrNull()
            if (error == null || isPermanentMissingImageError(error)) {
                repository.setImagePendingUpload(flower.id, false)
            }
        }
    }

    private fun isPermanentMissingImageError(error: Throwable): Boolean =
        error is MissingLocalImageException ||
            error is FileNotFoundException ||
            (error is HttpException && error.code() == 404)

    private suspend fun purgeLocal(flower: FlowerEntity) {
        photoSync?.purgeForFlower(flower.id)
        if (flower.imagePath.isNotEmpty()) {
            runCatching { PhotoStorage.deleteWithThumbnail(flower.imagePath) }
        }
        repository.hardDelete(flower)
    }

    private suspend fun handlePushFailure(
        flower: FlowerEntity,
        error: Exception,
    ) {
        if (error is HttpException && error.code() == 409) {
            repository.markSynced(flower.id, flower.serverId!!, now(), flower.updatedAt)
        } else {
            repository.markFailed(flower.id)
        }
    }

    /** Tire le delta depuis le dernier sync et applique maj + suppressions. */
    suspend fun pull() {
        val keyPair = identityKeyPairProvider()
        val response = syncApi.pull(lastSyncStore.get())
        response.flowers.forEach { rawDto ->
            val dto = FlowerCryptoMapper.decryptFlower(rawDto, keyPair)
            val existing = repository.findByServerId(dto.id)
            if (existing != null) {
                existing.registerLocalKeys()
                if (existing.syncState != SyncState.SYNCED.name) return@forEach
                repository.update(dto.applyTo(existing))
                cacheRemoteImageIfMissing(existing.id, dto.id, existing.imagePath, dto.imageUrl)
                photoSync?.reconcile(existing.id, dto.photos)
                return@forEach
            }

            val twin = repository.findLocalTwin(isoToMillis(dto.takenAt))
            if (twin != null) {
                if (twin.serverId != null && twin.serverId != dto.id) {
                    runCatching { flowersApi.delete(dto.id) }
                }
                return@forEach
            }

            val localId = repository.insert(dto.toEntity())
            cacheRemoteImageIfMissing(localId, dto.id, imagePath = "", dto.imageUrl)
            photoSync?.reconcile(localId, dto.photos)
        }
        response.deletedIds.forEach { serverId ->
            repository.softDeleteByServerId(serverId, now())
        }
        lastSyncStore.set(response.serverTime)
    }

    private suspend fun cacheRemoteImageIfMissing(
        localId: Long,
        serverId: String,
        imagePath: String,
        remoteUrl: String?,
    ) {
        if (imagePath.isNotEmpty() || remoteUrl.isNullOrEmpty()) return
        val path = cacheRemoteImage(serverId, remoteUrl) ?: return
        repository.cacheImagePath(localId, path)
    }

    private fun isoToMillis(iso: String): Long = Instant.parse(iso).toEpochMilli()

    private companion object {
        const val PUSH_CHUNK_SIZE = 50
    }
}
