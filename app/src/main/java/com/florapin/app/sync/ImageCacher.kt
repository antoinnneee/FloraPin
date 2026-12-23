package com.florapin.app.sync

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.crypto.MediaKeyRegistry
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Issue d'une tentative de mise en cache d'une image distante. */
sealed interface ImageCacheResult {
    data class Cached(val path: String) : ImageCacheResult

    /** Objet distant absent (404/410 lors de la lecture du média). */
    data object RemoteObjectMissing : ImageCacheResult

    /** Média illisible ; ne prouve pas que l’objet a disparu. */
    data object PermanentlyUnavailable : ImageCacheResult

    /** Échec transitoire (réseau, 5xx, 403 d'URL présignée expirée…) : à retenter. */
    data object TransientFailure : ImageCacheResult
}

/** Un échec transitoire conserve la copie locale et sera repris au prochain passage. */
internal suspend fun resolveRemoteImageResult(
    id: String,
    url: String,
    previousUrl: String?,
    path: String,
    uploading: Boolean,
    cache: suspend (String, String) -> ImageCacheResult,
): ImageCacheResult {
    if (uploading || url.isBlank()) return ImageCacheResult.Cached(path)
    if (path.isNotEmpty() &&
        (previousUrl.isNullOrBlank() || previousUrl.substringBefore('?') == url.substringBefore('?'))
    ) return ImageCacheResult.Cached(path)
    return cache(id, url)
}

/** Un échec conserve la copie locale et sera repris au prochain passage. */
internal suspend fun resolveRemoteImage(
    id: String,
    url: String,
    previousUrl: String?,
    path: String,
    uploading: Boolean,
    cache: suspend (String, String) -> String?,
): String? = (resolveRemoteImageResult(id, url, previousUrl, path, uploading) { key, remoteUrl ->
    cache(key, remoteUrl)?.let(ImageCacheResult::Cached) ?: ImageCacheResult.TransientFailure
} as? ImageCacheResult.Cached)?.path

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
    ): String? = (cacheResult(key, url, contentKey) as? ImageCacheResult.Cached)?.path

    /**
     * Variante typée de [cache] distinguant un échec transitoire (à retenter)
     * d'une indisponibilité permanente (404/410, clé E2EE absente ou blob
     * indéchiffrable). HTTP 403 reste transitoire car une URL présignée MinIO
     * expirée répond 403 et doit être rafraîchie au passage suivant.
     */
    suspend fun cacheResult(
        key: String,
        url: String,
        contentKey: ByteArray? = null,
    ): ImageCacheResult = withContext(Dispatchers.IO) {
        val target = File(targetDir.apply { mkdirs() }, remoteFileName(key, url))
        // Déjà en cache (fichier non vide et déchiffré) : rien à retélécharger.
        if (target.exists() && target.length() > 0L) {
            return@withContext ImageCacheResult.Cached(target.absolutePath)
        }
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext if (response.code == 404 || response.code == 410) {
                        ImageCacheResult.RemoteObjectMissing
                    } else {
                        ImageCacheResult.TransientFailure
                    }
                }
                val rawBytes = response.body?.bytes() ?: return@withContext ImageCacheResult.TransientFailure
                val plainBytes = if (CryptoEngine.isEncryptedBlob(rawBytes)) {
                    val aesKey = contentKey ?: MediaKeyRegistry.keyForUrl(url)
                        ?: return@withContext ImageCacheResult.PermanentlyUnavailable
                    try {
                        CryptoEngine.decryptBlob(rawBytes, aesKey, CryptoEngine.AAD_MEDIA)
                    } catch (_: GeneralSecurityException) {
                        return@withContext ImageCacheResult.PermanentlyUnavailable
                    }
                } else {
                    rawBytes
                }
                if (plainBytes.isEmpty()) return@withContext ImageCacheResult.TransientFailure
                val temporary = File.createTempFile("download-", ".tmp", targetDir)
                try {
                    temporary.writeBytes(plainBytes)
                    try {
                        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                } finally {
                    temporary.delete()
                }
            }
            if (target.length() > 0L) {
                ImageCacheResult.Cached(target.absolutePath)
            } else {
                ImageCacheResult.TransientFailure
            }
        } catch (_: Exception) {
            ImageCacheResult.TransientFailure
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

        private val sharedNotificationClient: OkHttpClient by lazy { OkHttpClient() }

        /**
         * Télécharge [url], déchiffre si `FPE1` avec [contentKey] (ou
         * [MediaKeyRegistry]), et décode en [Bitmap].
         */
        fun downloadBitmap(
            url: String,
            timeoutMs: Long = 2_500L,
            contentKey: ByteArray? = null,
        ): Bitmap? {
            val client = sharedNotificationClient.newBuilder()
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
