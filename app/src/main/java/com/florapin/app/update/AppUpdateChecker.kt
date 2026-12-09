package com.florapin.app.update

import com.florapin.app.network.api.AppVersionApi
import com.florapin.app.network.dto.AppVersionDto
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException

/** Mise à jour disponible signalée par le serveur FloraPin. */
data class AvailableUpdate(
    val versionCode: Int,
    val versionName: String,
    val releaseNotes: String,
    val storeUrl: String,
    val isRequired: Boolean,
)

/**
 * Vérifie si une version plus récente de FloraPin est publiée sur le serveur
 * FloraPin, sans dépendance à Google Play Services ni Google Play Core.
 */
object AppUpdateChecker {
    const val DEFAULT_PLAY_STORE_URL =
        "https://play.google.com/store/apps/details?id=com.florapin.app"

    private const val SESSION_CACHE_TTL_MS = 10 * 60 * 1_000L

    @Volatile
    private var lastFetchElapsedMs: Long = Long.MIN_VALUE

    @Volatile
    private var cachedRemote: AppVersionDto? = null

    /**
     * Décision pure et déterministe : renvoie un [AvailableUpdate] si le serveur
     * annonce une version plus récente et non masquée par l'utilisateur.
     */
    fun evaluate(
        remote: AppVersionDto,
        currentVersionCode: Int,
        dismissedVersionCode: Int,
    ): AvailableUpdate? {
        if (remote.latestVersionCode <= 0 || remote.latestVersionCode <= currentVersionCode) {
            return null
        }
        val isRequired = remote.minVersionCode > currentVersionCode
        if (!isRequired && dismissedVersionCode == remote.latestVersionCode) {
            return null
        }
        return AvailableUpdate(
            versionCode = remote.latestVersionCode,
            versionName = remote.latestVersionName.trim(),
            releaseNotes = remote.releaseNotes.trim(),
            storeUrl = sanitizeStoreUrl(remote.storeUrl),
            isRequired = isRequired,
        )
    }

    /**
     * Interroge le serveur FloraPin (avec cache mémoire court pour éviter les
     * requêtes répétées sur rotation d'écran). En mode hors ligne ou en cas
     * d'erreur réseau/HTTP, échoue silencieusement (`null`).
     */
    suspend fun check(
        api: AppVersionApi,
        currentVersionCode: Int,
        dismissedVersionCode: Int,
        nowMs: Long = System.currentTimeMillis(),
        forceRefresh: Boolean = false,
    ): AvailableUpdate? {
        val remote = readCachedOrFetch(api, nowMs, forceRefresh) ?: return null
        return evaluate(remote, currentVersionCode, dismissedVersionCode)
    }

    internal fun sanitizeStoreUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return DEFAULT_PLAY_STORE_URL
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return DEFAULT_PLAY_STORE_URL
        val isSafeHttps = uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
        return if (isSafeHttps) trimmed else DEFAULT_PLAY_STORE_URL
    }

    internal fun resetCacheForTest() {
        lastFetchElapsedMs = Long.MIN_VALUE
        cachedRemote = null
    }

    private suspend fun readCachedOrFetch(
        api: AppVersionApi,
        nowMs: Long,
        forceRefresh: Boolean,
    ): AppVersionDto? {
        val existing = cachedRemote
        if (!forceRefresh && existing != null && (nowMs - lastFetchElapsedMs) in 0..SESSION_CACHE_TTL_MS) {
            return existing
        }
        return try {
            val fetched = api.android()
            cachedRemote = fetched
            lastFetchElapsedMs = nowMs
            fetched
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } catch (_: HttpException) {
            null
        }
    }
}
