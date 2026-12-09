package com.florapin.app.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.florapin.app.network.auth.SessionManager
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalSessionDataCleanerTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val sandbox = Files.createTempDirectory(app.cacheDir.toPath(), "account-purge-").toFile()
    private val preferences = mutableSetOf<String>()
    private val databases = mutableMapOf<String, FloraDatabase>()
    private val context = object : ContextWrapper(app) {
        override fun getFilesDir(): File = File(sandbox, "files").apply { mkdirs() }
        override fun getCacheDir(): File = File(sandbox, "cache").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val isolatedName = "${sandbox.name}-$name"
            preferences += isolatedName
            return app.getSharedPreferences(isolatedName, mode)
        }
    }

    @After
    fun tearDown() {
        for ((name, database) in databases) {
            database.close()
            app.deleteDatabase(name)
        }
        preferences.forEach(app::deleteSharedPreferences)
        sandbox.deleteRecursively()
    }

    @Test
    fun purgesOnlyTheDeletedAccountEvenWithReferencesToAnotherGallery() = runBlocking {
        val deletedId = UUID.randomUUID().toString()
        val keptId = UUID.randomUUID().toString()
        val deleted = AccountStorage.forAccount(deletedId, null)
        val kept = AccountStorage.forAccount(keptId, null)
        val photoA = fixture(deleted.photosDir(context), "photo-A")
        val savedA = fixture(deleted.savedPhotosDir(context), "favori-A")
        val cacheA = fixture(deleted.imageCacheDir(context), "cache-A")
        val photoB = fixture(kept.photosDir(context), "photo-B")
        val savedB = fixture(kept.savedPhotosDir(context), "favori-B")
        val cacheB = fixture(kept.imageCacheDir(context), "cache-B")

        val deletedDb = database(deleted)
        val keptDb = database(kept)
        val deletedFlower = deletedDb.flowerDao().insert(FlowerEntity(imagePath = photoA.path, createdAt = 1L))
        val keptFlower = keptDb.flowerDao().insert(FlowerEntity(imagePath = photoB.path, createdAt = 1L))
        deletedDb.savedFlowerDao().insert(SavedFlowerEntity(serverId = "a", imagePath = savedB.path, savedAt = 1L))
        keptDb.savedFlowerDao().insert(SavedFlowerEntity(serverId = "b", imagePath = savedB.path, savedAt = 1L))
        deletedDb.badgeDao().upsertAll(listOf(BadgeEntity("badge-a", 1, 1L)))
        keptDb.badgeDao().upsertAll(listOf(BadgeEntity("badge-b", 1, 1L)))
        val prefsA = context.getSharedPreferences(deleted.name("florapin_comment_drafts"), Context.MODE_PRIVATE)
        val prefsB = context.getSharedPreferences(kept.name("florapin_comment_drafts"), Context.MODE_PRIVATE)
        prefsA.edit().putString("draft", "A").commit()
        prefsB.edit().putString("draft", "B").commit()
        Files.createSymbolicLink(File(deleted.photosDir(context), "autre-galerie").toPath(), kept.photosDir(context).toPath())

        val cleaner = LocalSessionDataCleaner(context, legacyOwnerId = null)
        SessionManager.storageLock.withLock {
            cleaner.clearLocalData(deletedId)
            cleaner.clearLocalData(deletedId) // Une reprise peut terminer sans rien retirer de plus.
        }

        assertFalse(photoA.exists())
        assertFalse(savedA.exists())
        assertFalse(cacheA.exists())
        assertFalse(deleted.photosDir(context).exists())
        assertNull(deletedDb.flowerDao().getById(deletedFlower))
        assertTrue(deletedDb.savedFlowerDao().all().isEmpty())
        assertEquals(0, deletedDb.badgeDao().count())
        assertTrue(prefsA.all.isEmpty())
        assertEquals("photo-B", photoB.readText())
        assertEquals("favori-B", savedB.readText())
        assertEquals("cache-B", cacheB.readText())
        assertEquals(photoB.path, keptDb.flowerDao().getById(keptFlower)?.imagePath)
        assertEquals(savedB.path, keptDb.savedFlowerDao().all().single().imagePath)
        assertEquals(1, keptDb.badgeDao().count())
        assertEquals("B", prefsB.getString("draft", null))
    }

    @Test
    fun deletingAnotherAccountLeavesTheLegacyPhotoDirectoryAndDeviceSettingIntact() = runBlocking {
        val deletedId = UUID.randomUUID().toString()
        val legacyId = UUID.randomUUID().toString()
        val deleted = AccountStorage.forAccount(deletedId, legacyId)
        val legacy = AccountStorage.forAccount(legacyId, legacyId)
        val removedPhoto = fixture(deleted.photosDir(context), "photo-A")
        val legacyPhoto = fixture(legacy.photosDir(context), "historique-B")
        val deviceSync = context.getSharedPreferences("florapin_sync", Context.MODE_PRIVATE)
        deviceSync.edit().putBoolean("sync_enabled", true).putString("last_sync_at", "B").commit()

        SessionManager.storageLock.withLock {
            LocalSessionDataCleaner(context, legacyOwnerId = legacyId).clearLocalData(deletedId)
        }

        assertFalse(removedPhoto.exists())
        assertEquals("historique-B", legacyPhoto.readText())
        assertTrue(deviceSync.getBoolean("sync_enabled", false))
        assertEquals("B", deviceSync.getString("last_sync_at", null))
    }

    private fun database(storage: AccountStorage): FloraDatabase =
        FloraDatabase.getInstance(context, storage).also { databases[storage.name(FloraDatabase.DB_NAME)] = it }

    private fun fixture(directory: File, content: String): File {
        directory.mkdirs()
        return File(directory, "fixture.webp").apply { writeText(content) }
    }
}
