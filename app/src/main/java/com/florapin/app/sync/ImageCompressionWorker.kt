package com.florapin.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.florapin.app.capture.ImageCompressionEngine
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.PhotoRepository
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.SessionManager
import kotlinx.coroutines.sync.withLock

/** Convertit les captures en WebP en arrière-plan, même en mode 100 % local. */
class ImageCompressionWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = SessionManager.storageLock.withLock {
        val scheduledAccount = inputData.getString(SyncScheduler.KEY_ACCOUNT)
        if (scheduledAccount == null || EncryptedTokenStore(applicationContext).userId() != scheduledAccount) {
            return@withLock Result.success()
        }
        val ok = ImageCompressionEngine(
            FlowerRepository.from(applicationContext),
            PhotoRepository.from(applicationContext),
        ).compressPending()
        SyncRetryPolicy.resultForCompression(ok, runAttemptCount)
    }
}
