package com.florapin.app.detail

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.florapin.app.capture.PhotoStorage
import com.florapin.app.capture.readBounds
import com.florapin.app.data.FloraDatabase
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.PhotoEntity
import com.florapin.app.data.SyncState
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GalleryPhotoEnhancementTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val sandbox = Files.createTempDirectory(app.cacheDir.toPath(), "edit-photo-test-").toFile()
    private val context = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getCacheDir(): File = sandbox
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            app.getSharedPreferences("${sandbox.name}-$name", mode)
    }
    private val photoDir = File(sandbox, "photos").apply { mkdirs() }
    private val db = Room.inMemoryDatabaseBuilder(app, FloraDatabase::class.java).build()
    private val editor = GalleryPhotoEnhancement(context) {
        GalleryPhotoEnhancement.LocalGallery("alice", db, photoDir)
    }

    @After
    fun tearDown() {
        db.close()
        app.deleteSharedPreferences("${sandbox.name}-florapin_sync")
        sandbox.deleteRecursively()
    }

    @Test
    fun decliningLeavesTheOriginalAndCleansTheComparison() = runBlocking {
        val original = samplePhoto("cover.jpg")
        val initial = original.readBytes()
        val flowerId = db.flowerDao().insert(FlowerEntity(imagePath = original.path, createdAt = 1L))
        lateinit var preview: PhotoComparison
        val saved = editor.edit(EditablePhoto(flowerId)) { comparison ->
            preview = comparison
            assertEquals(original.path, db.flowerDao().getById(flowerId)?.imagePath)
            assertTrue(initial.contentEquals(comparison.original.readBytes()))
            assertEquals(256, readBounds(comparison.improved).outWidth)
            assertEquals(192, readBounds(comparison.improved).outHeight)
            false
        }

        assertFalse(saved)
        assertFalse(preview.improved.exists())
        assertFalse(preview.original.exists())
        assertEquals(original.path, db.flowerDao().getById(flowerId)?.imagePath)
        assertTrue(initial.contentEquals(original.readBytes()))
    }

    @Test
    fun acceptingReplacesTheSelectedPhotoAndQueuesItsUpdate() = runBlocking {
        val original = samplePhoto("shared.jpg")
        val flowerId = db.flowerDao().insert(FlowerEntity(imagePath = original.path, createdAt = 1L))
        val photoId = db.photoDao().insert(PhotoEntity(
            flowerLocalId = flowerId,
            serverId = "photo-server",
            imagePath = original.path,
            syncState = SyncState.SYNCED.name,
        ))

        lateinit var approved: ByteArray
        assertTrue(editor.edit(EditablePhoto(flowerId, photoId)) {
            approved = it.improved.readBytes()
            true
        })

        val photo = checkNotNull(db.photoDao().getById(photoId))
        assertEquals("photo-server", photo.serverId)
        assertTrue(photo.imagePendingUpload)
        assertNotEquals(original.path, photo.imagePath)
        assertTrue(approved.contentEquals(File(photo.imagePath).readBytes()))
        assertEquals("image/webp", readBounds(File(photo.imagePath)).outMimeType)
        assertTrue(PhotoStorage.thumbnailFileFor(File(photo.imagePath)).isFile)
        assertEquals(original.path, db.flowerDao().getById(flowerId)?.imagePath)
        assertTrue(original.isFile)
    }

    @Test
    fun acceptingReplacesAnUnsharedCoverWithoutChangingItsObservation() = runBlocking {
        val original = samplePhoto("cover.jpg")
        val initial = FlowerEntity(
            imagePath = original.path,
            createdAt = 1L,
            notes = "Lieu de collecte",
            serverId = "flower-server",
            syncState = SyncState.SYNCED.name,
        )
        val flowerId = db.flowerDao().insert(initial)

        assertTrue(editor.edit(EditablePhoto(flowerId)) { true })

        val current = checkNotNull(db.flowerDao().getById(flowerId))
        assertNotEquals(original.path, current.imagePath)
        assertEquals(initial.copy(id = flowerId, imagePath = current.imagePath, imagePendingUpload = true), current)
        assertFalse(original.exists())
    }

    private fun samplePhoto(name: String): File {
        val file = File(photoDir, name)
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.rgb(38, 163, 72))
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        } finally {
            bitmap.recycle()
        }
        return file
    }
}
