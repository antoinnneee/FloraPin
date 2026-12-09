package com.florapin.app.profile

import android.content.Context
import android.net.Uri
import android.os.StrictMode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.florapin.app.data.AccountStorage
import com.florapin.app.data.FloraDatabase
import com.florapin.app.data.FlowerEntity
import com.florapin.app.geo.RegionResolver
import java.io.File
import java.util.UUID
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 28)
class ProfileBackgroundWorkTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun profileBackupRoundTripAvoidsMainThreadDiskAccess() = runBlocking {
        val source = AccountStorage.forAccount(UUID.randomUUID().toString(), null)
        val target = AccountStorage.forAccount(UUID.randomUUID().toString(), null)
        val sourceDao = FloraDatabase.getInstance(context, source).flowerDao()
        val targetDao = FloraDatabase.getInstance(context, target).flowerDao()
        val image = File.createTempFile("photo", ".webp", context.cacheDir)
        val archive = File.createTempFile("backup", ".zip", context.cacheDir)
        val bytes = byteArrayOf(21, 12, 72)
        try {
            image.writeBytes(bytes)
            sourceDao.insert(FlowerEntity(imagePath = image.absolutePath, createdAt = 123L))
            withoutMainThreadDiskAccess {
                val exported = ProfileBackup.from(context, source).export(Uri.fromFile(archive))
                assertEquals(1, exported.imageFiles)
                val imported = ProfileBackup.from(context, target).import(Uri.fromFile(archive))
                assertEquals(1, imported.flowersAdded)
            }
            val restored = File(targetDao.allActive().single().imagePath)
            assertEquals(target.photosDir(context).absolutePath, restored.parent)
            assertArrayEquals(bytes, restored.readBytes())
            assertEquals(image.absolutePath, sourceDao.allActive().single().imagePath)
        } finally {
            targetDao.deleteAll()
            sourceDao.deleteAll()
            File(target.photosDir(context), image.name).delete()
            image.delete()
            archive.delete()
        }
    }

    @Test
    fun concurrentRegionRequestsShareOneResolverWithoutMainThreadReads() = runBlocking {
        val resolvers = withoutMainThreadDiskAccess {
            coroutineScope {
                List(4) { async { RegionResolver.fromAssets(context) } }.awaitAll()
            }
        }
        assertTrue(resolvers.first().regionCount > 0)
        resolvers.forEach { assertSame(resolvers.first(), it) }
        assertSame(resolvers.first(), RegionResolver.fromAssets(context))
    }

    private suspend fun <T> withoutMainThreadDiskAccess(action: suspend () -> T): T =
        withContext(Dispatchers.Main) {
            val violations = mutableListOf<String>()
            val initial = StrictMode.getThreadPolicy()
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder(initial)
                    .detectDiskReads()
                    .detectDiskWrites()
                    .penaltyListener(Executor { it.run() }) { violations += it.javaClass.simpleName }
                    .build(),
            )
            try {
                action().also { assertTrue(violations.toString(), violations.isEmpty()) }
            } finally {
                StrictMode.setThreadPolicy(initial)
            }
        }
}
