package com.florapin.app.sync

import com.florapin.app.capture.PhotoStorage
import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.IdentityKeyPair
import com.florapin.app.crypto.MediaKeyRegistry
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.SyncState
import com.florapin.app.data.applyTo
import com.florapin.app.data.registerLocalKeys
import com.florapin.app.data.toEncryptedPushItem
import com.florapin.app.data.toEntity
import com.florapin.app.data.toUpdateRequest
import com.florapin.app.data.withEnsuredGpsKey
import com.florapin.app.network.api.FlowersApi
import com.florapin.app.network.api.SyncApi
import com.florapin.app.network.dto.FlowerDto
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
    private val cacheRemoteImageResult: (suspend (serverId: String, url: String) -> ImageCacheResult)? =
        null,
    private val autoShareFlower: suspend (serverId: String) -> Unit = {},
    private val now: () -> Long = { System.currentTimeMillis() },
    /** Sync des albums (NODE-102) ; optionnel pour rester rétrocompatible. */
    private val albumSync: AlbumSyncEngine? = null,
    /** Sync des photos additionnelles (NODE-107) ; optionnel. */
    private val photoSync: PhotoSyncEngine? = null,
    private val identityKeyPairProvider: () -> IdentityKeyPair? = { null },
    private val onSyncComplete: suspend () -> Unit = {},
    private val deleteUnusedFile: suspend (String) -> Unit = { path ->
        runCatching { PhotoStorage.deleteWithThumbnail(path) }
    },
) {
    suspend fun sync(onProgress: (Int, Int) -> Unit = { _, _ -> }) {
        push()
        pull(onProgress)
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
                // Persiste d'abord les clés générées localement dans Room avant le push.
                prepared.forEach { (_, entity) ->
                    if (entity.encryptionVersion == 1) {
                        repository.update(entity)
                    }
                }

                val results = pushChunkWithFallback(prepared)

                prepared.forEach { (item, local) ->
                    val result = results[item.localId] ?: return@forEach
                    val serverUpdatedAt = runCatching { isoToMillis(result.flower.updatedAt) }
                        .getOrDefault(now())

                    val duplicate = repository.findByServerId(result.flower.id)
                    val legacyCollision = item.localId.all(Char::isDigit) &&
                        isoToMillis(result.flower.takenAt) != local.createdAt
                    // Ne jamais purger la ligne qui détenait déjà cet identifiant ni
                    // bloquer le reste de la synchronisation sur un conflit isolé.
                    if (legacyCollision) {
                        repository.update(
                            local.copy(
                                clientId = java.util.UUID.randomUUID().toString(),
                                syncState = SyncState.FAILED.name,
                            ),
                        )
                        return@forEach
                    }
                    if (duplicate != null && duplicate.id != local.id) {
                        repository.markFailed(local.id)
                        return@forEach
                    }
                    if (result.deleted) {
                        purgeLocal(local)
                        return@forEach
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

        updated.forEach { rawFlower ->
            try {
                val flower = rawFlower.withEnsuredGpsKey()
                if (flower.gpsKeyB64 != rawFlower.gpsKeyB64) {
                    repository.update(flower)
                }
                flower.registerLocalKeys()
                flowersApi.update(
                    flower.serverId!!,
                    flower.toUpdateRequest(keyPair),
                )
                repository.markSynced(flower.id, flower.serverId, now(), flower.updatedAt)
            } catch (e: Exception) {
                handlePushFailure(rawFlower, e)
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

    private suspend fun pushChunkWithFallback(
        prepared: List<Pair<com.florapin.app.network.dto.PushItem, FlowerEntity>>,
    ): Map<String, com.florapin.app.network.dto.SyncPushItemResult> {
        return try {
            syncApi.push(SyncPushRequest(prepared.map { it.first }))
                .associateBy { it.localId }
        } catch (e: HttpException) {
            if (e.code() != 409) throw e
            if (prepared.size == 1) {
                repository.markFailed(prepared.single().second.id)
                return emptyMap()
            }
            val collected = LinkedHashMap<String, com.florapin.app.network.dto.SyncPushItemResult>()
            prepared.forEach { (item, local) ->
                try {
                    syncApi.push(SyncPushRequest(listOf(item))).forEach { result ->
                        collected[result.localId] = result
                    }
                } catch (itemError: HttpException) {
                    if (itemError.code() == 409) {
                        repository.markFailed(local.id)
                    } else {
                        throw itemError
                    }
                }
            }
            collected
        }
    }

    private suspend fun purgeLocal(flower: FlowerEntity) {
        photoSync?.purgeForFlower(flower.id)
        repository.hardDelete(flower)
        if (flower.imagePath.isNotEmpty()) {
            deleteUnusedFile(flower.imagePath)
        }
    }

    private suspend fun applyRemoteDelete(serverId: String) {
        val existing = repository.findByServerId(serverId)
        existing?.let { photoSync?.purgeForFlower(it.id) }
        repository.softDeleteByServerId(serverId, now())
        if (existing != null && existing.imagePath.isNotEmpty()) {
            deleteUnusedFile(existing.imagePath)
        }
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
    suspend fun pull(onProgress: (Int, Int) -> Unit = { _, _ -> }) {
        val keyPair = identityKeyPairProvider()
        val response = syncApi.pull(lastSyncStore.get())
        val pending = repository.pendingSync().filter { it.serverId == null }.associateBy { it.clientId }
        val received = response.flowers.mapTo(mutableSetOf()) { it.id }
        val retries = repository.pendingDownloads().filterNot { it in received || it in response.deletedIds }
        val total = response.flowers.size + retries.size
        response.flowers.forEachIndexed { index, rawDto ->
            onProgress(index, total)
            // Seule une clé de création identique permet de reconnaître une réponse perdue.
            val local = rawDto.clientId?.let(pending::get)
            if (local != null && local.createdAt == isoToMillis(rawDto.takenAt)) return@forEachIndexed
            mergeRemote(rawDto, keyPair)
        }
        response.deletedIds.forEach { serverId ->
            applyRemoteDelete(serverId)
        }
        lastSyncStore.set(response.serverTime)

        // La fiche propriétaire fournit de nouvelles URL même si le delta est vide.
        retries.forEachIndexed { index, id ->
            onProgress(response.flowers.size + index, total)
            val fresh = try {
                flowersApi.get(id)
            } catch (_: java.io.IOException) {
                return@forEachIndexed
            } catch (e: HttpException) {
                when (e.code()) {
                    404 -> applyRemoteDelete(id)
                    403 -> repository.setMediaPendingDownload(id, false)
                }
                return@forEachIndexed
            }
            mergeRemote(fresh, keyPair)
        }
        onProgress(total, total)
    }

    private suspend fun mergeRemote(raw: FlowerDto, keyPair: IdentityKeyPair?) {
        val existing = repository.findByServerId(raw.id)
        if (existing != null && existing.syncState != SyncState.SYNCED.name) return
        existing?.registerLocalKeys()
        val dto = FlowerCryptoMapper.decryptFlower(raw, keyPair).copy(speciesExplicit = true)
        val previousPath = existing?.imagePath.orEmpty()
        val missingE2eeKey = dto.encryptionVersion == 1 &&
            MediaKeyRegistry.contentKeyForFlower(dto.id) == null
        val imageResult = if (missingE2eeKey && dto.imageUrl.isNotBlank()) {
            ImageCacheResult.PermanentlyUnavailable
        } else {
            val cache: suspend (String, String) -> ImageCacheResult =
                cacheRemoteImageResult ?: { id, url ->
                    cacheRemoteImage(id, url)?.let(ImageCacheResult::Cached)
                        ?: ImageCacheResult.TransientFailure
                }
            resolveRemoteImageResult(
                dto.id,
                dto.imageUrl,
                existing?.remoteImageUrl,
                previousPath,
                existing?.imagePendingUpload == true,
                cache,
            )
        }
        val path = (imageResult as? ImageCacheResult.Cached)?.path
        val mediaPending = imageResult is ImageCacheResult.TransientFailure
        // Le téléchargement peut être long. Garder toute modification locale concurrente.
        if (existing != null && repository.getById(existing.id) != existing) return
        val merged = (existing?.let { dto.applyTo(it) } ?: dto.toEntity()).copy(
            imagePath = path ?: previousPath,
            remoteImageUrl = if (mediaPending && previousPath.isNotEmpty()) existing?.remoteImageUrl else dto.imageUrl,
            mediaPendingDownload = mediaPending,
            remoteImageMissing = imageResult is ImageCacheResult.RemoteObjectMissing &&
                previousPath.isBlank() && dto.photos.none { !it.isCover },
        )
        val localId = if (existing == null) {
            repository.insert(merged)
        } else {
            repository.update(merged)
            if (path != null && previousPath.isNotEmpty() && path != previousPath) {
                deleteUnusedFile(previousPath)
            }
            existing.id
        }
        if (
            photoSync?.reconcile(localId, dto.photos, skipDownloads = missingE2eeKey) == false &&
            !merged.mediaPendingDownload
        ) {
            repository.getById(localId)?.let { repository.update(it.copy(mediaPendingDownload = true)) }
        }
    }

    private fun isoToMillis(iso: String): Long = Instant.parse(iso).toEpochMilli()

    private companion object {
        const val PUSH_CHUNK_SIZE = 50
    }
}
