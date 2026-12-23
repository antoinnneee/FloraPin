package com.florapin.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.florapin.app.capture.ImageCompressionEngine
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.PhotoRepository
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.SessionManager
import com.florapin.app.ui.components.networkErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock

internal data class GalleryRestore(val processed: Int = 0, val total: Int = 0)

// Le verrou de session sérialise les passes. Un arrêt du processus efface le bandeau.
private val activeRestore = MutableStateFlow<Pair<String, GalleryRestore>?>(null)

internal fun galleryRestoreFor(account: String?) = activeRestore.map { current ->
    current?.takeIf { it.first == account }?.second
}

/**
 * Vrai tant qu'une première récupération est en cours (`lastSyncCursor == null`)
 * ou qu'une relance doit encore télécharger des médias marqués en attente après
 * une coupure partielle.
 */
internal fun isRestoringGallery(
    lastSyncCursor: String?,
    pendingDownloadsCount: Int,
): Boolean = lastSyncCursor == null || pendingDownloadsCount > 0

/**
 * Worker de synchronisation : compresse en best-effort les captures locales
 * restantes puis lance [SyncEngine]. Ne fait rien si l'utilisateur n'est pas
 * connecté.
 */
class SyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = SessionManager.storageLock.withLock {
        val tokenStore = EncryptedTokenStore(applicationContext)
        val scheduledAccount = inputData.getString(SyncScheduler.KEY_ACCOUNT)
        if (scheduledAccount == null || tokenStore.userId() != scheduledAccount) {
            return@withLock Result.success()
        }

        // Compression locale en best-effort : un seul JPEG corrompu ne bloque
        // plus la synchronisation des autres fleurs/notes/albums. L'upload
        // refuse séparément d'envoyer un JPEG non encore converti en WebP.
        try {
            ImageCompressionEngine(
                FlowerRepository.from(applicationContext),
                PhotoRepository.from(applicationContext),
            ).compressPending()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Best-effort : on poursuit avec la synchronisation des autres données.
        }

        // Une passe forcée (bouton « Tout synchroniser ») s'exécute même quand la
        // sync automatique est désactivée ; sinon on respecte le réglage.
        val forced = inputData.getBoolean(SyncScheduler.KEY_FORCE, false)
        if (!forced && !SyncPreferences(applicationContext).isEnabled()) {
            return@withLock Result.success() // sync auto désactivée : app 100% locale
        }
        if (tokenStore.refreshToken() == null) {
            return@withLock Result.success() // non connecté : rien à synchroniser
        }

        // Expose l'état de la passe pour l'onglet Configuration (TÂCHE 6.14) :
        // en cours, puis réussie (+ horodatage de succès) / échouée (+ message).
        // L'horodatage de succès est désormais distinct du curseur last_sync_at.
        val status = SyncStatusStore(applicationContext)
        val currentStatus = status.read()
        if (currentStatus.lastSuccessAt == null && currentStatus.outcome == SyncOutcome.SUCCESS) {
            PrefsLastSyncStore(applicationContext).get()
                ?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                ?.let(status::seedLastSuccessIfMissing)
        }
        val flowerRepo = FlowerRepository.from(applicationContext)
        val pendingDownloadsCount = flowerRepo.pendingDownloads().size
        val restoring = isRestoringGallery(
            lastSyncCursor = PrefsLastSyncStore(applicationContext).get(),
            pendingDownloadsCount = pendingDownloadsCount,
        )
        status.markRunning()
        try {
            if (restoring) {
                activeRestore.value = scheduledAccount to GalleryRestore(total = pendingDownloadsCount)
            }
            SyncEngineFactory.create(applicationContext, tokenStore).sync { processed, total ->
                if (restoring) activeRestore.value = scheduledAccount to GalleryRestore(processed, total)
            }
            if (flowerRepo.pendingDownloads().isNotEmpty()) {
                throw IncompleteMediaDownloadException("Téléchargements de photos incomplets")
            }
            status.markSuccess()
            Result.success()
        } catch (error: CancellationException) {
            status.markError(null)
            throw error
        } catch (e: Exception) {
            android.util.Log.w("SyncWorker", "Échec de la synchronisation (${e.javaClass.simpleName})", e)
            status.markError(networkErrorMessage(e))
            SyncRetryPolicy.resultFor(e, runAttemptCount)
        } finally {
            activeRestore.value = null
        }
    }
}
