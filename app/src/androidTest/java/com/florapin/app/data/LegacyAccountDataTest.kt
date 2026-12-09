package com.florapin.app.data

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.file.Files
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegacyAccountDataTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val directory = Files.createTempDirectory(app.cacheDir.toPath(), "legacy-gallery-test-").toFile()
    private val context = object : ContextWrapper(app) {
        override fun getDatabasePath(name: String): File = File(directory, name)
    }

    @After
    fun cleanUp() {
        directory.deleteRecursively()
    }

    @Test
    fun preservesALibraryConsistentWithThePreviousAccount() {
        createLibrary(captureDate = "2026-12-07T10:00:00Z", ownerId = null)

        assertEquals("alice", LegacyAccountData.owner(context, null, "alice", "2026-12-01T10:00:00Z"))
    }

    @Test
    fun retainsUnattributedPhotosOutsideARecentlyCreatedAccount() {
        createLibrary(captureDate = "2026-12-07T10:00:00Z", ownerId = null)

        assertNull(LegacyAccountData.owner(context, "bob", "bob", "2026-12-09T10:00:00Z"))
    }

    @Test
    fun doesNotAssignAnExplicitlyForeignLibraryToTheCurrentAccount() {
        createLibrary(captureDate = "2026-12-09T10:00:00Z", ownerId = "alice")

        assertNull(LegacyAccountData.owner(context, "bob", "bob", "2026-12-01T10:00:00Z"))
    }

    private fun createLibrary(captureDate: String, ownerId: String?) {
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(FloraDatabase.DB_NAME), null).use { db ->
            db.execSQL("CREATE TABLE flowers (createdAt INTEGER NOT NULL, ownerId TEXT, sharedAlbumCopy INTEGER NOT NULL)")
            db.execSQL(
                "INSERT INTO flowers VALUES (?, ?, 0)",
                arrayOf<Any?>(Instant.parse(captureDate).toEpochMilli(), ownerId),
            )
        }
    }
}
