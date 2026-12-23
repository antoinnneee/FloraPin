package com.florapin.app.sync

import com.florapin.app.data.FlowerDao
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.FlowerGeoTime
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.SyncState
import com.florapin.app.network.api.FlowersApi
import com.florapin.app.network.api.SyncApi
import com.florapin.app.network.dto.CreateFlowerRequest
import com.florapin.app.network.dto.CreateFlowerResponse
import com.florapin.app.network.dto.FlowerDto
import com.florapin.app.network.dto.ImageUrlResponse
import com.florapin.app.network.dto.PresignedUpload
import com.florapin.app.network.dto.SyncPullResponse
import com.florapin.app.network.dto.SyncPushItemResult
import com.florapin.app.network.dto.SyncPushRequest
import com.florapin.app.network.dto.UpdateFlowerRequest
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

private class FakeDao : FlowerDao {
    val store = linkedMapOf<Long, FlowerEntity>()
    private var seq = 0L

    override fun observeAll(): Flow<List<FlowerEntity>> = flowOf(store.values.toList())
    override suspend fun getById(id: Long) = store[id]
    override suspend fun findByServerId(serverId: String) =
        store.values.find { it.serverId == serverId }
    override suspend fun allActive() = store.values.filter { it.deletedAt == null }
    override suspend fun recentActive(limit: Int) =
        store.values.filter { it.deletedAt == null }.sortedByDescending { it.createdAt }.take(limit)
    override suspend fun pendingDownloads() =
        store.values.filter { it.mediaPendingDownload && it.deletedAt == null }.mapNotNull { it.serverId }
    override suspend fun setMediaPendingDownload(serverId: String, pending: Boolean) {
        store.values.find { it.serverId == serverId }?.let {
            store[it.id] = it.copy(mediaPendingDownload = pending)
        }
    }
    override suspend fun updateRemoteMediaUrls(
        serverId: String,
        remoteImageUrl: String,
        remoteThumbnailUrl: String?,
    ) {
        store.values.find { it.serverId == serverId }?.let {
            store[it.id] = it.copy(
                remoteImageUrl = remoteImageUrl,
                remoteThumbnailUrl = remoteThumbnailUrl,
                mediaPendingDownload = false,
            )
        }
    }
    override fun observeById(id: Long): Flow<FlowerEntity?> = flowOf(store[id])
    override fun observeBySpecies(
        speciesId: String?,
        scientificName: String?,
    ): Flow<List<FlowerEntity>> = flowOf(emptyList())

    override suspend fun insert(flower: FlowerEntity): Long {
        val id = ++seq
        store[id] = flower.copy(id = id)
        return id
    }
    override suspend fun update(flower: FlowerEntity) {
        store[flower.id] = flower
    }
    override suspend fun delete(flower: FlowerEntity) {
        store.remove(flower.id)
    }
    override suspend fun deleteAll() {
        store.clear()
    }
    override suspend fun pendingSync() =
        store.values.filter { it.syncState != SyncState.SYNCED.name }
    override suspend fun markSynced(
        id: Long,
        serverId: String,
        updatedAt: Long,
        expectedUpdatedAt: Long,
    ) {
        store[id]?.let {
            // Reflète le SQL réel : serverId toujours persisté ; l'état ne passe
            // SYNCED que si la ligne n'a pas bougé depuis la lecture du push.
            val untouched = it.updatedAt == expectedUpdatedAt
            store[id] = it.copy(
                serverId = serverId,
                syncState = if (untouched) SyncState.SYNCED.name else it.syncState,
                updatedAt = if (untouched) updatedAt else it.updatedAt,
            )
        }
    }
    override suspend fun markFailed(id: Long) {
        store[id]?.let { store[id] = it.copy(syncState = SyncState.FAILED.name) }
    }
    override suspend fun pendingImageUploads() =
        store.values.filter {
            it.imagePendingUpload && it.serverId != null && it.deletedAt == null
        }
    override suspend fun setImagePendingUpload(id: Long, pending: Boolean) {
        store[id]?.let { store[id] = it.copy(imagePendingUpload = pending) }
    }
    override suspend fun setImagePath(id: Long, path: String) {
        store[id]?.let { store[id] = it.copy(imagePath = path) }
    }
    override suspend fun updateLocation(
        id: Long,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        updatedAt: Long,
    ) = Unit
    override suspend fun softDeleteByServerId(serverId: String, deletedAt: Long) {
        store.values.find { it.serverId == serverId }?.let {
            store[it.id] = it.copy(
                deletedAt = deletedAt,
                syncState = SyncState.SYNCED.name,
                imagePath = "",
                mediaPendingDownload = false,
            )
        }
    }
    override suspend fun countActive(): Int = 0
    override suspend fun countDistinctSpecies(): Int = 0
    override suspend fun geoTimes(): List<FlowerGeoTime> = emptyList()
    override suspend fun speciesCounts(): List<com.florapin.app.data.LocalSpeciesCount> =
        emptyList()
}

private class FakeSyncApi(
    var pushResults: List<SyncPushItemResult> = emptyList(),
    var pullResponse: SyncPullResponse = SyncPullResponse("t", emptyList(), emptyList()),
) : SyncApi {
    var lastPushSize = 0
    override suspend fun pull(since: String?): SyncPullResponse = pullResponse
    override suspend fun push(body: SyncPushRequest): List<SyncPushItemResult> {
        lastPushSize = body.items.size
        return pushResults
    }
}

private class FakeFlowersApi : FlowersApi {
    var lastUpdateBody: UpdateFlowerRequest? = null
    val deleted = mutableListOf<String>()
    /** Si non null, `delete` lève cette exception au lieu de réussir. */
    var deleteError: Exception? = null
    /** Réponse HTTP brute de `delete` (Retrofit ne lève pas pour Response<T>). */
    var deleteResponse: retrofit2.Response<Unit> = retrofit2.Response.success(null)
    override suspend fun create(body: CreateFlowerRequest) =
        throw UnsupportedOperationException()
    override suspend fun list(species: String?, tag: String?) = emptyList<FlowerDto>()
    var fresh: FlowerDto? = null
    override suspend fun get(id: String) = checkNotNull(fresh).also { check(it.id == id) }
    override suspend fun uploadImage(
        id: String,
        file: okhttp3.MultipartBody.Part,
        thumbnail: okhttp3.MultipartBody.Part,
    ) = dto(id, "2026-06-21T10:00:00Z")
    override suspend fun imageUrl(id: String) = ImageUrlResponse("u")
    override suspend fun update(id: String, body: UpdateFlowerRequest): FlowerDto {
        lastUpdateBody = body
        return dto(id, "2026-06-21T10:00:00Z")
    }
    override suspend fun delete(id: String): retrofit2.Response<Unit> {
        deleteError?.let { throw it }
        deleted += id
        return deleteResponse
    }
}

private class FakeLastSync : LastSyncStore {
    var value: String? = null
    override fun get() = value
    override fun set(value: String) {
        this.value = value
    }
}

private fun dto(id: String, updatedAt: String) = FlowerDto(
    id = id,
    ownerId = "o",
    imageUrl = "https://x/$id.jpg",
    takenAt = "2026-06-21T09:00:00Z",
    notes = "",
    visibility = "private",
    createdAt = "2026-06-21T09:00:00Z",
    updatedAt = updatedAt,
)

class SyncEngineTest {

    @Test
    fun push_uploadsImageAndMarksSynced() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val localId = dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = 1_000L,
                syncState = SyncState.PENDING.name,
                updatedAt = 1_000L,
            ),
        )

        val syncApi = FakeSyncApi(
            pushResults = listOf(
                SyncPushItemResult(
                    localId = dao.store.getValue(localId).clientId,
                    flower = dto("srv-9", "2026-06-21T10:00:00Z"),
                    upload = PresignedUpload("https://upload", "PUT", 600),
                ),
            ),
        )
        val uploads = mutableListOf<Pair<String, File>>()
        val engine = SyncEngine(
            repository = repo,
            syncApi = syncApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { serverId, file -> uploads += serverId to file },
            lastSyncStore = FakeLastSync(),
            now = { 5_000L },
        )

        engine.push()

        assertEquals(1, syncApi.lastPushSize)
        assertEquals("srv-9", uploads.single().first)
        val synced = dao.store[localId]!!
        assertEquals("srv-9", synced.serverId)
        assertEquals(SyncState.SYNCED.name, synced.syncState)
    }

    /**
     * Le partage automatique s'applique à la fleur qui vient d'obtenir son id
     * serveur, et seulement après l'envoi de son image (sinon les amis verraient
     * une fleur sans photo).
     */
    @Test
    fun push_autoSharesCreatedFlowerAfterImageUpload() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val localId = dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = 1_000L,
                syncState = SyncState.PENDING.name,
                updatedAt = 1_000L,
            ),
        )
        val syncApi = FakeSyncApi(
            pushResults = listOf(
                SyncPushItemResult(
                    localId = dao.store.getValue(localId).clientId,
                    flower = dto("srv-9", "2026-06-21T10:00:00Z"),
                    upload = PresignedUpload("https://upload", "PUT", 600),
                ),
            ),
        )
        val events = mutableListOf<String>()
        val engine = SyncEngine(
            repository = repo,
            syncApi = syncApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { serverId, _ -> events += "upload:$serverId" },
            lastSyncStore = FakeLastSync(),
            autoShareFlower = { serverId -> events += "share:$serverId" },
            now = { 5_000L },
        )

        engine.push()

        assertEquals(listOf("upload:srv-9", "share:srv-9"), events)
    }

    /** Un partage automatique en échec ne doit pas faire échouer la sync. */
    @Test
    fun push_autoShareFailure_doesNotBreakSync() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val localId = dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = 1_000L,
                syncState = SyncState.PENDING.name,
                updatedAt = 1_000L,
            ),
        )
        val syncApi = FakeSyncApi(
            pushResults = listOf(
                SyncPushItemResult(
                    localId = dao.store.getValue(localId).clientId,
                    flower = dto("srv-9", "2026-06-21T10:00:00Z"),
                    upload = PresignedUpload("https://upload", "PUT", 600),
                ),
            ),
        )
        val engine = SyncEngine(
            repository = repo,
            syncApi = syncApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            autoShareFlower = { throw IllegalStateException("réseau") },
            now = { 5_000L },
        )

        engine.push()

        val synced = dao.store[localId]!!
        assertEquals("srv-9", synced.serverId)
        assertEquals(SyncState.SYNCED.name, synced.syncState)
    }

    @Test
    fun pull_appliesDeletesAndPersistsCursor() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val id = dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = 1_000L,
                serverId = "srv-1",
                syncState = SyncState.SYNCED.name,
                updatedAt = 1_000L,
            ),
        )
        val store = FakeLastSync()
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    flowers = emptyList(),
                    deletedIds = listOf("srv-1"),
                ),
            ),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = store,
            now = { 9_000L },
        )

        engine.pull()

        assertNotNull(dao.store[id]!!.deletedAt)
        assertEquals("2026-06-21T12:00:00Z", store.value)
    }

    @Test
    fun pull_insertsUnknownRemoteFlower() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    flowers = listOf(dto("srv-remote", "2026-06-21T11:00:00Z")),
                    deletedIds = emptyList(),
                ),
            ),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
        )

        engine.pull()

        val inserted = dao.store.values.single { it.serverId == "srv-remote" }
        assertEquals("", inserted.imagePath)
        assertEquals("https://x/srv-remote.jpg", inserted.remoteImageUrl)
        assertEquals(SyncState.SYNCED.name, inserted.syncState)
    }

    @Test
    fun pull_publishesEachReadyImageBeforeFetchingTheNext() = runBlocking {
        val dao = FakeDao()
        val first = dto("a", "2026-06-21T11:00:00Z")
        val second = first.copy(id = "b", takenAt = "2026-06-21T09:00:01Z")
        val steps = mutableListOf<Pair<Int, Int>>()
        val engine = SyncEngine(
            repository = FlowerRepository(dao),
            syncApi = FakeSyncApi(pullResponse = SyncPullResponse("t", listOf(first, second), emptyList())),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            cacheRemoteImage = { id, _ ->
                val expected = if (id == "a") emptyList() else listOf("/a")
                assertEquals(expected, dao.store.values.map { it.imagePath })
                "/$id"
            },
        )

        engine.pull { done, total -> steps += done to total }

        assertEquals(listOf(0 to 2, 1 to 2, 2 to 2), steps)
        assertEquals(listOf("/a", "/b"), dao.store.values.map { it.imagePath })
    }

    @Test
    fun pull_cachesRemoteImageLocally() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val cached = mutableListOf<Pair<String, String>>()
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    flowers = listOf(dto("srv-remote", "2026-06-21T11:00:00Z")),
                    deletedIds = emptyList(),
                ),
            ),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            // Simule un téléchargement réussi : retourne un chemin local stable.
            cacheRemoteImage = { serverId, url ->
                cached += serverId to url
                "/local/$serverId.img"
            },
        )

        engine.pull()

        // L'image distante a été téléchargée et imagePath pointe vers le fichier
        // local : l'affichage ne dépend plus de l'expiration de l'URL présignée.
        assertEquals(listOf("srv-remote" to "https://x/srv-remote.jpg"), cached)
        val inserted = dao.store.values.single { it.serverId == "srv-remote" }
        assertEquals("/local/srv-remote.img", inserted.imagePath)
    }

    @Test
    fun pull_keepsRemoteUrlWhenCacheFails() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    flowers = listOf(dto("srv-remote", "2026-06-21T11:00:00Z")),
                    deletedIds = emptyList(),
                ),
            ),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            // Échec de téléchargement (URL expirée, réseau) : on retombe sur l'URL.
            cacheRemoteImage = { _, _ -> null },
        )

        engine.pull()

        val inserted = dao.store.values.single { it.serverId == "srv-remote" }
        assertEquals("", inserted.imagePath)
        assertEquals("https://x/srv-remote.jpg", inserted.remoteImageUrl)
    }

    @Test
    fun pull_retainsDistinctServerIdsAtTheSameInstant() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        // takenAt du helper dto() = 2026-06-21T09:00:00Z.
        val takenAtMillis = java.time.Instant.parse("2026-06-21T09:00:00Z").toEpochMilli()
        // Capture locale déjà synchronisée (image présente) à cette date.
        dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = takenAtMillis,
                serverId = "srv-original",
                syncState = SyncState.SYNCED.name,
                updatedAt = takenAtMillis,
            ),
        )
        val flowersApi = FakeFlowersApi()
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    // Orphelin serveur : même date de capture, autre serverId.
                    flowers = listOf(dto("srv-orphan", "2026-06-21T11:00:00Z")),
                    deletedIds = emptyList(),
                ),
            ),
            flowersApi = flowersApi,
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
        )

        engine.pull()

        assertEquals(setOf("srv-original", "srv-orphan"), dao.store.values.map { it.serverId }.toSet())
        assertEquals(emptyList<String>(), flowersApi.deleted)
    }

    @Test
    fun pull_firstRestoreKeepsBothPicturesWithSameTimestamp() = runBlocking {
        val dao = FakeDao()
        val remote = FakeFlowersApi()
        val one = dto("a", "2026-06-21T11:00:00Z")
        val two = one.copy(id = "b", imageUrl = "https://x/b.jpg")
        SyncEngine(FlowerRepository(dao), FakeSyncApi(pullResponse =
            SyncPullResponse("t", listOf(one, two), emptyList())), remote, { _, _ -> },
            FakeLastSync(), { id, _ -> "/$id" }).pull()
        assertEquals(listOf("/a", "/b"), dao.store.values.map { it.imagePath })
        assertEquals(emptyList<String>(), remote.deleted)
    }

    @Test
    fun pull_retriesFailedMediaWithFreshUrlAndEmptyDelta() = runBlocking {
        val dao = FakeDao()
        val first = dto("a", "2026-06-21T11:00:00Z")
        val api = FakeSyncApi(pullResponse = SyncPullResponse("t", listOf(first), emptyList()))
        val remote = FakeFlowersApi().apply { fresh = first.copy(imageUrl = first.imageUrl + "?fresh") }
        val cache = mutableListOf<String>()
        val engine = SyncEngine(FlowerRepository(dao), api, remote, { _, _ -> }, FakeLastSync(),
            { _, url -> cache.add(url); if (url.endsWith("?fresh")) "/a" else null })
        engine.pull()
        assertEquals(listOf("a"), dao.pendingDownloads())
        api.pullResponse = SyncPullResponse("u", emptyList(), emptyList())
        engine.pull()
        assertEquals(listOf(first.imageUrl, first.imageUrl + "?fresh"), cache)
        assertEquals("/a", dao.store.values.single().imagePath)
        assertEquals(emptyList<String>(), dao.pendingDownloads())
    }

    @Test
    fun pull_refreshesChangedContentAndClearsTagsButIgnoresSignatureRotation() = runBlocking {
        val dao = FakeDao()
        val first = dto("a", "2026-06-21T11:00:00Z").copy(tags = listOf("iris"))
        val api = FakeSyncApi(pullResponse = SyncPullResponse("t", listOf(first), emptyList()))
        val cache = mutableListOf<String>()
        val engine = SyncEngine(FlowerRepository(dao), api, FakeFlowersApi(),
            { _, _ -> }, FakeLastSync(), { id, url ->
                cache.add(url)
                ImageCacher.remoteFileName(id, url)
            })
        engine.pull()
        val before = dao.store.values.single().imagePath
        val edited = first.copy(imageUrl = "https://x/edited.jpg?sig=1", tags = emptyList())
        api.pullResponse = SyncPullResponse("u", listOf(edited), emptyList())
        engine.pull()
        val after = dao.store.values.single()
        org.junit.Assert.assertNotEquals(before, after.imagePath)
        assertEquals(emptyList<String>(), after.tags)
        val renewed = edited.copy(imageUrl = "https://x/edited.jpg?sig=2")
        api.pullResponse = SyncPullResponse("v", listOf(renewed), emptyList())
        engine.pull()
        assertEquals(listOf(first.imageUrl, edited.imageUrl), cache)
        assertEquals(after.imagePath, ImageCacher.remoteFileName("a", renewed.imageUrl))
    }

    /**
     * Régression I11 : une capture locale poussée dont la réponse a été perdue
     * (serverId jamais enregistré) revient au pull avec son id serveur. On NE doit
     * PAS insérer un doublon fantôme — sinon le push suivant provoquerait une
     * collision UNIQUE(flowers.serverId). Le prochain push liera la capture.
     */
    @Test
    fun pull_doesNotDuplicateUnsyncedLocalCapture() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val takenAtMillis = java.time.Instant.parse("2026-06-21T09:00:00Z").toEpochMilli()
        // Capture locale PAS encore liée à son id serveur (push interrompu).
        val localId = dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = takenAtMillis,
                serverId = null,
                syncState = SyncState.PENDING.name,
                updatedAt = takenAtMillis,
            ),
        )
        val flowersApi = FakeFlowersApi()
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    // Même capture, désormais connue du serveur (même takenAt).
                    flowers = listOf(dto("srv-late", "2026-06-21T11:00:00Z").copy(
                        clientId = dao.store.getValue(localId).clientId,
                    )),
                    deletedIds = emptyList(),
                ),
            ),
            flowersApi = flowersApi,
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
        )

        engine.pull()

        // Aucun fantôme : une seule ligne, la capture d'origine, inchangée.
        assertEquals(1, dao.store.size)
        assertNull(dao.store[localId]!!.serverId)
        assertEquals("/p.jpg", dao.store[localId]!!.imagePath)
        // Rien n'est supprimé côté serveur (ce n'est pas un orphelin).
        assertEquals(emptyList<String>(), flowersApi.deleted)
    }

    @Test
    fun push_neverPurgesAnotherRowHoldingTheReturnedServerId() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val takenAtMillis = java.time.Instant.parse("2026-06-21T09:00:00Z").toEpochMilli()
        // Fantôme : ligne distante insérée (pas d'image locale), détient srv-dup.
        val phantomId = dao.insert(
            FlowerEntity(
                imagePath = "",
                createdAt = takenAtMillis,
                serverId = "srv-dup",
                syncState = SyncState.SYNCED.name,
                updatedAt = takenAtMillis,
            ),
        )
        // Capture réelle (image présente), pas encore liée.
        val captureId = dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = takenAtMillis,
                serverId = null,
                syncState = SyncState.PENDING.name,
                updatedAt = takenAtMillis,
            ),
        )
        val syncApi = FakeSyncApi(
            pushResults = listOf(
                SyncPushItemResult(
                    localId = dao.store.getValue(captureId).clientId,
                    // Le serveur (dédup sur clientId) renvoie l'id déjà détenu par le fantôme.
                    flower = dto("srv-dup", "2026-06-21T10:00:00Z"),
                    upload = PresignedUpload("https://upload", "PUT", 600),
                ),
            ),
        )
        val engine = SyncEngine(
            repository = repo,
            syncApi = syncApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            now = { 5_000L },
        )

        engine.push()
        assertEquals(SyncState.FAILED.name, dao.store.getValue(captureId).syncState)
        assertEquals("srv-dup", dao.store.getValue(phantomId).serverId)
        assertNull(dao.store.getValue(captureId).serverId)
        assertEquals("/p.jpg", dao.store.getValue(captureId).imagePath)
    }

    @Test
    fun pull_reconcilesKnownFlower() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val id = dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = 1_000L,
                serverId = "srv-2",
                notes = "ancien",
                syncState = SyncState.SYNCED.name,
            ),
        )
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    flowers = listOf(dto("srv-2", "2026-06-21T11:00:00Z").copy(notes = "neuf")),
                    deletedIds = emptyList(),
                ),
            ),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
        )

        engine.pull()

        assertEquals("neuf", dao.store[id]!!.notes)
        assertNull(dao.store[id]!!.deletedAt)
    }

    @Test
    fun push_updateCarriesSpeciesAndSpeciesId() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = 1_000L,
                serverId = "srv-up",
                species = "Rosa canina",
                speciesId = "sp-1",
                tags = listOf("jardin"),
                syncState = SyncState.PENDING.name,
                updatedAt = 1_000L,
            ),
        )
        val flowersApi = FakeFlowersApi()
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(),
            flowersApi = flowersApi,
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            now = { 5_000L },
        )

        engine.push()

        val body = flowersApi.lastUpdateBody!!
        assertEquals("Rosa canina", body.species)
        assertEquals("sp-1", body.speciesId)
        assertEquals(listOf("jardin"), body.tags)
    }

    @Test
    fun push_updateCarriesVisibilityAndFeedGps() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = 1_000L,
                serverId = "srv-vis",
                visibility = "friends",
                feedIncludeGps = false,
                syncState = SyncState.PENDING.name,
                updatedAt = 1_000L,
            ),
        )
        val flowersApi = FakeFlowersApi()
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(),
            flowersApi = flowersApi,
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            now = { 5_000L },
        )

        engine.push()

        val body = flowersApi.lastUpdateBody!!
        assertEquals("friends", body.visibility)
        assertEquals(false, body.feedIncludeGps)
    }

    @Test
    fun push_deletePropagated_thenPurgesLocalRow() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        // Fleur synchronisée puis supprimée localement (soft-delete, C3).
        val id = dao.insert(
            FlowerEntity(
                imagePath = "",
                createdAt = 1_000L,
                serverId = "srv-del",
                syncState = SyncState.PENDING.name,
                updatedAt = 2_000L,
                deletedAt = 2_000L,
            ),
        )
        val flowersApi = FakeFlowersApi()
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(),
            flowersApi = flowersApi,
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            now = { 5_000L },
        )

        engine.push()

        // La suppression a été poussée, puis la ligne locale purgée.
        assertEquals(listOf("srv-del"), flowersApi.deleted)
        assertNull(dao.store[id])
    }

    @Test
    fun push_delete404_alsoPurgesLocalRow() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val id = dao.insert(
            FlowerEntity(
                imagePath = "",
                createdAt = 1_000L,
                serverId = "srv-gone",
                syncState = SyncState.PENDING.name,
                updatedAt = 2_000L,
                deletedAt = 2_000L,
            ),
        )
        val flowersApi = FakeFlowersApi().apply {
            deleteResponse = retrofit2.Response.error(404, "".toResponseBody())
        }
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(),
            flowersApi = flowersApi,
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            now = { 5_000L },
        )

        engine.push()

        // Déjà supprimée côté serveur : même issue qu'un succès, la ligne part.
        assertNull(dao.store[id])
    }

    @Test
    fun push_deleteServerError_keepsLocalTombstoneForRetry() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val id = dao.insert(
            FlowerEntity(
                imagePath = "",
                createdAt = 1_000L,
                serverId = "srv-still-there",
                syncState = SyncState.PENDING.name,
                updatedAt = 2_000L,
                deletedAt = 2_000L,
            ),
        )
        val flowersApi = FakeFlowersApi().apply {
            deleteResponse = retrofit2.Response.error(500, "".toResponseBody())
        }
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(),
            flowersApi = flowersApi,
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            now = { 5_000L },
        )

        engine.push()

        // Le serveur n'a pas confirmé la suppression : conserver la tombe
        // locale empêche toute réapparition dans le dashboard et permet un retry.
        assertNotNull(dao.store[id])
        assertNotNull(dao.store[id]!!.deletedAt)
        assertEquals(SyncState.FAILED.name, dao.store[id]!!.syncState)
    }

    @Test
    fun push_imageUploadFailure_flagsPendingUpload_thenRetriesNextSync() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val localId = dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = 1_000L,
                syncState = SyncState.PENDING.name,
                updatedAt = 1_000L,
            ),
        )
        val syncApi = FakeSyncApi(
            pushResults = listOf(
                SyncPushItemResult(
                    localId = dao.store.getValue(localId).clientId,
                    flower = dto("srv-9", "2026-06-21T10:00:00Z"),
                    upload = PresignedUpload("https://upload", "PUT", 600),
                ),
            ),
        )
        var failUpload = true
        val uploads = mutableListOf<String>()
        val engine = SyncEngine(
            repository = repo,
            syncApi = syncApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { serverId, _ ->
                if (failUpload) error("réseau coupé") else uploads += serverId
            },
            lastSyncStore = FakeLastSync(),
            now = { 5_000L },
        )

        engine.push()

        // La fleur est synchronisée (serverId persisté) mais l'image, en échec,
        // est marquée en souffrance au lieu d'être perdue (I9).
        val afterFail = dao.store[localId]!!
        assertEquals("srv-9", afterFail.serverId)
        assertEquals(SyncState.SYNCED.name, afterFail.syncState)
        assertEquals(true, afterFail.imagePendingUpload)

        // Sync suivant, réseau rétabli : l'upload est retenté et le marqueur levé.
        failUpload = false
        engine.push()

        assertEquals(listOf("srv-9"), uploads)
        assertEquals(false, dao.store[localId]!!.imagePendingUpload)
    }

    @Test
    fun pull_doesNotOverwriteLocallyPendingFlower() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        // Édition locale non poussée (PENDING) : le pull ne doit pas l'écraser.
        val id = dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = 1_000L,
                serverId = "srv-2",
                notes = "édition locale",
                syncState = SyncState.PENDING.name,
                updatedAt = 2_000L,
            ),
        )
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    flowers = listOf(
                        dto("srv-2", "2026-06-21T11:00:00Z").copy(notes = "serveur"),
                    ),
                    deletedIds = emptyList(),
                ),
            ),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
        )

        engine.pull()

        // L'édition locale survit ; elle sera poussée (last-write-wins au push).
        assertEquals("édition locale", dao.store[id]!!.notes)
        assertEquals(SyncState.PENDING.name, dao.store[id]!!.syncState)
    }

    @Test
    fun push_concurrentEdit_keepsFlowerPendingButPersistsServerId() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val localId = dao.insert(
            FlowerEntity(
                imagePath = "/p.jpg",
                createdAt = 1_000L,
                notes = "v1",
                syncState = SyncState.PENDING.name,
                updatedAt = 1_000L,
            ),
        )
        // SyncApi qui simule une édition utilisateur PENDANT le push (entre la
        // lecture de la file et le markSynced).
        val racingSyncApi = object : SyncApi {
            override suspend fun pull(since: String?) =
                SyncPullResponse("t", emptyList(), emptyList())
            override suspend fun push(body: SyncPushRequest): List<SyncPushItemResult> {
                dao.store[localId] = dao.store[localId]!!.copy(
                    notes = "v2 (édition concurrente)",
                    updatedAt = 9_999L,
                    syncState = SyncState.PENDING.name,
                )
                return listOf(
                    SyncPushItemResult(
                        localId = dao.store.getValue(localId).clientId,
                        flower = dto("srv-9", "2026-06-21T10:00:00Z"),
                        upload = PresignedUpload("https://upload", "PUT", 600),
                    ),
                )
            }
        }
        val engine = SyncEngine(
            repository = repo,
            syncApi = racingSyncApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            now = { 5_000L },
        )

        engine.push()

        val after = dao.store[localId]!!
        // Le serverId est persisté (anti-doublon)…
        assertEquals("srv-9", after.serverId)
        // … mais l'édition concurrente n'est pas écrasée : la fleur reste
        // PENDING et sera poussée au prochain sync.
        assertEquals(SyncState.PENDING.name, after.syncState)
        assertEquals("v2 (édition concurrente)", after.notes)
        assertEquals(9_999L, after.updatedAt)
    }

    @Test
    fun pushAndPull_e2eeEncryptsPayloadAndGpsWithIdentityKeyPair() = runBlocking {
        val kp = com.florapin.app.crypto.CryptoEngine.generateIdentityKeyPair()
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val localId = dao.insert(
            FlowerEntity(
                imagePath = "",
                latitude = 45.75,
                longitude = 4.85,
                accuracyMeters = 5f,
                createdAt = 10_000L,
                notes = "Note secrète",
                species = "Rosa canina",
                tags = listOf("haie"),
                syncState = SyncState.PENDING.name,
                updatedAt = 10_000L,
            ),
        )
        var capturedPush: SyncPushRequest? = null
        val e2eeSyncApi = object : SyncApi {
            override suspend fun pull(since: String?): SyncPullResponse {
                val pushed = capturedPush!!.items.single()
                return SyncPullResponse(
                    serverTime = "2026-08-01T12:00:00Z",
                    flowers = listOf(
                        dto("srv-e2ee", "2026-08-01T12:00:00Z").copy(
                            notes = "",
                            species = null,
                            latitude = null,
                            longitude = null,
                            encryptionVersion = pushed.encryptionVersion!!,
                            encryptedPayload = pushed.encryptedPayload,
                            encryptedGps = pushed.encryptedGps,
                            wrappedContentKey = pushed.wrappedContentKey,
                            wrappedGpsKey = pushed.wrappedGpsKey,
                        ),
                    ),
                    deletedIds = emptyList(),
                )
            }
            override suspend fun push(body: SyncPushRequest): List<SyncPushItemResult> {
                capturedPush = body
                val item = body.items.single()
                return listOf(
                    SyncPushItemResult(
                        localId = item.localId,
                        flower = dto("srv-e2ee", "2026-08-01T12:00:00Z"),
                        upload = PresignedUpload("https://upload", "PUT", 600),
                    ),
                )
            }
        }
        val engine = SyncEngine(
            repository = repo,
            syncApi = e2eeSyncApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            identityKeyPairProvider = { kp },
        )

        engine.push()
        val sent = capturedPush!!.items.single()
        assertEquals(1, sent.encryptionVersion)
        assertEquals("", sent.notes)
        assertNull(sent.species)
        assertNull(sent.latitude)
        assertNotNull(sent.encryptedPayload)
        assertNotNull(sent.encryptedGps)
        assertNotNull(sent.wrappedContentKey)
        assertNotNull(sent.wrappedGpsKey)

        dao.store.clear()
        com.florapin.app.crypto.MediaKeyRegistry.clear()
        engine.pull()

        val pulled = dao.store.values.single()
        assertEquals(1, pulled.encryptionVersion)
        assertEquals("Note secrète", pulled.notes)
        assertEquals("Rosa canina", pulled.species)
        assertEquals(listOf("haie"), pulled.tags)
        assertEquals(45.75, pulled.latitude!!, 0.0001)
        assertEquals(4.85, pulled.longitude!!, 0.0001)
        assertNotNull(pulled.contentKeyB64)
        com.florapin.app.crypto.MediaKeyRegistry.clear()
        assertNotNull(localId)
    }

    @Test
    fun retryPendingImageUploads_clearsFlagWhenLocalFileIsMissing() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val id = dao.insert(
            FlowerEntity(
                imagePath = "/disparu/photo.webp",
                createdAt = 100L,
                serverId = "srv-missing",
                syncState = SyncState.SYNCED.name,
                imagePendingUpload = true,
            ),
        )
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ ->
                throw MissingLocalImageException("absent sur disque")
            },
            lastSyncStore = FakeLastSync(),
        )

        engine.push()

        assertEquals(false, dao.store[id]!!.imagePendingUpload)
    }

    @Test
    fun retryPendingImageUploads_keepsFlagOnTransientNetworkError() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val id = dao.insert(
            FlowerEntity(
                imagePath = "/local/photo.webp",
                createdAt = 100L,
                serverId = "srv-net",
                syncState = SyncState.SYNCED.name,
                imagePendingUpload = true,
            ),
        )
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ ->
                throw java.io.IOException("reseau coupe")
            },
            lastSyncStore = FakeLastSync(),
        )

        engine.push()

        assertEquals(true, dao.store[id]!!.imagePendingUpload)
    }

    @Test
    fun pull_retriesOn404SoftDeletesAndOn403ClearsPendingDownload() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val goneId = dao.insert(
            FlowerEntity(
                imagePath = "",
                createdAt = 100L,
                serverId = "srv-404",
                syncState = SyncState.SYNCED.name,
                mediaPendingDownload = true,
            ),
        )
        val forbiddenId = dao.insert(
            FlowerEntity(
                imagePath = "",
                createdAt = 200L,
                serverId = "srv-403",
                syncState = SyncState.SYNCED.name,
                mediaPendingDownload = true,
            ),
        )
        val flowersApi = object : FlowersApi by FakeFlowersApi() {
            override suspend fun get(id: String): FlowerDto {
                val code = if (id == "srv-404") 404 else 403
                throw retrofit2.HttpException(
                    retrofit2.Response.error<FlowerDto>(code, "".toResponseBody()),
                )
            }
        }
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse("t", emptyList(), emptyList()),
            ),
            flowersApi = flowersApi,
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            now = { 9_000L },
        )

        engine.pull()

        assertNotNull(dao.store[goneId]!!.deletedAt)
        assertEquals(false, dao.store[forbiddenId]!!.mediaPendingDownload)
        assertEquals(emptyList<String>(), dao.pendingDownloads())
    }

    @Test
    fun pull_permanentlyUnavailableMediaDoesNotRemainPendingDownload() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    flowers = listOf(dto("srv-missing-obj", "2026-06-21T11:00:00Z")),
                    deletedIds = emptyList(),
                ),
            ),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            cacheRemoteImageResult = { _, _ -> ImageCacheResult.RemoteObjectMissing },
        )

        engine.pull()

        assertEquals(false, dao.store.values.single().mediaPendingDownload)
        assertEquals(true, dao.store.values.single().remoteImageMissing)
        assertEquals(emptyList<String>(), dao.pendingDownloads())
    }

    @Test
    fun pull_e2eeFlowerWithoutAvailableKeyDoesNotRemainPendingDownload() = runBlocking {
        com.florapin.app.crypto.MediaKeyRegistry.clear()
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    flowers = listOf(
                        dto("srv-e2ee-locked", "2026-06-21T11:00:00Z").copy(
                            encryptionVersion = 1,
                            encryptedPayload = "cipher",
                            wrappedContentKey = "wrapped-for-other-key",
                        ),
                    ),
                    deletedIds = emptyList(),
                ),
            ),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            identityKeyPairProvider = { null },
        )

        engine.pull()

        assertEquals(false, dao.store.values.single().mediaPendingDownload)
        assertEquals(emptyList<String>(), dao.pendingDownloads())
    }

    @Test
    fun pushThenPull_doesNotRedownloadJustUploadedImageWhenRemoteUrlSaved() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val localId = dao.insert(
            FlowerEntity(
                imagePath = "/local/photo.webp",
                createdAt = 1_000L,
                syncState = SyncState.PENDING.name,
                updatedAt = 1_000L,
            ),
        )
        val uploadedUrl = "https://cdn.example/hash123.webp?sig=1"
        val renewedUrl = "https://cdn.example/hash123.webp?sig=2"
        val syncApi = FakeSyncApi(
            pushResults = listOf(
                SyncPushItemResult(
                    localId = dao.store.getValue(localId).clientId,
                    flower = dto("srv-up", "2026-06-21T10:00:00Z").copy(imageUrl = uploadedUrl),
                    upload = PresignedUpload("https://upload", "PUT", 600),
                ),
            ),
            pullResponse = SyncPullResponse(
                serverTime = "2026-06-21T12:00:00Z",
                flowers = listOf(dto("srv-up", "2026-06-21T10:00:00Z").copy(imageUrl = renewedUrl)),
                deletedIds = emptyList(),
            ),
        )
        var downloadCalls = 0
        val engine = SyncEngine(
            repository = repo,
            syncApi = syncApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { serverId, _ ->
                repo.updateRemoteMediaUrls(serverId, uploadedUrl, null)
            },
            lastSyncStore = FakeLastSync(),
            cacheRemoteImageResult = { _, _ ->
                downloadCalls++
                ImageCacheResult.TransientFailure
            },
            now = { 5_000L },
        )

        engine.sync()

        assertEquals(0, downloadCalls)
        assertEquals(false, dao.store[localId]!!.mediaPendingDownload)
        assertEquals(emptyList<String>(), dao.pendingDownloads())
    }

    @Test
    fun push_deletedResultPurgesLocalCaptureWithoutBlockingBatch() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val deletedLocalId = dao.insert(
            FlowerEntity(
                imagePath = "/photos/deleted.webp",
                createdAt = 1_000L,
                syncState = SyncState.PENDING.name,
                updatedAt = 1_000L,
            ),
        )
        val validLocalId = dao.insert(
            FlowerEntity(
                imagePath = "",
                createdAt = 2_000L,
                syncState = SyncState.PENDING.name,
                updatedAt = 2_000L,
            ),
        )
        val deletedFiles = mutableListOf<String>()
        val uploaded = mutableListOf<String>()
        val shared = mutableListOf<String>()
        val syncApi = FakeSyncApi(
            pushResults = listOf(
                SyncPushItemResult(
                    localId = dao.store.getValue(deletedLocalId).clientId,
                    flower = dto("srv-deleted", "2026-06-21T10:00:00Z"),
                    upload = PresignedUpload("https://upload", "PUT", 600),
                    deleted = true,
                ),
                SyncPushItemResult(
                    localId = dao.store.getValue(validLocalId).clientId,
                    flower = dto("srv-ok", "2026-06-21T10:00:01Z"),
                    upload = PresignedUpload("https://upload", "PUT", 600),
                ),
            ),
        )
        val engine = SyncEngine(
            repository = repo,
            syncApi = syncApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { id, _ -> uploaded += id },
            lastSyncStore = FakeLastSync(),
            autoShareFlower = { id -> shared += id },
            deleteUnusedFile = { path -> deletedFiles += path },
        )

        engine.push()

        assertNull(dao.store[deletedLocalId])
        assertEquals(listOf("/photos/deleted.webp"), deletedFiles)
        assertEquals(emptyList<String>(), uploaded)
        assertEquals(listOf("srv-ok"), shared)
        assertEquals("srv-ok", dao.store.getValue(validLocalId).serverId)
        assertEquals(SyncState.SYNCED.name, dao.store.getValue(validLocalId).syncState)
    }

    @Test
    fun push_legacyCollisionRegeneratesUuidWithoutBlockingOtherItems() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val takenAtA = java.time.Instant.parse("2026-06-21T09:00:00Z").toEpochMilli()
        val takenAtB = java.time.Instant.parse("2026-06-21T09:05:00Z").toEpochMilli()
        val legacyId = dao.insert(
            FlowerEntity(
                clientId = "1",
                imagePath = "/photos/legacy.webp",
                createdAt = takenAtB,
                syncState = SyncState.PENDING.name,
                updatedAt = takenAtB,
            ),
        )
        val otherId = dao.insert(
            FlowerEntity(
                imagePath = "",
                createdAt = takenAtB + 1_000L,
                syncState = SyncState.PENDING.name,
                updatedAt = takenAtB + 1_000L,
            ),
        )
        val syncApi = FakeSyncApi(
            pushResults = listOf(
                SyncPushItemResult(
                    localId = "1",
                    flower = dto("srv-old", "2026-06-21T09:00:00Z"),
                    upload = PresignedUpload("https://upload", "PUT", 600),
                ),
                SyncPushItemResult(
                    localId = dao.store.getValue(otherId).clientId,
                    flower = dto("srv-other", "2026-06-21T09:05:01Z"),
                    upload = PresignedUpload("https://upload", "PUT", 600),
                ),
            ),
        )
        val engine = SyncEngine(
            repository = repo,
            syncApi = syncApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
        )

        engine.push()

        val legacy = dao.store.getValue(legacyId)
        assertEquals(SyncState.FAILED.name, legacy.syncState)
        assertNull(legacy.serverId)
        assertEquals("/photos/legacy.webp", legacy.imagePath)
        org.junit.Assert.assertNotEquals("1", legacy.clientId)
        assertEquals("srv-other", dao.store.getValue(otherId).serverId)
        assertEquals(SyncState.SYNCED.name, dao.store.getValue(otherId).syncState)
        assertNotNull(takenAtA)
    }

    @Test
    fun push_chunkHttp409FallsBackPerItemAndIsolatesConflict() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val badId = dao.insert(
            FlowerEntity(
                imagePath = "",
                createdAt = 1_000L,
                syncState = SyncState.PENDING.name,
                updatedAt = 1_000L,
            ),
        )
        val goodId = dao.insert(
            FlowerEntity(
                imagePath = "",
                createdAt = 2_000L,
                syncState = SyncState.PENDING.name,
                updatedAt = 2_000L,
            ),
        )
        val badClientId = dao.store.getValue(badId).clientId
        val conflictApi = object : SyncApi {
            override suspend fun pull(since: String?) =
                SyncPullResponse("t", emptyList(), emptyList())
            override suspend fun push(body: SyncPushRequest): List<SyncPushItemResult> {
                if (body.items.any { it.localId == badClientId }) {
                    throw retrofit2.HttpException(
                        retrofit2.Response.error<Any>(409, "".toResponseBody(null)),
                    )
                }
                return body.items.map { item ->
                    SyncPushItemResult(
                        localId = item.localId,
                        flower = dto("srv-good", "2026-06-21T10:00:00Z"),
                        upload = PresignedUpload("https://upload", "PUT", 600),
                    )
                }
            }
        }
        val engine = SyncEngine(
            repository = repo,
            syncApi = conflictApi,
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
        )

        engine.push()

        assertEquals(SyncState.FAILED.name, dao.store.getValue(badId).syncState)
        assertNull(dao.store.getValue(badId).serverId)
        assertEquals(SyncState.SYNCED.name, dao.store.getValue(goodId).syncState)
        assertEquals("srv-good", dao.store.getValue(goodId).serverId)
    }

    @Test
    fun pull_cleansReplacedAndRemotelyDeletedFiles() = runBlocking {
        val dao = FakeDao()
        val repo = FlowerRepository(dao)
        val replacedId = dao.insert(
            FlowerEntity(
                serverId = "srv-replace",
                imagePath = "/photos/old-cover.webp",
                remoteImageUrl = "https://cdn.example/v1.webp?sig=1",
                createdAt = 1_000L,
                syncState = SyncState.SYNCED.name,
                updatedAt = 1_000L,
            ),
        )
        val deletedId = dao.insert(
            FlowerEntity(
                serverId = "srv-gone",
                imagePath = "/photos/gone-cover.webp",
                createdAt = 2_000L,
                syncState = SyncState.SYNCED.name,
                updatedAt = 2_000L,
            ),
        )
        val deletedFiles = mutableListOf<String>()
        val engine = SyncEngine(
            repository = repo,
            syncApi = FakeSyncApi(
                pullResponse = SyncPullResponse(
                    serverTime = "2026-06-21T12:00:00Z",
                    flowers = listOf(
                        dto("srv-replace", "2026-06-21T11:00:00Z")
                            .copy(imageUrl = "https://cdn.example/v2.webp?sig=2"),
                    ),
                    deletedIds = listOf("srv-gone"),
                ),
            ),
            flowersApi = FakeFlowersApi(),
            uploadFlowerImage = { _, _ -> },
            lastSyncStore = FakeLastSync(),
            cacheRemoteImageResult = { _, _ -> ImageCacheResult.Cached("/photos/new-cover.webp") },
            deleteUnusedFile = { path -> deletedFiles += path },
        )

        engine.pull()

        assertEquals("/photos/new-cover.webp", dao.store.getValue(replacedId).imagePath)
        assertEquals("", dao.store.getValue(deletedId).imagePath)
        assertEquals(false, dao.store.getValue(deletedId).mediaPendingDownload)
        assertEquals(listOf("/photos/old-cover.webp", "/photos/gone-cover.webp"), deletedFiles)
    }
}
