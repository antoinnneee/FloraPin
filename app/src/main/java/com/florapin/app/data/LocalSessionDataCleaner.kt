package com.florapin.app.data

import android.annotation.SuppressLint
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.florapin.app.FlorapinApp
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.SessionDataCleaner
import com.florapin.app.network.auth.SessionManager
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Efface l'espace du compte dont le serveur a confirmé la suppression. */
class LocalSessionDataCleaner internal constructor(
    private val context: Context,
    private val legacyOwnerId: String?,
) : SessionDataCleaner {

    override suspend fun clearLocalData(accountId: String): Unit = withContext(Dispatchers.IO) {
        require(accountId.isNotBlank())
        val taskName = AccountStorage.forAccount(accountId, null).name("florapin-account-purge")
        // Enregistre la reprise avant d'effacer les fichiers, au cas où l'application s'arrêterait.
        val manager = try {
            WorkManager.getInstance(context).also { workManager ->
                val work = OneTimeWorkRequestBuilder<AccountPurgeWorker>()
                    .setInputData(workDataOf(AccountPurgeWorker.KEY_ACCOUNT to accountId))
                    .build()
                workManager.enqueueUniqueWork(taskName, ExistingWorkPolicy.KEEP, work).result.get()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null // La purge directe reste possible si WorkManager est indisponible.
        }
        try {
            purge(accountId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (manager == null) throw error
            return@withContext
        }
        manager?.cancelUniqueWork(taskName)
    }

    internal suspend fun purge(accountId: String): Unit = withContext(Dispatchers.IO) {
        require(accountId.isNotBlank())
        val storage = AccountStorage.forAccount(accountId, legacyOwnerId)
        // Les chemins issus des lignes SQLite pourraient encore désigner une autre bibliothèque.
        // On efface uniquement les répertoires calculés à partir de l'identifiant confirmé.
        val steps = listOf<() -> Unit>(
            { (context.applicationContext as? FlorapinApp)?.releaseImageCache(storage) },
            { deleteTree(storage.photosDir(context), context.filesDir) },
            { deleteTree(storage.savedPhotosDir(context), context.filesDir) },
            { deleteTree(storage.imageCacheDir(context), context.cacheDir) },
            { FloraDatabase.clearAccountData(context, storage) },
            { clearPreferences(storage, accountId) },
        )
        var failure: Exception? = null
        for (step in steps) {
            try {
                step()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val first = failure
                if (first == null) failure = error else first.addSuppressed(error)
            }
        }
        failure?.let { throw it }
    }

    // Le booléen retourné par commit() est vérifié pour garantir la reprise WorkManager si la purge échoue.
    @SuppressLint("UseKtx")
    private fun clearPreferences(storage: AccountStorage, accountId: String) {
        for (name in privatePreferences) {
            val prefs = context.getSharedPreferences(storage.name(name), Context.MODE_PRIVATE)
            check(prefs.edit().clear().commit()) { "Impossible d'effacer les préférences du compte." }
        }
        // Le fichier historique de synchronisation contient aussi un réglage par appareil.
        val sync = context.getSharedPreferences(storage.name("florapin_sync"), Context.MODE_PRIVATE)
        check(sync.edit().remove("last_sync_at").commit()) { "Impossible d'effacer le curseur de synchronisation." }
        val share = context.getSharedPreferences(storage.name("florapin_share"), Context.MODE_PRIVATE)
        check(share.edit().remove("recent_friend_ids").commit()) { "Impossible d'effacer les destinataires récents." }
        val notifications = context.getSharedPreferences("florapin_notification_checkpoint", Context.MODE_PRIVATE)
        if (notifications.getString("account", null) == accountId) {
            check(notifications.edit().clear().commit()) { "Impossible d'effacer le curseur des notifications." }
        }
    }

    private fun deleteTree(directory: File, base: File) {
        val basePath = base.toPath().toAbsolutePath().normalize()
        val target = directory.toPath().toAbsolutePath().normalize()
        require(target != basePath && target.startsWith(basePath))
        val relative = basePath.relativize(target)
        val parentIsLink = (0 until relative.nameCount - 1).any { depth ->
            Files.isSymbolicLink(basePath.resolve(relative.subpath(0, depth + 1)))
        }
        if (parentIsLink) throw IOException("Lien inattendu dans le répertoire du compte.")
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return

        // Sans FOLLOW_LINKS, les liens sont effacés sans toucher à leur cible.
        Files.walkFileTree(target, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, error: IOException?): FileVisitResult {
                if (error != null) throw error
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    companion object {
        private val privatePreferences = listOf(
            "florapin_badges",
            "florapin_comment_drafts",
            "florapin_feed",
            "florapin_friends",
            "florapin_identify",
            "florapin_sync_status",
        )

        fun from(context: Context): LocalSessionDataCleaner {
            val app = context.applicationContext
            return LocalSessionDataCleaner(app, EncryptedTokenStore(app).legacyDataOwnerId())
        }
    }
}

/** Reprend une purge confirmée, même après un redémarrage ou une autre connexion. */
class AccountPurgeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = SessionManager.storageLock.withLock {
        val accountId = inputData.getString(KEY_ACCOUNT)
        if (accountId.isNullOrBlank()) return@withLock Result.failure()
        try {
            LocalSessionDataCleaner.from(applicationContext).purge(accountId)
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            Result.retry()
        }
    }

    internal companion object {
        const val KEY_ACCOUNT = "deleted_account_id"
    }
}
