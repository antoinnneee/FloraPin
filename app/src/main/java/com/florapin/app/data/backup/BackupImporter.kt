package com.florapin.app.data.backup

import android.content.Context
import com.florapin.app.capture.PhotoStorage
import com.florapin.app.data.AccountStorage
import com.florapin.app.data.AlbumRepository
import com.florapin.app.data.FloraDatabase
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.PhotoRepository
import com.squareup.moshi.Moshi
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Importe une sauvegarde ZIP (TÂCHE 1.5) produite par [BackupExporter].
 *
 * L'import est une FUSION idempotente, jamais un écrasement :
 *  - les albums sont dédoublonnés par `clientId` ;
 *  - les fleurs par `serverId` si connu (y compris les entrées soft-deleted pour
 *    éviter toute collision UNIQUE), sinon par date de capture ;
 *  - les photos par `serverId` si connu, sinon par (fleur, position).
 *
 * Chaque fichier image est copié avec sa miniature `.thumb.webp` si présente
 * dans l'archive.
 */
class BackupImporter(
    private val flowers: FlowerRepository,
    private val albums: AlbumRepository,
    private val photos: PhotoRepository,
    private val photosDir: File,
    private val tempDir: File,
    private val moshi: Moshi = Moshi.Builder().build(),
) {

    suspend fun import(input: InputStream): BackupImportResult = withContext(Dispatchers.IO) {
        val staging = File(tempDir, "backup_import_${System.nanoTime()}").apply { mkdirs() }
        try {
            val manifest = extract(input, staging)
                ?: throw IOException("Archive invalide : manifeste absent ou illisible.")
            merge(manifest, File(staging, BackupManifest.PHOTOS_DIR))
        } finally {
            staging.deleteRecursively()
        }
    }

    private suspend fun extract(input: InputStream, staging: File): BackupManifest? {
        val work = currentCoroutineContext()
        var manifest: BackupManifest? = null
        val photosStaging = File(staging, BackupManifest.PHOTOS_DIR).apply { mkdirs() }
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                work.ensureActive()
                val name = entry.name
                when {
                    entry.isDirectory -> Unit
                    name == BackupManifest.MANIFEST_NAME -> {
                        val json = zip.readBytes().toString(Charsets.UTF_8)
                        manifest = runCatching {
                            moshi.adapter(BackupManifest::class.java).fromJson(json)
                        }.getOrNull()
                    }
                    name.startsWith("${BackupManifest.PHOTOS_DIR}/") -> {
                        // Nom de base uniquement (anti-« zip slip »).
                        val fileName = name.substringAfterLast('/')
                        if (fileName.isNotBlank()) {
                            File(photosStaging, fileName).outputStream().use { out ->
                                zip.copyTo(out)
                            }
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return manifest
    }

    private suspend fun merge(manifest: BackupManifest, photosStaging: File): BackupImportResult {
        val existingFlowers = flowers.allForBackup()
        val flowerByServerId = existingFlowers
            .mapNotNull { f -> f.serverId?.let { it to f.id } }
            .toMap()
            .toMutableMap()
        val localFlowerByCreatedAt = existingFlowers
            .filter { it.serverId == null && it.deletedAt == null }
            .associate { it.createdAt to it.id }
            .toMutableMap()

        val flowerIdMap = HashMap<Long, Long>()
        var flowersAdded = 0
        var flowersSkipped = 0
        for (bf in manifest.flowers) {
            val existingId = when {
                bf.serverId != null -> flowerByServerId[bf.serverId]
                    ?: flowers.findByServerId(bf.serverId)?.id
                else -> localFlowerByCreatedAt[bf.createdAt]
            }
            if (existingId != null) {
                flowerIdMap[bf.id] = existingId
                flowersSkipped++
            } else {
                val imagePath = copyImage(bf.imageFile, photosStaging)
                val newId = flowers.insert(bf.toEntity(imagePath))
                flowerIdMap[bf.id] = newId
                if (bf.serverId != null) {
                    flowerByServerId[bf.serverId] = newId
                } else {
                    localFlowerByCreatedAt[bf.createdAt] = newId
                }
                flowersAdded++
            }
        }

        val albumByClientId = albums.allActive()
            .associate { it.clientId to it.id }
            .toMutableMap()
        val albumIdMap = HashMap<Long, Long>()
        var albumsAdded = 0
        var albumsSkipped = 0
        for (ba in manifest.albums) {
            val existingId = albumByClientId[ba.clientId]
            if (existingId != null) {
                albumIdMap[ba.id] = existingId
                albumsSkipped++
            } else {
                val coverFlowerId = ba.coverFlowerId?.let { flowerIdMap[it] }
                val newId = albums.insert(ba.toEntity(coverFlowerId))
                albumIdMap[ba.id] = newId
                albumByClientId[ba.clientId] = newId
                albumsAdded++
            }
        }

        for (ref in manifest.crossRefs) {
            val albumId = albumIdMap[ref.albumId] ?: continue
            val flowerId = flowerIdMap[ref.flowerId] ?: continue
            albums.addCrossRefForBackup(albumId, flowerId)
        }

        val existingPhotos = photos.allForBackup()
        val photoServerIds = existingPhotos.mapNotNull { it.serverId }.toHashSet()
        val existingPhotoKeys = existingPhotos
            .filter { it.serverId == null && it.deletedAt == null }
            .map { it.flowerLocalId to it.position }
            .toHashSet()
        var photosAdded = 0
        var photosSkipped = 0
        for (bp in manifest.photos) {
            val flowerId = flowerIdMap[bp.flowerLocalId] ?: continue
            val isDuplicate = when {
                bp.serverId != null -> bp.serverId in photoServerIds ||
                    photos.findByServerId(bp.serverId) != null
                else -> (flowerId to bp.position) in existingPhotoKeys
            }
            if (isDuplicate) {
                photosSkipped++
                continue
            }
            val imagePath = copyImage(bp.imageFile, photosStaging)
            photos.insert(bp.toEntity(flowerId, imagePath))
            bp.serverId?.let { photoServerIds.add(it) }
            existingPhotoKeys.add(flowerId to bp.position)
            photosAdded++
        }

        return BackupImportResult(
            flowersAdded = flowersAdded,
            flowersSkipped = flowersSkipped,
            albumsAdded = albumsAdded,
            albumsSkipped = albumsSkipped,
            photosAdded = photosAdded,
            photosSkipped = photosSkipped,
        )
    }

    private fun copyImage(fileName: String?, photosStaging: File): String {
        if (fileName.isNullOrBlank()) return ""
        val source = File(photosStaging, fileName)
        if (!source.exists()) return ""
        photosDir.mkdirs()
        val target = File(photosDir, fileName)
        source.copyTo(target, overwrite = true)
        val thumbName = PhotoStorage.thumbnailFileFor(target).name
        val stagedThumb = File(photosStaging, thumbName)
        if (stagedThumb.isFile && stagedThumb.length() > 0L) {
            stagedThumb.copyTo(File(photosDir, thumbName), overwrite = true)
        }
        return target.absolutePath
    }

    companion object {
        internal fun from(context: Context, storage: AccountStorage): BackupImporter {
            val app = context.applicationContext
            val db = FloraDatabase.getInstance(app, storage)
            return BackupImporter(
                flowers = FlowerRepository(db.flowerDao()),
                albums = AlbumRepository(db.albumDao()),
                photos = PhotoRepository(db.photoDao()),
                photosDir = storage.photosDir(app),
                tempDir = app.cacheDir,
            )
        }
    }
}
