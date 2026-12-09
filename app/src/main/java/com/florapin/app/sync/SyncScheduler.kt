package com.florapin.app.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.florapin.app.network.auth.EncryptedTokenStore
import java.util.concurrent.TimeUnit

/** Planification de la synchronisation via WorkManager. */
object SyncScheduler {

    private const val PERIODIC = "florapin-sync-periodic"
    private const val ONESHOT = "florapin-sync-now"
    private const val COMPRESSION = "florapin-image-compression"

    /** Clé d'entrée : forcer la passe même si la sync automatique est désactivée. */
    const val KEY_FORCE = "force"
    internal const val KEY_ACCOUNT = "account_id"

    private val networkConstraint = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /** Sync périodique (toutes les ~6 h, quand le réseau est disponible). */
    fun schedulePeriodic(context: Context) {
        if (!SyncPreferences(context).isEnabled()) return
        val accountId = EncryptedTokenStore(context).userId() ?: return
        val request = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(networkConstraint)
            .setInputData(workDataOf(KEY_ACCOUNT to accountId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    /** Annule toute synchronisation planifiée (ex. à la déconnexion). */
    fun cancelAll(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(PERIODIC)
        wm.cancelUniqueWork(ONESHOT)
        wm.cancelUniqueWork(COMPRESSION)
    }

    /** Optimise la capture en arrière-plan puis lance, si activée, sa sync. */
    fun processCapture(context: Context) {
        val accountId = EncryptedTokenStore(context).userId() ?: return
        val compression = OneTimeWorkRequestBuilder<ImageCompressionWorker>()
            .setInputData(workDataOf(KEY_ACCOUNT to accountId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            COMPRESSION,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            compression,
        )
        syncNow(context)
    }

    /**
     * Sync immédiate.
     *
     * Par défaut (contextes automatiques : login, retour réseau, après une
     * modification), no-op si la synchronisation automatique est désactivée, et
     * utilise [ExistingWorkPolicy.KEEP] pour ne pas annuler une passe déjà en
     * cours lors de notifications réseau successives. Avec [force] = true
     * (bouton « Tout synchroniser »), remplace et s'exécute quel que soit le
     * réglage automatique — seule la connexion à un compte est requise.
     */
    fun syncNow(context: Context, force: Boolean = false) {
        if (!force && !SyncPreferences(context).isEnabled()) return
        val accountId = EncryptedTokenStore(context).userId() ?: return
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(networkConstraint)
            .setInputData(workDataOf(KEY_FORCE to force, KEY_ACCOUNT to accountId))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONESHOT,
            if (force) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }
}
