package com.florapin.app.sync

import com.florapin.app.capture.PhotoStorage
import com.florapin.app.data.PhotoRepository
import com.florapin.app.data.SyncState
import com.florapin.app.data.applyTo
import com.florapin.app.data.toEntity
import com.florapin.app.network.api.PhotosApi
import com.florapin.app.network.dto.PhotoDto
import java.io.File
import java.io.FileNotFoundException
import retrofit2.HttpException

/**
 * Synchronisation des photos additionnelles (NODE-107), offline-first.
 * Push : envoie les photos capturées localement (upload présigné) et propage
 * les suppressions. Pull : réconcilie depuis les photos d'une fleur déjà tirée
 * (FlowerDto.photos), en ignorant la couverture (déjà portée par la fleur).
 */
class PhotoSyncEngine(
    private val photos: PhotoRepository,
    private val photosApi: PhotosApi,
    /** Téléverse les variantes WebP finales d'une photo (multipart). */
    private val uploadPhotoImage:
        suspend (flowerServerId: String, photoServerId: String, file: File) -> Unit,
    /**
     * Met en cache localement l'image d'une photo distante (clé = serverId, URL
     * présignée) ; retourne le chemin local ou null. Par défaut no-op
     * (tests/compat). Évite que l'affichage dépende de l'expiration des URLs.
     */
    private val cacheRemoteImage: suspend (photoServerId: String, url: String) -> String? =
        { _, _ -> null },
    private val cacheRemoteImageResult: (suspend (photoServerId: String, url: String) -> ImageCacheResult)? =
        null,
    private val deleteUnusedFile: suspend (String) -> Unit = { path ->
        runCatching { PhotoStorage.deleteWithThumbnail(path) }
    },
) {
    /**
     * Pousse les photos locales en attente, pour les fleurs déjà synchronisées
     * (dont l'id serveur est connu). [flowerServerIdOf] résout l'id serveur d'une
     * fleur locale (null si pas encore synchronisée).
     */
    suspend fun push(flowerServerIdOf: suspend (Long) -> String?) {
        // Retente d'abord les uploads d'image restés en souffrance (I9).
        retryPendingImageUploads(flowerServerIdOf)

        for (photo in photos.pendingSync()) {
            val flowerServerId = flowerServerIdOf(photo.flowerLocalId) ?: continue
            // Chaque photo est isolée (I10) : un échec permanent (404…) sur
            // l'une ne bloque pas la sync des autres ni ne la fait rejouer
            // indéfiniment par le worker.
            try {
                when {
                    photo.serverId == null && photo.deletedAt == null -> {
                        val res = photosApi.add(flowerServerId)
                        // markSynced d'abord : le serverId est persisté même si
                        // l'upload échoue (évite une re-création en doublon).
                        photos.markSynced(photo.id, res.photo.id)
                        if (photo.imagePath.isNotEmpty()) {
                            val uploadResult = runCatching {
                                uploadPhotoImage(
                                    flowerServerId,
                                    res.photo.id,
                                    File(photo.imagePath),
                                )
                            }
                            val error = uploadResult.exceptionOrNull()
                            // Échec transitoire après markSynced : marqué pour
                            // retenter au prochain sync ; si le fichier local
                            // n'existe plus, inutile de le garder en attente.
                            if (error != null && !isPermanentMissingImageError(error)) {
                                photos.setImagePendingUpload(photo.id, true)
                            }
                        }
                    }
                    photo.serverId != null && photo.deletedAt != null -> {
                        runCatching { photosApi.remove(flowerServerId, photo.serverId) }
                        photos.hardDelete(photo.id)
                    }
                }
            } catch (e: Exception) {
                if (e is HttpException && e.code() == 404) {
                    // La fleur n'existe plus côté serveur : la photo ne pourra
                    // jamais être poussée, on la purge localement.
                    if (photo.imagePath.isNotEmpty()) {
                        runCatching { PhotoStorage.deleteWithThumbnail(photo.imagePath) }
                    }
                    photos.hardDelete(photo.id)
                }
                // Sinon (réseau, 5xx…) : la photo reste PENDING et sera
                // retentée au prochain sync.
            }
        }
    }

    /** Retente les uploads d'image marqués en souffrance (I9), best-effort. */
    private suspend fun retryPendingImageUploads(
        flowerServerIdOf: suspend (Long) -> String?,
    ) {
        for (photo in photos.pendingImageUploads()) {
            val photoServerId = photo.serverId ?: continue
            val flowerServerId = flowerServerIdOf(photo.flowerLocalId) ?: continue
            if (photo.imagePath.isEmpty()) {
                photos.setImagePendingUpload(photo.id, false)
                continue
            }
            val result = runCatching {
                uploadPhotoImage(flowerServerId, photoServerId, File(photo.imagePath))
            }
            val error = result.exceptionOrNull()
            if (error == null || isPermanentMissingImageError(error)) {
                photos.setImagePendingUpload(photo.id, false)
            }
        }
    }

    private fun isPermanentMissingImageError(error: Throwable): Boolean =
        error is MissingLocalImageException ||
            error is FileNotFoundException ||
            (error is HttpException && error.code() == 404)

    /**
     * Purge locale des photos d'une fleur supprimée (lignes ET fichiers), une
     * fois la suppression de la fleur propagée au serveur (C3) : le serveur a
     * déjà supprimé ses photos en cascade.
     */
    suspend fun purgeForFlower(flowerLocalId: Long) {
        photos.allForFlower(flowerLocalId).forEach { photo ->
            photos.hardDelete(photo.id)
            if (photo.imagePath.isNotEmpty()) {
                deleteUnusedFile(photo.imagePath)
            }
        }
    }

    /**
     * Réconcilie les photos locales d'une fleur depuis l'état serveur. Ignore la
     * couverture (représentée par l'image principale de la fleur) et ne touche
     * pas aux photos locales encore en attente (PENDING).
     */
    suspend fun reconcile(
        flowerLocalId: Long,
        remote: List<PhotoDto>,
        skipDownloads: Boolean = false,
    ): Boolean {
        var complete = true
        val cache: suspend (String, String) -> ImageCacheResult =
            cacheRemoteImageResult ?: { id, url ->
                cacheRemoteImage(id, url)?.let(ImageCacheResult::Cached)
                    ?: ImageCacheResult.TransientFailure
            }
        val additional = remote.filter { !it.isCover }
        for (dto in additional) {
            val existing = photos.findByServerId(dto.id)
            if (existing != null && existing.syncState != SyncState.SYNCED.name) continue
            val previousPath = existing?.imagePath.orEmpty()
            val imageResult = if (skipDownloads && dto.url.isNotBlank()) {
                ImageCacheResult.PermanentlyUnavailable
            } else {
                resolveRemoteImageResult(
                    dto.id,
                    dto.url,
                    existing?.remoteUrl,
                    previousPath,
                    existing?.imagePendingUpload == true,
                    cache,
                )
            }
            val path = (imageResult as? ImageCacheResult.Cached)?.path
            val mediaPending = imageResult is ImageCacheResult.TransientFailure
            if (mediaPending) complete = false
            val merged = (existing?.let { dto.applyTo(it) } ?: dto.toEntity(flowerLocalId)).copy(
                imagePath = path ?: previousPath,
                remoteUrl = if (mediaPending && previousPath.isNotEmpty()) existing?.remoteUrl else dto.url,
            )
            if (existing == null) {
                photos.insert(merged)
            } else if (photos.findByServerId(dto.id) == existing) {
                photos.update(merged)
                if (path != null && previousPath.isNotEmpty() && path != previousPath) {
                    deleteUnusedFile(previousPath)
                }
            }
        }
        // Photos synchronisées disparues du serveur : suppression locale.
        val serverIds = additional.map { it.id }.toSet()
        photos.forFlower(flowerLocalId)
            .filter {
                it.serverId != null &&
                    it.serverId !in serverIds &&
                    !it.imagePendingUpload &&
                    it.syncState == SyncState.SYNCED.name
            }
            .forEach {
                photos.hardDelete(it.id)
                if (it.imagePath.isNotEmpty()) {
                    deleteUnusedFile(it.imagePath)
                }
            }
        return complete
    }
}
