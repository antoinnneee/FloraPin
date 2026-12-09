package com.florapin.app.push

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.dto.NotificationDto
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException

/** Récupère les alertes du compte courant à l'ouverture et en arrière-plan. */
class NotificationPollWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        pollLock.withLock {
            poll()
        }
    }

    private suspend fun poll(): Result {
        val context = applicationContext
        val tokens = EncryptedTokenStore(context)
        val accountId = tokens.userId() ?: return Result.success()
        val coroutine = currentCoroutineContext()
        val manager = NotificationManagerCompat.from(context)
        val canDeliver = {
            coroutine.isActive && tokens.userId() == accountId &&
                tokens.refreshToken() != null && manager.areNotificationsEnabled()
        }
        if (!canDeliver()) return Result.success()

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val previous = if (prefs.getString(KEY_ACCOUNT, null) == accountId) {
            NotificationCheckpoint(
                prefs.getString(KEY_TIME, null)?.let(Instant::parse),
                prefs.getStringSet(KEY_IDS, emptySet()).orEmpty(),
            )
        } else {
            null
        }

        val api = NetworkModule.createAuthenticated(tokens)
        val items = try {
            api.notifications.list()
        } catch (_: IOException) {
            return retryNetwork()
        } catch (error: HttpException) {
            return if (error.code() == 429 || error.code() >= 500) retryNetwork() else Result.success()
        }
        if (!canDeliver()) return Result.success()
        val batch = NotificationCheckpoint.scan(items, previous)
        val actors = if (batch.unread.any { it.actorId() != null }) {
            try {
                api.friendships.list().associate { it.user.id to it.user.displayName }
            } catch (_: IOException) {
                emptyMap()
            } catch (_: HttpException) {
                emptyMap()
            }
        } else {
            emptyMap()
        }
        val publisher = NotificationPublisher(context)
        for (item in batch.unread) {
            if (!canDeliver()) return Result.success()
            try {
                publisher.post(item, actors[item.actorId()], canDeliver)
            } catch (error: SecurityException) {
                if (!canDeliver()) return Result.success()
                throw error
            }
        }
        if (canDeliver() && batch.checkpoint != previous) {
            val saved = prefs.edit()
                .putString(KEY_ACCOUNT, accountId)
                .putString(KEY_TIME, batch.checkpoint.latest?.toString())
                .putStringSet(KEY_IDS, batch.checkpoint.idsAtLatest)
                .commit()
            if (!saved) return retryNetwork()
        }
        return Result.success()
    }

    private fun NotificationDto.actorId(): String? = data["byUserId"] ?: data["fromUserId"]

    private fun retryNetwork(): Result = if (runAttemptCount < 3) Result.retry() else Result.success()

    private companion object {
        val pollLock = Mutex()
        const val PREFS_NAME = "florapin_notification_checkpoint"
        const val KEY_ACCOUNT = "account"
        const val KEY_TIME = "latest_time"
        const val KEY_IDS = "ids_at_latest"
    }
}
