package com.florapin.app.ui.components

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Résultat d'une tentative de téléchargement ou de partage d'une photo depuis
 * la visionneuse plein écran.
 */
internal sealed interface PhotoActionResult {
    data object Success : PhotoActionResult
    data class Error(val messageRes: Int? = null, val message: String? = null) : PhotoActionResult
}

private val sharedHttpClient: OkHttpClient by lazy { OkHttpClient() }

private data class ResolvedPhotoFile(
    val file: File,
    val mimeType: String,
)

/**
 * Enregistre la photo affichée (fichier local ou URL distante) dans la galerie
 * (`Pictures/FloraPin` sur Android 10+). N'exige aucune permission de stockage
 * supplémentaire sur les versions modernes d'Android.
 */
internal suspend fun savePhotoToGallery(
    context: Context,
    model: Any?,
    nameHint: String = "florapin",
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val resolved = resolvePhotoFile(context, model, nameHint)
            ?: error("Photo introuvable")
        val ext = extensionForMime(resolved.mimeType)
        val fileName = "${sanitizeBaseName(nameHint)}_${timestampSuffix()}.$ext"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, resolved.mimeType)
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/FloraPin",
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Impossible de créer l'entrée galerie")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    resolved.file.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Flux d'écriture indisponible")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val dir = File(
                context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "FloraPin",
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            resolved.file.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(dest.absolutePath),
                arrayOf(resolved.mimeType),
                null,
            )
        }
        Unit
    }
}

/**
 * Partage directement la photo affichée (locale ou distante) vers une autre
 * application via `Intent.ACTION_SEND` et [FileProvider].
 */
internal suspend fun sharePhotoToApp(
    context: Context,
    model: Any?,
    nameHint: String = "florapin",
    chooserTitle: String = "Partager la photo",
): PhotoActionResult {
    val resolved = withContext(Dispatchers.IO) {
        runCatching { resolvePhotoFile(context, model, nameHint) }.getOrNull()
    } ?: return PhotoActionResult.Error()

    val shareFile = withContext(Dispatchers.IO) {
        runCatching { copyIntoShareCache(context, resolved, nameHint) }.getOrNull()
    } ?: return PhotoActionResult.Error()

    val uri: Uri = try {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shareFile)
    } catch (_: IllegalArgumentException) {
        return PhotoActionResult.Error()
    }

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = resolved.mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return try {
        context.startActivity(Intent.createChooser(intent, chooserTitle))
        PhotoActionResult.Success
    } catch (_: ActivityNotFoundException) {
        PhotoActionResult.Error()
    }
}

private suspend fun resolvePhotoFile(
    context: Context,
    model: Any?,
    nameHint: String,
): ResolvedPhotoFile? {
    if (model == null) return null
    if (model is File) {
        if (!model.exists()) return null
        return ResolvedPhotoFile(model, mimeTypeForPath(model.name))
    }
    if (model is String && model.startsWith("http", ignoreCase = true)) {
        val fetched = downloadUrlToCache(context, model, nameHint)
        if (fetched != null) return fetched
    }
    val req = ImageRequest.Builder(context)
        .data(model)
        .allowHardware(false)
        .build()
    val result = context.imageLoader.execute(req)
    if (result is SuccessResult) {
        val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return null
        val dir = shareCacheDir(context)
        val outFile = File(dir, "${sanitizeBaseName(nameHint)}_${timestampSuffix()}.jpg")
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        return ResolvedPhotoFile(outFile, "image/jpeg")
    }
    return null
}

private fun downloadUrlToCache(
    context: Context,
    url: String,
    nameHint: String,
): ResolvedPhotoFile? {
    val request = Request.Builder().url(url).build()
    return runCatching {
        sharedHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            val contentType = response.header("Content-Type")
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.startsWith("image/") }
                ?: mimeTypeForPath(url)
            val ext = extensionForMime(contentType)
            val outFile = File(
                shareCacheDir(context),
                "${sanitizeBaseName(nameHint)}_${timestampSuffix()}.$ext",
            )
            FileOutputStream(outFile).use { out ->
                body.byteStream().use { input -> input.copyTo(out) }
            }
            ResolvedPhotoFile(outFile, contentType)
        }
    }.getOrNull()
}

private fun copyIntoShareCache(
    context: Context,
    resolved: ResolvedPhotoFile,
    nameHint: String,
): File {
    val dir = shareCacheDir(context)
    if (resolved.file.parentFile?.canonicalPath == dir.canonicalPath) {
        return resolved.file
    }
    val ext = extensionForMime(resolved.mimeType)
    val dest = File(dir, "${sanitizeBaseName(nameHint)}_${timestampSuffix()}.$ext")
    resolved.file.copyTo(dest, overwrite = true)
    return dest
}

private fun shareCacheDir(context: Context): File =
    File(context.cacheDir, "shared_photos").apply {
        mkdirs()
        // Nettoie les anciens fichiers temporaires de partage (> 24 h).
        val cutoff = System.currentTimeMillis() - 86_400_000L
        listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    }

internal fun mimeTypeForPath(name: String): String {
    val lower = name.substringBefore('?').lowercase(Locale.ROOT)
    return when {
        lower.endsWith(".png") -> "image/png"
        lower.endsWith(".webp") -> "image/webp"
        else -> "image/jpeg"
    }
}

internal fun extensionForMime(mimeType: String): String = when (mimeType.lowercase(Locale.ROOT)) {
    "image/png" -> "png"
    "image/webp" -> "webp"
    else -> "jpg"
}

internal fun sanitizeBaseName(raw: String): String =
    raw.lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "_")
        .trim('_')
        .ifBlank { "florapin" }
        .take(40)

private fun timestampSuffix(): String =
    SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
