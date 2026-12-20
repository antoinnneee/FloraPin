package com.florapin.app.sync

import android.content.Context
import com.florapin.app.capture.PhotoStorage
import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.crypto.KeyDistributionEngine
import com.florapin.app.crypto.MediaKeyRegistry
import com.florapin.app.data.AlbumRepository
import com.florapin.app.data.FloraDatabase
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.PhotoRepository
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.api.SharesApi
import com.florapin.app.network.auth.TokenStore
import com.florapin.app.network.auth.identityKeyPair
import com.florapin.app.network.dto.ShareToAllFriendsRequest
import com.florapin.app.share.DefaultRecipient
import com.florapin.app.share.SharePreferences
import java.io.File
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Assemble un [SyncEngine] authentifié (fleurs + albums + photos additionnelles)
 * à partir du contexte applicatif. Mutualisé entre le [SyncWorker] (sync de fond)
 * et le flush avant purge au logout (LocalSessionDataCleaner).
 */
object SyncEngineFactory {

    fun create(context: Context, tokenStore: TokenStore): SyncEngine {
        val apis = NetworkModule.createAuthenticated(tokenStore)
        val flowerRepo = FlowerRepository.from(context)
        val photoRepo = PhotoRepository.from(context)
        val keyDistEngine = KeyDistributionEngine(apis.crypto, tokenStore)
        val db = FloraDatabase.getInstance(context)
        val photosDir = PhotoStorage.photosDir(context)
        val photosRoot = photosDir.canonicalFile.toPath()
        val deleteUnusedFile: suspend (String) -> Unit = { path ->
            runCatching {
                val target = File(path).canonicalFile.toPath()
                if (target.startsWith(photosRoot) && !db.photoFileReferencesDao().contains(path)) {
                    PhotoStorage.deleteWithThumbnail(path)
                }
            }
        }
        val imageCacher = ImageCacher(
            client = OkHttpClient(),
            targetDir = photosDir,
        )
        return SyncEngine(
            repository = flowerRepo,
            syncApi = apis.sync,
            flowersApi = apis.flowers,
            uploadFlowerImage = { serverId, file ->
                ensureUploadableWebp(file)
                val contentKey = resolveFlowerContentKey(flowerRepo, serverId)
                val thumb = requireThumbnail(file)
                val updated = apis.flowers.uploadImage(
                    serverId,
                    imagePart("file", file, contentKey, "cover.enc"),
                    imagePart("thumbnail", thumb, contentKey, "thumb.enc"),
                )
                if (contentKey != null) {
                    MediaKeyRegistry.registerFlowerKeys(
                        flowerId = serverId,
                        contentKey = contentKey,
                        urls = listOf(updated.imageUrl, updated.thumbnailUrl),
                    )
                }
                flowerRepo.updateRemoteMediaUrls(serverId, updated.imageUrl, updated.thumbnailUrl)
            },
            lastSyncStore = PrefsLastSyncStore(context),
            cacheRemoteImage = { serverId, url -> imageCacher.cache(serverId, url) },
            cacheRemoteImageResult = { serverId, url -> imageCacher.cacheResult(serverId, url) },
            autoShareFlower = { serverId -> autoShare(context, apis.shares, serverId) },
            albumSync = AlbumSyncEngine(
                albums = AlbumRepository.from(context),
                flowers = flowerRepo,
                albumsApi = apis.albums,
                cacheRemoteImage = { serverId, url ->
                    imageCacher.cache(serverId, url)
                },
                currentUserId = tokenStore.userId(),
                identityKeyPairProvider = { tokenStore.identityKeyPair() },
            ),
            photoSync = PhotoSyncEngine(
                photos = photoRepo,
                photosApi = apis.photos,
                uploadPhotoImage = { flowerServerId, photoServerId, file ->
                    ensureUploadableWebp(file)
                    val contentKey = resolveFlowerContentKey(flowerRepo, flowerServerId)
                    val thumb = requireThumbnail(file)
                    val photoDto = apis.photos.uploadImage(
                        flowerServerId,
                        photoServerId,
                        imagePart("file", file, contentKey, "photo.enc"),
                        imagePart("thumbnail", thumb, contentKey, "thumb.enc"),
                    )
                    if (contentKey != null) {
                        MediaKeyRegistry.registerFlowerKeys(
                            flowerId = flowerServerId,
                            contentKey = contentKey,
                            urls = listOf(photoDto.url, photoDto.thumbnailUrl),
                        )
                    }
                    photoRepo.updateRemoteMediaUrls(photoServerId, photoDto.url, photoDto.thumbnailUrl)
                },
                cacheRemoteImage = { photoServerId, url ->
                    imageCacher.cache(photoServerId, url)
                },
                cacheRemoteImageResult = { photoServerId, url ->
                    imageCacher.cacheResult(photoServerId, url)
                },
                deleteUnusedFile = deleteUnusedFile,
            ),
            identityKeyPairProvider = { tokenStore.identityKeyPair() },
            onSyncComplete = { keyDistEngine.syncPendingGrants() },
            deleteUnusedFile = deleteUnusedFile,
        )
    }

    private suspend fun resolveFlowerContentKey(
        flowerRepo: FlowerRepository,
        serverId: String,
    ): ByteArray? =
        MediaKeyRegistry.contentKeyForFlower(serverId)
            ?: flowerRepo.findByServerId(serverId)
                ?.takeIf { it.encryptionVersion == 1 }
                ?.contentKeyB64
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { CryptoEngine.decodeBase64(it) }.getOrNull() }

    private suspend fun autoShare(context: Context, shares: SharesApi, serverId: String) {
        val prefs = SharePreferences(context)
        if (!prefs.autoShare()) return
        when (prefs.defaultRecipient()) {
            DefaultRecipient.ALL_FRIENDS -> shares.createForAllFriends(
                ShareToAllFriendsRequest(
                    scope = "flower",
                    flowerId = serverId,
                    includeGps = prefs.includeGps(),
                ),
            )
            DefaultRecipient.NONE -> Unit
        }
    }

    /**
     * Construit une part multipart : chiffre le WebP avec [contentKey] si E2EE
     * actif (`application/octet-stream` + `.enc`), sinon envoie le WebP en clair.
     */
    private fun imagePart(
        field: String,
        file: File,
        contentKey: ByteArray?,
        encryptedName: String,
    ): MultipartBody.Part {
        val raw = file.readBytes()
        return if (contentKey != null) {
            val cipher = CryptoEngine.encryptBlob(raw, contentKey, CryptoEngine.AAD_MEDIA)
            val body = cipher.toRequestBody("application/octet-stream".toMediaType())
            MultipartBody.Part.createFormData(field, encryptedName, body)
        } else {
            val body = raw.toRequestBody("image/webp".toMediaType())
            MultipartBody.Part.createFormData(field, file.name, body)
        }
    }

    /**
     * Garantit qu'aucun JPEG brut ne quitte l'app et signale explicitement un
     * fichier local disparu ([MissingLocalImageException]) pour purger
     * `imagePendingUpload`.
     */
    private fun ensureUploadableWebp(file: File) {
        if (!file.isFile || file.length() == 0L) {
            throw MissingLocalImageException("Image locale introuvable : ${file.name}")
        }
        check(file.extension.equals("webp", ignoreCase = true)) {
            "Image non encore convertie en WebP : ${file.name}"
        }
    }

    private fun requireThumbnail(full: File): File =
        PhotoStorage.thumbnailFileFor(full).also {
            if (!it.isFile || it.length() == 0L) {
                throw MissingLocalImageException("Miniature WebP absente : ${it.name}")
            }
        }
}
