package com.florapin.app.sync

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.crypto.MediaKeyRegistry
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Un échec conserve la copie locale et sera repris au prochain passage. */
internal suspend fun resolveRemoteImage(
    id: String,
    url: String,
    previousUrl: String?,
    path: String,
    uploading: Boolean,
    cache: suspend (String, String) -> String?,
): String? {
    if (uploading || url.isBlank()) return path
    if (path.isNotEmpty() &&
        (previousUrl.isNullOrBlank() || previousUrl.substringBefore('?') == url.substringBefore('?'))
    ) return path
    return cache(id, url)
}

/**
 * Met en cache localement les images de fleurs/photos tirées du serveur.
 *
 * Si le blob distant commence par l'en-tête chiffré `FPE1`, déchiffre avec la
 * clé enregistrée dans [MediaKeyRegistry] (ou [contentKey] explicite) avant
 * l'écriture sur disque dans le stockage privé.
 */
class ImageCacher(
    private val client: OkHttpClient,
    /** Répertoire de stockage privé des images (cf. PhotoStorage.photosDir). */
    private val targetDir: File,
) {
    /**
     * Télécharge [url] vers un fichier local nommé d'après [key] (id serveur).
     * Retourne le chemin absolu du fichier, ou null si le téléchargement échoue.
     */
    suspend fun cache(
        key: String,
        url: String,
        contentKey: ByteArray? = null,
    ): String? = withContext(Dispatchers.IO) {
        val target = File(targetDir.apply { mkdirs() }, remoteFileName(key, url))
        // Déjà en cache (fichier non vide et déchiffré) : rien à retélécharger.
        if (target.exists() && target.length() > 0L) return@withContext target.absolutePath
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val rawBytes = response.body?.bytes() ?: return@withContext null
                val plainBytes = if (CryptoEngine.isEncryptedBlob(rawBytes)) {
                    val aesKey = contentKey ?: MediaKeyRegistry.keyForUrl(url)
                        ?: return@withContext null
                    CryptoEngine.decryptBlob(rawBytes, aesKey, CryptoEngine.AAD_MEDIA)
                } else {
                    rawBytes
                }
                if (plainBytes.isEmpty()) return@withContext null
                val temporary = File.createTempFile("download-", ".tmp", targetDir)
                try {
                    temporary.writeBytes(plainBytes)
                    Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                } finally {
                    temporary.delete()
                }
            }
            if (target.length() > 0L) target.absolutePath else null
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        /** MinIO adresse les objets par contenu. Une nouvelle signature ne change pas l'objet. */
        internal fun remoteFileName(key: String, url: String): String {
            val revision = MessageDigest.getInstance("SHA-256")
                .digest(url.substringBefore('?').toByteArray())
                .joinToString("") { "%02x".format(it) }
            return "REMOTE_${key}_$revision.img"
        }

        /**
         * Télécharge [url], déchiffre si `FPE1` avec [contentKey] (ou
         * [MediaKeyRegistry]), et décode en [Bitmap].
         */
        fun downloadBitmap(
            url: String,
            timeoutMs: Long = 2_500L,
            contentKey: ByteArray? = null,
        ): Bitmap? {
            val client = OkHttpClient.Builder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
            return try {
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) return null
                    val rawBytes = response.body?.bytes() ?: return null
                    val plainBytes = if (CryptoEngine.isEncryptedBlob(rawBytes)) {
                        val aesKey = contentKey ?: MediaKeyRegistry.keyForUrl(url)
                            ?: return null
                        CryptoEngine.decryptBlob(rawBytes, aesKey, CryptoEngine.AAD_MEDIA)
                    } else {
                        rawBytes
                    }
                    BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size)
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}
