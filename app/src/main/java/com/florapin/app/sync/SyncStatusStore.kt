package com.florapin.app.sync

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.florapin.app.data.AccountStorage
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Résultat de la dernière passe de [SyncWorker], pour l'afficher (TÂCHE 6.14). */
enum class SyncOutcome {
    /** Aucune passe encore observée (état initial). */
    IDLE,

    /** Une passe est en cours d'exécution. */
    RUNNING,

    /** La dernière passe s'est terminée sans erreur. */
    SUCCESS,

    /** La dernière passe a échoué (voir [SyncStatus.errorMessage]). */
    ERROR,
}

/** Instantané de l'état de synchronisation exposé à l'UI. */
data class SyncStatus(
    val outcome: SyncOutcome,
    /** Message d'erreur de la dernière passe échouée, ou null. */
    val errorMessage: String?,
    /** Horodatage local (epoch millis) de la dernière passe entièrement réussie. */
    val lastSuccessAt: Long? = null,
)

/**
 * Résout l'horodatage à afficher comme « dernière synchro réussie ».
 *
 * Privilégie [SyncStatus.lastSuccessAt] (écrit uniquement après succès complet
 * de [SyncWorker]). À défaut (migration d'une ancienne installation), retombe
 * sur le curseur serveur `last_sync_at` seulement si la dernière passe n'est
 * pas en cours ni en échec — afin de ne jamais afficher un curseur avancé au
 * milieu d'une passe échouée comme un succès.
 */
internal fun resolveLastSuccessMillis(status: SyncStatus, cursorIso: String?): Long? {
    status.lastSuccessAt?.let { return it }
    if (status.outcome != SyncOutcome.SUCCESS && status.outcome != SyncOutcome.IDLE) return null
    if (cursorIso.isNullOrBlank()) return null
    return runCatching { java.time.Instant.parse(cursorIso).toEpochMilli() }.getOrNull()
}

/**
 * Persiste l'état de la dernière passe de [SyncWorker] (en cours / réussie /
 * échouée + message d'erreur + horodatage de la dernière passe réussie), pour
 * l'afficher dans l'onglet Configuration (TÂCHE 6.14).
 *
 * Fichier de prefs dédié (`florapin_sync_status`) : n'interfère pas avec
 * `florapin_sync` (réglage `sync_enabled` + curseur `last_sync_at`), qu'on ne
 * doit jamais `.clear()`.
 */
class SyncStatusStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(AccountStorage.current(context).name(PREFS), Context.MODE_PRIVATE)

    /** Marque le début d'une passe sans écraser [KEY_LAST_SUCCESS_AT]. */
    fun markRunning() = write(SyncOutcome.RUNNING, null)

    /** Marque une passe réussie et persiste son horodatage. */
    fun markSuccess(atMillis: Long = System.currentTimeMillis()) =
        write(SyncOutcome.SUCCESS, null, lastSuccessAt = atMillis)

    /** Marque une passe en échec, avec un éventuel message, sans écraser [KEY_LAST_SUCCESS_AT]. */
    fun markError(message: String?) = write(SyncOutcome.ERROR, message)

    /** Initialise [KEY_LAST_SUCCESS_AT] uniquement s'il n'a jamais été enregistré. */
    fun seedLastSuccessIfMissing(atMillis: Long) {
        if (!prefs.contains(KEY_LAST_SUCCESS_AT)) {
            prefs.edit { putLong(KEY_LAST_SUCCESS_AT, atMillis) }
        }
    }

    /** Lit l'état courant (IDLE si aucune passe n'a encore été observée). */
    fun read(): SyncStatus {
        val outcome = prefs.getString(KEY_OUTCOME, null)
            ?.let { runCatching { SyncOutcome.valueOf(it) }.getOrNull() }
            ?: SyncOutcome.IDLE
        val lastSuccessAt = if (prefs.contains(KEY_LAST_SUCCESS_AT)) {
            prefs.getLong(KEY_LAST_SUCCESS_AT, 0L)
        } else {
            null
        }
        return SyncStatus(outcome, prefs.getString(KEY_ERROR, null), lastSuccessAt)
    }

    /**
     * Flux réactif de l'état : émet la valeur courante puis à chaque écriture, pour
     * que l'onglet Configuration reflète en direct le passage RUNNING → SUCCESS/ERROR.
     */
    fun flow(): Flow<SyncStatus> = callbackFlow {
        trySend(read())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            trySend(read())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private fun write(outcome: SyncOutcome, message: String?, lastSuccessAt: Long? = null) {
        prefs.edit {
            putString(KEY_OUTCOME, outcome.name)
            putString(KEY_ERROR, message)
            if (lastSuccessAt != null) {
                putLong(KEY_LAST_SUCCESS_AT, lastSuccessAt)
            }
        }
    }

    private companion object {
        const val PREFS = "florapin_sync_status"
        const val KEY_OUTCOME = "outcome"
        const val KEY_ERROR = "error"
        const val KEY_LAST_SUCCESS_AT = "last_success_at"
    }
}
