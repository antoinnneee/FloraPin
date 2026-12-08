package com.florapin.app.sync

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.crypto.MediaKeyRegistry
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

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
        val target = File(targetDir.apply { mkdirs() }, "REMOTE_$key.img")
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
                target.writeBytes(plainBytes)
            }
            if (target.length() > 0L) target.absolutePath else null
        } catch (_: Exception) {
            runCatching { if (target.exists()) target.delete() }
            null
        }
    }

    companion object {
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
