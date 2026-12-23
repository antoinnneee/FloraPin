package com.florapin.app.data.backup

import com.florapin.app.data.AlbumDao
import com.florapin.app.data.AlbumEntity
import com.florapin.app.data.AlbumRepository
import com.florapin.app.data.FlowerAlbumCrossRef
import com.florapin.app.data.FlowerDao
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.FlowerGeoTime
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.PhotoDao
import com.florapin.app.data.PhotoEntity
import com.florapin.app.data.PhotoRepository
import com.florapin.app.data.SyncState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// --- Fakes DAO en mémoire (suffisants pour l'export/import) ---

private class FakeFlowerDao : FlowerDao {
    val store = linkedMapOf<Long, FlowerEntity>()
    private var seq = 0L
    override fun observeAll(): Flow<List<FlowerEntity>> = flowOf(store.values.toList())
    override suspend fun getById(id: Long) = store[id]
    override fun observeBySpecies(speciesId: String?, scientificName: String?) =
        flowOf(emptyList<FlowerEntity>())
    override fun observeById(id: Long): Flow<FlowerEntity?> = flowOf(store[id])
    override suspend fun findByServerId(serverId: String) =
        store.values.find { it.serverId == serverId }
    override suspend fun allActive() =
        store.values.filter { it.deletedAt == null }
    override suspend fun recentActive(limit: Int) =
        store.values.filter { it.deletedAt == null }
            .sortedByDescending { it.createdAt }.take(limit)
    override suspend fun pendingDownloads(): List<String> = emptyList()
    override suspend fun setMediaPendingDownload(serverId: String, pending: Boolean) = Unit
    override suspend fun updateRemoteMediaUrls(serverId: String, remoteImageUrl: String, remoteThumbnailUrl: String?) = Unit
    override suspend fun insert(flower: FlowerEntity): Long {
        val id = ++seq; store[id] = flower.copy(id = id); return id
    }
    override suspend fun update(flower: FlowerEntity) { store[flower.id] = flower }
    override suspend fun delete(flower: FlowerEntity) { store.remove(flower.id) }
    override suspend fun deleteAll() { store.clear() }
    override suspend fun pendingSync() = store.values.filter { it.syncState != "SYNCED" }
    override suspend fun markSynced(id: Long, serverId: String, updatedAt: Long, expectedUpdatedAt: Long) = Unit
    override suspend fun markFailed(id: Long) = Unit
    override suspend fun pendingImageUploads() = emptyList<FlowerEntity>()
    override suspend fun setImagePendingUpload(id: Long, pending: Boolean) = Unit
    override suspend fun setImagePath(id: Long, path: String) = Unit
    override suspend fun updateLocation(
        id: Long,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        updatedAt: Long,
    ) = Unit
    override suspend fun softDeleteByServerId(serverId: String, deletedAt: Long) = Unit
    override suspend fun countActive(): Int = 0
    override suspend fun countDistinctSpecies(): Int = 0
    override suspend fun geoTimes(): List<FlowerGeoTime> = emptyList()
    override suspend fun speciesCounts(): List<com.florapin.app.data.LocalSpeciesCount> =
        emptyList()
}

private class FakeAlbumDao : AlbumDao {
    val albums = linkedMapOf<Long, AlbumEntity>()
    val refs = mutableListOf<FlowerAlbumCrossRef>()
    private var seq = 0L
    override fun observeAll() = flowOf(albums.values.toList())
    override suspend fun getById(id: Long) = albums[id]
    override fun observeById(id: Long) = flowOf(albums[id])
    override fun observeFlowersInAlbum(albumId: Long) = flowOf(emptyList<FlowerEntity>())
    override suspend fun findByServerId(serverId: String) =
        albums.values.find { it.serverId == serverId }
    override suspend fun findByClientId(clientId: String) =
        albums.values.find { it.clientId == clientId }
    override suspend fun allActive() = albums.values.filter { it.deletedAt == null }
    override suspend fun insert(album: AlbumEntity): Long {
        val id = ++seq; albums[id] = album.copy(id = id); return id
    }
    override suspend fun update(album: AlbumEntity) { albums[album.id] = album }
    override suspend fun deleteById(id: Long) { albums.remove(id) }
    override suspend fun deleteAllAlbums() { albums.clear() }
    override suspend fun pendingSync() = albums.values.filter { it.syncState != "SYNCED" }
    override suspend fun markSynced(id: Long, serverId: String, updatedAt: Long) = Unit
    override suspend fun addCrossRef(ref: FlowerAlbumCrossRef) {
        if (refs.none { it.albumId == ref.albumId && it.flowerId == ref.flowerId }) refs.add(ref)
    }
    override suspend fun clearMembers(albumId: Long) { refs.removeAll { it.albumId == albumId } }
    override suspend fun removeMember(albumId: Long, flowerId: Long) {
        refs.removeAll { it.albumId == albumId && it.flowerId == flowerId }
    }
    override suspend fun memberFlowerIds(albumId: Long) =
        refs.filter { it.albumId == albumId }.map { it.flowerId }
    override suspend fun allCrossRefs() = refs.toList()
    override suspend fun memberFlowerServerIds(albumId: Long) = emptyList<String>()
    override suspend fun deleteAllCrossRefs() { refs.clear() }
}

private class FakePhotoDao : PhotoDao {
    val store = linkedMapOf<Long, PhotoEntity>()
    private var seq = 0L
    override fun observeFlowerIdsWithPhotos() =
        flowOf(store.values.filter { it.deletedAt == null }.map { it.flowerLocalId }.distinct())
    override fun observeForFlower(flowerLocalId: Long) =
        flowOf(store.values.filter { it.flowerLocalId == flowerLocalId })
    override suspend fun getById(id: Long) = store[id]
    override suspend fun findByServerId(serverId: String) =
        store.values.find { it.serverId == serverId }
    override suspend fun forFlower(flowerLocalId: Long) =
        store.values.filter { it.flowerLocalId == flowerLocalId && it.deletedAt == null }
    override suspend fun allForFlower(flowerLocalId: Long) =
        store.values.filter { it.flowerLocalId == flowerLocalId }
    override suspend fun allActive() = store.values.filter { it.deletedAt == null }
    override suspend fun insert(photo: PhotoEntity): Long {
        val id = ++seq; store[id] = photo.copy(id = id); return id
    }
    override suspend fun update(photo: PhotoEntity) { store[photo.id] = photo }
    override suspend fun deleteById(id: Long) { store.remove(id) }
    override suspend fun deleteAll() { store.clear() }
    override suspend fun pendingSync() = store.values.filter { it.syncState != "SYNCED" }
    override suspend fun markSynced(id: Long, serverId: String) = Unit
    override suspend fun setImagePath(id: Long, path: String) = Unit
    override suspend fun updateRemoteMediaUrls(serverId: String, remoteUrl: String, remoteThumbnailUrl: String?) = Unit
    override suspend fun pendingImageUploads() = emptyList<PhotoEntity>()
    override suspend fun setImagePendingUpload(id: Long, pending: Boolean) = Unit
}

class BackupRoundTripTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun seedSource(imageDir: File): Triple<FakeFlowerDao, FakeAlbumDao, FakePhotoDao> {
        val flowerDao = FakeFlowerDao()
        val albumDao = FakeAlbumDao()
        val photoDao = FakePhotoDao()

        val coverFile = File(imageDir, "FLORA_cover.jpg").apply { writeText("cover-bytes") }
        val extraFile = File(imageDir, "FLORA_extra.jpg").apply { writeText("extra-bytes") }

        runBlocking {
            val fId = flowerDao.insert(
                FlowerEntity(
                    imagePath = coverFile.absolutePath,
                    latitude = 48.85,
                    longitude = 2.29,
                    createdAt = 1_000L,
                    notes = "jolie",
                    tags = listOf("jardin", "rose"),
                    serverId = "srv-flower-1",
                    ownerId = "owner-1",
                    syncState = SyncState.SYNCED.name,
                    updatedAt = 1_000L,
                ),
            )
            val aId = albumDao.insert(
                AlbumEntity(
                    clientId = "client-album-1",
                    name = "Été",
                    createdAt = 500L,
                    updatedAt = 500L,
                    serverId = "srv-album-1",
                    coverFlowerId = fId,
                    syncState = SyncState.SYNCED.name,
                ),
            )
            albumDao.addCrossRef(FlowerAlbumCrossRef(albumId = aId, flowerId = fId))
            photoDao.insert(
                PhotoEntity(
                    flowerLocalId = fId,
                    imagePath = extraFile.absolutePath,
                    serverId = "srv-photo-1",
                    position = 1,
                    syncState = SyncState.SYNCED.name,
                ),
            )
        }
        return Triple(flowerDao, albumDao, photoDao)
    }

    @Test
    fun exportThenImport_restoresData_preservesSyncFields_andRemapsRelations() = runBlocking {
        val srcImages = tmp.newFolder("src")
        val (sf, sa, sp) = seedSource(srcImages)
        val exporter = BackupExporter(
            FlowerRepository(sf), AlbumRepository(sa), PhotoRepository(sp),
            now = { 42L },
        )

        val bytes = ByteArrayOutputStream()
        val exportResult = exporter.export(bytes)
        assertEquals(1, exportResult.flowers)
        assertEquals(1, exportResult.albums)
        assertEquals(1, exportResult.photos)
        assertEquals(2, exportResult.imageFiles)

        // Base fraîche (autre appareil / réinstallation).
        val df = FakeFlowerDao()
        val da = FakeAlbumDao()
        val dp = FakePhotoDao()
        val photosDir = tmp.newFolder("photos")
        val importer = BackupImporter(
            FlowerRepository(df), AlbumRepository(da), PhotoRepository(dp),
            photosDir = photosDir, tempDir = tmp.newFolder("tmp"),
        )

        val r1 = importer.import(ByteArrayInputStream(bytes.toByteArray()))
        assertEquals(1, r1.flowersAdded)
        assertEquals(1, r1.albumsAdded)
        assertEquals(1, r1.photosAdded)

        // Fleur restaurée avec ses champs de sync préservés.
        val flower = df.store.values.single()
        assertEquals("srv-flower-1", flower.serverId)
        assertEquals(SyncState.SYNCED.name, flower.syncState)
        assertEquals(listOf("jardin", "rose"), flower.tags)
        assertTrue("image copiée", File(flower.imagePath).exists())
        assertEquals("cover-bytes", File(flower.imagePath).readText())

        // Photo rattachée à la NOUVELLE id locale de la fleur.
        val photo = dp.store.values.single()
        assertEquals(flower.id, photo.flowerLocalId)
        assertEquals("extra-bytes", File(photo.imagePath).readText())

        // Appartenance remappée sur les nouvelles ids locales.
        val album = da.albums.values.single()
        assertEquals(1, da.refs.size)
        assertEquals(album.id, da.refs.single().albumId)
        assertEquals(flower.id, da.refs.single().flowerId)
        assertEquals(flower.id, album.coverFlowerId)

        // Ré-import idempotent : aucun doublon.
        val r2 = importer.import(ByteArrayInputStream(bytes.toByteArray()))
        assertEquals(0, r2.flowersAdded)
        assertEquals(1, r2.flowersSkipped)
        assertEquals(0, r2.albumsAdded)
        assertEquals(1, r2.albumsSkipped)
        assertEquals(0, r2.photosAdded)
        assertEquals(1, r2.photosSkipped)
        assertEquals(1, df.store.size)
        assertEquals(1, da.albums.size)
        assertEquals(1, dp.store.size)
        assertEquals(1, da.refs.size)
        assertNotNull(flower.serverId)
    }

    @Test
    fun exportThenImport_preservesWebpThumbnails_andAvoidsSoftDeletedDuplicates() = runBlocking {
        val srcImages = tmp.newFolder("src_thumbs")
        val flowerDao = FakeFlowerDao()
        val albumDao = FakeAlbumDao()
        val photoDao = FakePhotoDao()

        val webpFile = File(srcImages, "FLORA_1.webp").apply { writeText("webp-full") }
        val thumbFile = File(srcImages, "FLORA_1.thumb.webp").apply { writeText("webp-thumb") }
        assertTrue(thumbFile.exists())

        flowerDao.insert(
            FlowerEntity(
                imagePath = webpFile.absolutePath,
                createdAt = 2_000L,
                serverId = "srv-webp-1",
                syncState = SyncState.SYNCED.name,
                updatedAt = 2_000L,
            ),
        )

        val bytes = ByteArrayOutputStream()
        val exporter = BackupExporter(
            FlowerRepository(flowerDao),
            AlbumRepository(albumDao),
            PhotoRepository(photoDao),
            now = { 42L },
        )
        exporter.export(bytes)

        val df = FakeFlowerDao()
        val da = FakeAlbumDao()
        val dp = FakePhotoDao()
        val photosDir = tmp.newFolder("photos_thumbs")
        val importer = BackupImporter(
            FlowerRepository(df),
            AlbumRepository(da),
            PhotoRepository(dp),
            photosDir = photosDir,
            tempDir = tmp.newFolder("tmp_thumbs"),
        )

        val r1 = importer.import(ByteArrayInputStream(bytes.toByteArray()))
        assertEquals(1, r1.flowersAdded)
        val restored = df.store.values.single()
        val restoredThumb = File(photosDir, "FLORA_1.thumb.webp")
        assertTrue("miniature .thumb.webp restaurée", restoredThumb.exists())
        assertEquals("webp-thumb", restoredThumb.readText())
        assertEquals("webp-full", File(restored.imagePath).readText())

        // Simule une fleur soft-deleted déjà présente avec le même serverId :
        // un nouvel import ne doit pas créer de doublon ni échouer.
        df.store[restored.id] = restored.copy(deletedAt = 3_000L)
        val r2 = importer.import(ByteArrayInputStream(bytes.toByteArray()))
        assertEquals(0, r2.flowersAdded)
        assertEquals(1, r2.flowersSkipped)
    }

    @Test
    fun exportThenImport_preservesE2eeKeysClientIdAndMarksMissingRemoteMedia() = runBlocking {
        val flowerDao = FakeFlowerDao()
        val albumDao = FakeAlbumDao()
        val photoDao = FakePhotoDao()

        val e2eePendingId = flowerDao.insert(
            FlowerEntity(
                imagePath = "",
                clientId = "uuid-e2ee-1",
                createdAt = 5_000L,
                notes = "note confidentielle",
                syncState = SyncState.PENDING.name,
                updatedAt = 5_000L,
                encryptionVersion = 1,
                contentKeyB64 = "Y29udGVudC1rZXk=",
                gpsKeyB64 = "Z3BzLWtleQ==",
            ),
        )
        flowerDao.insert(
            FlowerEntity(
                imagePath = "",
                clientId = "uuid-remote-missing",
                createdAt = 6_000L,
                serverId = "srv-missing-file",
                remoteImageUrl = "https://cdn.example/missing.webp",
                syncState = SyncState.SYNCED.name,
                updatedAt = 6_000L,
                mediaPendingDownload = false,
            ),
        )

        val bytes = ByteArrayOutputStream()
        BackupExporter(
            FlowerRepository(flowerDao),
            AlbumRepository(albumDao),
            PhotoRepository(photoDao),
            now = { 99L },
        ).export(bytes)

        val df = FakeFlowerDao()
        val da = FakeAlbumDao()
        val dp = FakePhotoDao()
        val result = BackupImporter(
            FlowerRepository(df),
            AlbumRepository(da),
            PhotoRepository(dp),
            photosDir = tmp.newFolder("photos_e2ee"),
            tempDir = tmp.newFolder("tmp_e2ee"),
        ).import(ByteArrayInputStream(bytes.toByteArray()))

        assertEquals(2, result.flowersAdded)
        val restoredE2ee = df.store.values.single { it.clientId == "uuid-e2ee-1" }
        assertEquals(1, restoredE2ee.encryptionVersion)
        assertEquals("Y29udGVudC1rZXk=", restoredE2ee.contentKeyB64)
        assertEquals("Z3BzLWtleQ==", restoredE2ee.gpsKeyB64)
        assertEquals(false, restoredE2ee.mediaPendingDownload)
        assertNotNull(e2eePendingId)

        val restoredRemote = df.store.values.single { it.serverId == "srv-missing-file" }
        assertEquals("uuid-remote-missing", restoredRemote.clientId)
        assertEquals(true, restoredRemote.mediaPendingDownload)
    }

    @Test
    fun import_legacyV1ManifestWithoutE2eeFieldsUsesSafeDefaults() = runBlocking {
        val legacyJson = """
            {
              "version": 1,
              "exportedAt": 123,
              "flowers": [
                {
                  "id": 1,
                  "imageFile": null,
                  "latitude": null,
                  "longitude": null,
                  "accuracyMeters": null,
                  "createdAt": 1000,
                  "notes": "ancienne",
                  "species": null,
                  "speciesId": null,
                  "speciesScientificName": null,
                  "speciesCommonName": null,
                  "tags": [],
                  "visibility": "private",
                  "feedIncludeGps": true,
                  "serverId": "srv-legacy",
                  "ownerId": "owner-1",
                  "syncState": "SYNCED",
                  "updatedAt": 1000,
                  "imagePendingUpload": false,
                  "remoteImageUrl": "https://cdn.example/legacy.webp",
                  "remoteThumbnailUrl": null
                }
              ],
              "albums": [],
              "crossRefs": [],
              "photos": []
            }
        """.trimIndent()
        val zipBytes = ByteArrayOutputStream().apply {
            java.util.zip.ZipOutputStream(this).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry(BackupManifest.MANIFEST_NAME))
                zip.write(legacyJson.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }.toByteArray()

        val df = FakeFlowerDao()
        val da = FakeAlbumDao()
        val dp = FakePhotoDao()
        val result = BackupImporter(
            FlowerRepository(df),
            AlbumRepository(da),
            PhotoRepository(dp),
            photosDir = tmp.newFolder("photos_legacy"),
            tempDir = tmp.newFolder("tmp_legacy"),
        ).import(ByteArrayInputStream(zipBytes))

        assertEquals(1, result.flowersAdded)
        val restored = df.store.values.single()
        assertEquals(0, restored.encryptionVersion)
        assertTrue(restored.clientId.isNotBlank())
        assertEquals(true, restored.mediaPendingDownload)
    }
}
