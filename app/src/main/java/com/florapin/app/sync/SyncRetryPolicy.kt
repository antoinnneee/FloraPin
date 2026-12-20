package com.florapin.app.sync

import androidx.work.ListenableWorker
import java.io.IOException
import retrofit2.HttpException

/**
 * Signal d'un fichier image local définitivement absent ou vide sur disque :
 * inutile de conserver `imagePendingUpload = true` ni de retenter l'envoi.
 */
class MissingLocalImageException(message: String) : IOException(message)

/**
 * Signal qu'au moins une photo distante reste en attente de téléchargement en
 * fin de passe : reste transitoire (`IOException`) mais dispose d'un libellé
 * dédié côté UI pour ne pas accuser à tort le Wi-Fi ou le mode avion.
 */
class IncompleteMediaDownloadException(message: String) : IOException(message)

/**
 * Politique de relance WorkManager pour [SyncWorker] et [ImageCompressionWorker].
 *
 * Évite toute boucle infinie de retry sur erreur permanente (HTTP 4xx hors
 * 408/429, bug local, image définitivement corrompue) et borne les relances
 * transitoires (réseau, 5xx, 408/429, pression mémoire) à [MAX_RETRY_ATTEMPTS].
 */
object SyncRetryPolicy {
    const val MAX_RETRY_ATTEMPTS = 5

    /** Vrai uniquement pour les erreurs réseau ou serveur temporaires. */
    fun isTransient(error: Throwable): Boolean = when (error) {
        is HttpException -> error.code() == 408 || error.code() == 429 || error.code() >= 500
        is MissingLocalImageException -> false
        is IOException -> true
        else -> false
    }

    /** Décision WorkManager après un échec de [SyncWorker]. */
    fun resultFor(error: Throwable, runAttemptCount: Int): ListenableWorker.Result =
        if (runAttemptCount < MAX_RETRY_ATTEMPTS && isTransient(error)) {
            ListenableWorker.Result.retry()
        } else {
            ListenableWorker.Result.failure()
        }

    /** Décision WorkManager après une passe de [ImageCompressionWorker]. */
    fun resultForCompression(
        allSucceeded: Boolean,
        runAttemptCount: Int,
    ): ListenableWorker.Result = when {
        allSucceeded -> ListenableWorker.Result.success()
        runAttemptCount < MAX_RETRY_ATTEMPTS -> ListenableWorker.Result.retry()
        else -> ListenableWorker.Result.failure()
    }
}
