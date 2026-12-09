package com.florapin.app.push

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.florapin.app.network.auth.EncryptedTokenStore
import java.util.concurrent.TimeUnit

internal object NotificationScheduler {
    private const val PERIODIC = "florapin-notifications-periodic"
    private const val IMMEDIATE = "florapin-notifications-now"
    private const val INTERVAL_MINUTES = 15L
    private val network = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun schedule(context: Context) {
        val tokens = EncryptedTokenStore(context)
        if (tokens.refreshToken() == null || tokens.userId() == null) return

        val manager = WorkManager.getInstance(context)
        manager.enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<NotificationPollWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                .setConstraints(network)
                .setInitialDelay(INTERVAL_MINUTES, TimeUnit.MINUTES)
                .build(),
        )
        manager.enqueueUniqueWork(
            IMMEDIATE,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<NotificationPollWorker>()
                .setConstraints(network)
                .build(),
        )
    }

    fun stop(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(PERIODIC)
        manager.cancelUniqueWork(IMMEDIATE)
        NotificationManagerCompat.from(context).cancelAll()
    }
}
