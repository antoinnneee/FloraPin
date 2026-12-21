package com.florapin.app.detail

import android.content.Context
import androidx.core.net.toUri
import android.system.Os
import android.util.Log
import androidx.room.withTransaction
import com.florapin.app.capture.CompressedImageVariants
import com.florapin.app.capture.FENet
import com.florapin.app.capture.FENetModel
import com.florapin.app.capture.FENetPreview
import com.florapin.app.capture.ImageDimensions
import com.florapin.app.capture.ImageQualityPolicy
import com.florapin.app.capture.PhotoStorage
import com.florapin.app.capture.PhotoRendition
import com.florapin.app.capture.PhotoSettings
import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.data.FloraDatabase
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.PhotoEntity
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.SessionManager
import com.florapin.app.sync.ImageCacher
import com.florapin.app.sync.SyncScheduler
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

internal data class EditablePhoto(val flowerId: Long, val additionalPhotoId: Long? = null)

internal data class PhotoComparison(
    val original: File,
    val improved: File,
    val dimensions: ImageDimensions,
    val settings: PhotoSettings = PhotoSettings(),
)

internal class GalleryPhotoEnhancement(
    private val context: Context,
    private val openGallery: () -> LocalGallery = {
        LocalGallery(
            checkNotNull(EncryptedTokenStore(context).userId()),
            FloraDatabase.getInstance(context),
            PhotoStorage.photosDir(context),
        )
    },
) {
    internal data class LocalGallery(val accountId: String, val database: FloraDatabase, val photos: File)

    /**
     * La comparaison utilise une copie stable de la source. Seule la validation
     * publie les variantes WebP dans la galerie et les rend synchronisables.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun edit(
        target: EditablePhoto,
        model: FENetModel = FENetModel.NANO,
        onRender: (Int) -> Unit = {},
        onPreview: ((FENetPreview) -> Unit)? = null,
        settings: StateFlow<PhotoSettings> = MutableStateFlow(PhotoSettings()),
        confirm: suspend (PhotoComparison) -> Boolean,
    ): Boolean {
        var workspace: File? = null
        try {
            val prepared = withContext(Dispatchers.IO) {
                val directory = Files.createTempDirectory(context.cacheDir.toPath(), "enhance-").toFile()
                workspace = directory
                val source = SessionManager.storageLock.withLock {
                    val gallery = openGallery()
                    val photo = readPhoto(gallery.database, target, gallery.accountId)
                    val snapshot = photo.imagePath.takeIf(String::isNotBlank)?.let(::File)
                        ?.takeIf { it.isFile && it.isIn(gallery.photos) }
                        ?.copyTo(File(directory, "original.img"))
                    EditSource(gallery.accountId, photo.imagePath, photo.remoteUrl, photo.flower.contentKeyB64, snapshot)
                }
                val original = source.snapshot ?: downloadSource(directory, source)
                val profile = ImageQualityPolicy.currentProfile()
                FENet.withRestoration(context, model, original, profile, onPreview, onRender) { input, base ->
                    val rendition = PhotoRendition(input, base)
                    var revision = 0
                    var previous: CompressedImageVariants? = null
                    settings.mapLatest { choice ->
                        if (revision > 0 && choice.intensity != 0) delay(180)
                        val file = File(directory, "render-${revision++}.webp")
                        try {
                            val variants = if (choice.intensity == 0) null else rendition.encode(choice, file, profile)
                            currentCoroutineContext().ensureActive()
                            val comparison = PhotoComparison(
                                original, variants?.full ?: original, rendition.dimensions, choice,
                            )
                            previous?.let { PhotoStorage.deleteWithThumbnail(it.full.path) }
                            previous = variants
                            if (confirm(comparison) && variants != null) PreparedPhoto(source, variants) else null
                        } finally {
                            if (previous?.full != file) PhotoStorage.deleteWithThumbnail(file.path)
                        }
                    }.first()
                }
            } ?: return false
            save(target, prepared)
            return true
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { workspace?.deleteRecursively() }
        }
    }

    private suspend fun downloadSource(directory: File, source: EditSource): File {
        val url = checkNotNull(source.remoteUrl) { "Photo absente du téléphone" }
        val key = source.contentKeyB64?.takeIf(String::isNotEmpty)?.let(CryptoEngine::decodeBase64)
        val path = ImageCacher(remoteClient, directory).cache("original", url, key)
        return File(checkNotNull(path) { "Photo distante indisponible" })
    }

    private suspend fun save(target: EditablePhoto, prepared: PreparedPhoto) = withContext(Dispatchers.IO) {
        SessionManager.storageLock.withLock {
            ensureActive()
            val gallery = openGallery()
            check(gallery.accountId == prepared.source.accountId)
            val database = gallery.database
            val photos = gallery.photos
            val destination = File(photos, "FLORA_EDIT_${UUID.randomUUID()}.webp")
            val thumbnail = PhotoStorage.thumbnailFileFor(destination)
            withContext(NonCancellable) {
                val previous = try {
                    database.withTransaction {
                        val photo = readPhoto(database, target, prepared.source.accountId)
                        check(prepared.source.matches(photo)) { "La photo a changé depuis la comparaison" }
                        Os.rename(prepared.variants.full.absolutePath, destination.absolutePath)
                        Os.rename(prepared.variants.thumbnail.absolutePath, thumbnail.absolutePath)
                        val extra = photo.additional
                        if (extra == null) {
                            database.flowerDao().update(photo.flower.copy(
                                imagePath = destination.absolutePath,
                                imagePendingUpload = photo.flower.serverId != null,
                                mediaPendingDownload = false,
                            ))
                        } else {
                            database.photoDao().update(extra.copy(
                                imagePath = destination.absolutePath,
                                imagePendingUpload = extra.serverId != null,
                            ))
                        }
                        photo.imagePath
                    }
                } catch (error: Throwable) {
                    PhotoStorage.deleteWithThumbnail(destination.absolutePath)
                    throw error
                }
                // Une photo issue d'une sauvegarde ou utilisée ailleurs peut partager ce fichier.
                runCatching {
                    if (previous.isNotBlank() && File(previous).isIn(photos) &&
                        !database.photoFileReferencesDao().contains(previous)
                    ) PhotoStorage.deleteWithThumbnail(previous)
                }.onFailure { Log.w("GalleryPhotoEnhancement", "Suivi de la photo améliorée", it) }
                runCatching { SyncScheduler.syncNow(context) }
                    .onFailure { Log.w("GalleryPhotoEnhancement", "Synchronisation de la photo améliorée", it) }
                Unit
            }
        }
    }

    private suspend fun readPhoto(
        database: FloraDatabase,
        target: EditablePhoto,
        account: String,
    ): GalleryPhoto {
        val flower = checkNotNull(database.flowerDao().getById(target.flowerId))
        check(flower.deletedAt == null && !flower.sharedAlbumCopy &&
            (flower.ownerId == null || flower.ownerId == account))
        val additional = target.additionalPhotoId?.let { id ->
            checkNotNull(database.photoDao().getById(id)).also {
                check(it.flowerLocalId == flower.id && it.deletedAt == null)
            }
        }
        return GalleryPhoto(flower, additional)
    }

    private data class GalleryPhoto(val flower: FlowerEntity, val additional: PhotoEntity?) {
        val imagePath: String get() = additional?.imagePath ?: flower.imagePath
        val remoteUrl: String? get() = if (additional == null) flower.remoteImageUrl else additional.remoteUrl
    }

    private data class EditSource(
        val accountId: String,
        val imagePath: String,
        val remoteUrl: String?,
        val contentKeyB64: String?,
        val snapshot: File?,
    ) {
        fun matches(current: GalleryPhoto): Boolean {
            val compressedSource = imagePath.endsWith(".jpg", ignoreCase = true) &&
                current.imagePath == PhotoStorage.webpFileFor(File(imagePath)).path
            if (current.imagePath != imagePath && !compressedSource) return false
            if (snapshot != null) return true
            // Une URL signée peut être renouvelée sans que son objet change.
            return remoteUrl?.let { it.toUri().encodedPath } ==
                current.remoteUrl?.let { it.toUri().encodedPath }
        }
    }

    private data class PreparedPhoto(
        val source: EditSource,
        val variants: CompressedImageVariants,
    )

    private companion object {
        val remoteClient = OkHttpClient()
    }
}

private fun File.isIn(directory: File): Boolean =
    canonicalFile.toPath().startsWith(directory.canonicalFile.toPath())
