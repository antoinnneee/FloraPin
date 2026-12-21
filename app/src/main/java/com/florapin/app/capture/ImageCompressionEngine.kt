package com.florapin.app.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import android.os.Build
import android.system.Os
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.PhotoRepository
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Variantes finales envoyées au serveur. */
data class CompressedImageVariants(val full: File, val thumbnail: File)

/**
 * Compression locale des captures, hors du thread UI.
 *
 * Le profil standard produit un WebP 3 200 px/Q70 et le premium 4 096 px/Q90.
 * La V1 accorde le profil premium à tous les comptes.
 */
class ImageCompressionEngine(
    private val flowers: FlowerRepository,
    private val photos: PhotoRepository,
    private val profileProvider: () -> ImageEncodingProfile = {
        ImageQualityPolicy.currentProfile()
    },
) {
    suspend fun compressPending(): Boolean = compressionMutex.withLock {
        withContext(Dispatchers.IO) {
            var allSucceeded = true
            flowers.imagesForCompression().forEach { flower ->
                ensureActive()
                val succeeded = compressAndReplace(File(flower.imagePath)) { target ->
                    flowers.replaceImagePath(flower.id, flower.imagePath, target.absolutePath)
                }
                if (!succeeded) allSucceeded = false
            }
            photos.imagesForCompression().forEach { photo ->
                ensureActive()
                val succeeded = compressAndReplace(File(photo.imagePath)) { target ->
                    photos.replaceImagePath(photo.id, photo.imagePath, target.absolutePath)
                }
                if (!succeeded) allSucceeded = false
            }
            allSucceeded
        }
    }

    private suspend fun compressAndReplace(source: File, replace: suspend (File) -> Unit): Boolean {
        // Fichier supprimé/absent sur disque : irrécupérable, inutile de faire
        // échouer la passe ni de relancer le worker en boucle.
        if (!source.isFile || source.length() == 0L) return true
        return try {
            val variants = compressImageVariants(source, profileProvider())
            replace(variants.full)
            source.delete()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (_: OutOfMemoryError) {
            // La source reste disponible. La passe continue avec la capture suivante.
            false
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        const val THUMBNAIL_MAX_EDGE = 400
        const val THUMBNAIL_QUALITY = 70
        private val compressionMutex = Mutex()
    }
}

private const val MAX_BITMAP_BYTES = 128L * 1024 * 1024
private const val ARGB_BYTES_PER_PIXEL = 4L

internal fun compressImageVariants(
    source: File,
    profile: ImageEncodingProfile,
    pixelBudget: Long = minOf(MAX_BITMAP_BYTES, Runtime.getRuntime().maxMemory() / 3 * 2) /
        ARGB_BYTES_PER_PIXEL,
): CompressedImageVariants {
    require(source.isFile && source.length() > 0L) { "Capture locale absente" }
    val full = PhotoStorage.webpFileFor(source)
    val thumbnail = PhotoStorage.thumbnailFileFor(full)
    val fullTemp = File(full.parentFile, "${full.name}.tmp")
    val thumbnailTemp = File(thumbnail.parentFile, "${thumbnail.name}.tmp")
    try {
        val bounds = readBounds(source)
        val dimensions = ImageDimensions(bounds.outWidth, bounds.outHeight)
        val orientation = readOrientation(source)
        encodeVariant(source, fullTemp, dimensions, orientation, profile.maxEdge, profile.webpQuality, pixelBudget)
        // Décode la miniature depuis la source après libération des pixels de l'image principale.
        encodeVariant(
            source, thumbnailTemp, dimensions, orientation,
            ImageCompressionEngine.THUMBNAIL_MAX_EDGE, ImageCompressionEngine.THUMBNAIL_QUALITY, pixelBudget,
        )
        checkWebpBounds(fullTemp, profile.maxEdge)
        checkWebpBounds(thumbnailTemp, ImageCompressionEngine.THUMBNAIL_MAX_EDGE)
        Os.rename(thumbnailTemp.absolutePath, thumbnail.absolutePath)
        Os.rename(fullTemp.absolutePath, full.absolutePath)
        return CompressedImageVariants(full, thumbnail)
    } finally {
        fullTemp.delete()
        thumbnailTemp.delete()
    }
}

internal fun decodePhoto(source: File, maxEdge: Int, pixelBudget: Long): Bitmap {
    val bounds = readBounds(source)
    val dimensions = ImageDimensions(bounds.outWidth, bounds.outHeight)
    val orientation = readOrientation(source)
    val options = BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inSampleSize = dimensions.sampleSize(
            maxEdge, pixelBudget,
            needsOrientation = !orientation.isIdentity,
        )
    }
    val bitmap = checkNotNull(BitmapFactory.decodeFile(source.absolutePath, options))
    try {
        val target = ImageDimensions(bitmap.width, bitmap.height).fitInside(maxEdge)
        orientation.preScale(target.width.toFloat() / bitmap.width, target.height.toFloat() / bitmap.height)
        if (orientation.isIdentity) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, orientation, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    } catch (error: Throwable) {
        bitmap.recycle()
        throw error
    }
}

/** Variantes préparées dans le dossier temporaire de l’éditeur, sans JPEG intermédiaire. */
internal fun encodeEditedPhoto(bitmap: Bitmap, full: File, profile: ImageEncodingProfile): CompressedImageVariants {
    val thumb = PhotoStorage.thumbnailFileFor(full)
    encodeWebp(bitmap, full, profile.webpQuality)
    val edge = ImageCompressionEngine.THUMBNAIL_MAX_EDGE
    val size = ImageDimensions(bitmap.width, bitmap.height).fitInside(edge)
    val small = bitmap.scale(size.width, size.height)
    try {
        encodeWebp(small, thumb, ImageCompressionEngine.THUMBNAIL_QUALITY)
    } finally {
        if (small !== bitmap) small.recycle()
    }
    checkWebpBounds(full, profile.maxEdge)
    checkWebpBounds(thumb, edge)
    return CompressedImageVariants(full, thumb)
}

private fun encodeVariant(
    source: File,
    target: File,
    dimensions: ImageDimensions,
    orientation: Matrix,
    maxEdge: Int,
    quality: Int,
    pixelBudget: Long,
) {
    val sample = dimensions.sampleSize(maxEdge, pixelBudget, needsOrientation = !orientation.isIdentity)
    try {
        encodeSampled(source, target, orientation, maxEdge, quality, sample)
    } catch (error: OutOfMemoryError) {
        // Sous pression mémoire, réessaie une fois après libération des pixels du premier essai.
        if (dimensions.edge / sample <= 1) throw error
        encodeSampled(source, target, orientation, maxEdge, quality, sample * 2)
    }
}

private fun encodeSampled(
    source: File,
    target: File,
    orientation: Matrix,
    maxEdge: Int,
    quality: Int,
    sample: Int,
) {
    val options = BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inSampleSize = sample
    }
    val decoded = requireNotNull(BitmapFactory.decodeFile(source.absolutePath, options)) {
        "Décodage impossible"
    }
    var output: Bitmap? = null
    try {
        val targetSize = ImageDimensions(decoded.width, decoded.height).fitInside(maxEdge)
        val transform = Matrix(orientation).apply {
            preScale(targetSize.width.toFloat() / decoded.width, targetSize.height.toFloat() / decoded.height)
        }
        val rendered = if (transform.isIdentity) decoded else {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, transform, true)
        }
        output = rendered
        if (rendered !== decoded) decoded.recycle()
        encodeWebp(rendered, target, quality)
    } finally {
        output?.takeIf { it !== decoded }?.recycle()
        if (!decoded.isRecycled) decoded.recycle()
    }
}

internal fun readOrientation(file: File): Matrix {
    val orientation = try {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }
    return Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                setRotate(90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                setRotate(270f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
        }
    }
}

private fun encodeWebp(bitmap: Bitmap, target: File, quality: Int) {
    val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Bitmap.CompressFormat.WEBP_LOSSY
    } else {
        @Suppress("DEPRECATION")
        Bitmap.CompressFormat.WEBP
    }
    target.outputStream().buffered().use { output ->
        check(bitmap.compress(format, quality, output)) { "Encodage WebP impossible" }
    }
    check(target.length() > 0L) { "WebP vide" }
}

internal fun readBounds(file: File): BitmapFactory.Options = BitmapFactory.Options().apply {
    inJustDecodeBounds = true
    BitmapFactory.decodeFile(file.absolutePath, this)
}

private fun checkWebpBounds(file: File, maxEdge: Int) {
    val bounds = readBounds(file)
    check(bounds.outMimeType == "image/webp" && bounds.outWidth in 1..maxEdge && bounds.outHeight in 1..maxEdge) {
        "WebP illisible ou dimensions invalides"
    }
}
