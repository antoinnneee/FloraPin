package com.florapin.desktop.core

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.crypto.MediaKeyRegistry
import java.io.File
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.skia.Image as SkiaImage

/**
 * Téléchargement, déchiffrement (`FPE1`), mise en cache et décodage des images.
 */
object ImageStore {

    private const val MEMORY_BUDGET_BYTES = 512L * 1024 * 1024
    private const val DISK_BUDGET_BYTES = 2L * 1024 * 1024 * 1024

    private val memory = LinkedHashMap<String, ImageBitmap>(64, 0.75f, true)
    private var memoryBytes = 0L
    private val memoryLock = Any()

    private val inFlight = mutableMapOf<String, Mutex>()
    private val inFlightLock = Any()

    private val client: OkHttpClient get() = DesktopNetwork.contentClient

    internal var cacheDir: File = DesktopConfig.imageCacheDir

    suspend fun load(url: String): ImageBitmap? {
        val key = cacheKey(url)
        synchronized(memoryLock) { memory[key] }?.let { return it }

        val file = fetch(url) ?: return null
        val bitmap = withContext(Dispatchers.Default) { decode(file) } ?: return null
        remember(key, bitmap)
        return bitmap
    }

    suspend fun fetch(url: String): File? {
        val key = cacheKey(url)
        val file = File(cacheDir, key)
        if (file.isFile && file.length() > 0) return file

        val mutex = synchronized(inFlightLock) { inFlight.getOrPut(key) { Mutex() } }
        return mutex.withLock {
            if (file.isFile && file.length() > 0) return@withLock file
            val downloaded = withContext(Dispatchers.IO) { download(url, file) }
            synchronized(inFlightLock) { inFlight.remove(key) }
            if (downloaded) file else null
        }
    }

    fun peek(url: String): ImageBitmap? =
        synchronized(memoryLock) { memory[cacheKey(url)] }

    private fun download(url: String, target: File): Boolean = runCatching {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return false
            val body = response.body ?: return false
            val rawBytes = body.bytes()
            val plainBytes = if (CryptoEngine.isEncryptedBlob(rawBytes)) {
                val aesKey = MediaKeyRegistry.keyForUrl(url) ?: return false
                CryptoEngine.decryptBlob(rawBytes, aesKey, CryptoEngine.AAD_MEDIA)
            } else {
                rawBytes
            }
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.part")
            tmp.writeBytes(plainBytes)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }
    }.getOrDefault(false).also { if (it) trimDiskCache() }

    private fun decode(file: File): ImageBitmap? = runCatching {
        SkiaImage.makeFromEncoded(file.readBytes()).toComposeImageBitmap()
    }.getOrNull()

    private fun remember(key: String, bitmap: ImageBitmap) {
        val weight = bitmap.width.toLong() * bitmap.height.toLong() * 4
        synchronized(memoryLock) {
            memory[key] = bitmap
            memoryBytes += weight
            val iterator = memory.entries.iterator()
            while (memoryBytes > MEMORY_BUDGET_BYTES && iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key == key) continue
                memoryBytes -= entry.value.width.toLong() * entry.value.height.toLong() * 4
                iterator.remove()
            }
        }
    }

    /**
     * Clé stable : empreinte du chemin de l'URL, signature de téléchargement
     * exclue. Les blobs `.enc` chiffrés une fois déchiffrés deviennent des
     * WebP locaux (`.webp`).
     */
    internal fun cacheKey(url: String): String {
        val path = runCatching { URI(url).path }.getOrNull() ?: url.substringBefore('?')
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(path.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val rawExt = path.substringAfterLast('.', "").take(5)
            .filter { it.isLetterOrDigit() }
            .lowercase()
        val extension = if (rawExt == "enc") "webp" else rawExt
        return if (extension.isEmpty()) digest else "$digest.$extension"
    }

    private fun trimDiskCache() {
        runCatching {
            val files = cacheDir.listFiles()?.filter { it.isFile } ?: return
            var total = files.sumOf { it.length() }
            if (total <= DISK_BUDGET_BYTES) return
            files.sortedBy { it.lastModified() }.forEach { file ->
                if (total <= DISK_BUDGET_BYTES) return
                total -= file.length()
                file.delete()
            }
        }
    }

    fun clearDiskCache(): Long {
        val files = cacheDir.listFiles()?.filter { it.isFile } ?: return 0
        val freed = files.sumOf { it.length() }
        files.forEach { it.delete() }
        synchronized(memoryLock) {
            memory.clear()
            memoryBytes = 0
        }
        return freed
    }

    fun diskCacheBytes(): Long =
        cacheDir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0
}
