package com.florapin.app.sync

import androidx.work.ListenableWorker
import java.io.IOException
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class SyncRetryPolicyTest {

    private fun httpError(code: Int): HttpException =
        HttpException(Response.error<Unit>(code, "".toResponseBody()))

    @Test
    fun `erreurs HTTP 4xx permanentes retournent failure des la premiere tentative`() {
        for (code in listOf(400, 401, 403, 404, 409, 413, 422)) {
            val error = httpError(code)
            assertFalse("HTTP $code ne doit pas être transitoire", SyncRetryPolicy.isTransient(error))
            assertEquals(
                "HTTP $code doit échouer immédiatement",
                ListenableWorker.Result.failure(),
                SyncRetryPolicy.resultFor(error, runAttemptCount = 0),
            )
        }
    }

    @Test
    fun `erreurs transitoires 408 429 5xx et reseau retentent jusquau plafond puis echouent`() {
        val transientErrors = listOf(
            httpError(408),
            httpError(429),
            httpError(500),
            httpError(503),
            IOException("timeout"),
            IncompleteMediaDownloadException("Téléchargements de photos incomplets"),
        )
        for (error in transientErrors) {
            assertTrue(SyncRetryPolicy.isTransient(error))
            assertEquals(
                ListenableWorker.Result.retry(),
                SyncRetryPolicy.resultFor(error, runAttemptCount = 0),
            )
            assertEquals(
                ListenableWorker.Result.retry(),
                SyncRetryPolicy.resultFor(
                    error,
                    runAttemptCount = SyncRetryPolicy.MAX_RETRY_ATTEMPTS - 1,
                ),
            )
            assertEquals(
                ListenableWorker.Result.failure(),
                SyncRetryPolicy.resultFor(
                    error,
                    runAttemptCount = SyncRetryPolicy.MAX_RETRY_ATTEMPTS,
                ),
            )
        }
    }

    @Test
    fun `fichier manquant et erreurs non-IO retournent failure sans boucle`() {
        assertEquals(
            ListenableWorker.Result.failure(),
            SyncRetryPolicy.resultFor(MissingLocalImageException("absent"), runAttemptCount = 0),
        )
        assertEquals(
            ListenableWorker.Result.failure(),
            SyncRetryPolicy.resultFor(IllegalStateException("bug"), runAttemptCount = 0),
        )
    }

    @Test
    fun `compression borne les tentatives a MAX_RETRY_ATTEMPTS`() {
        assertEquals(
            ListenableWorker.Result.success(),
            SyncRetryPolicy.resultForCompression(allSucceeded = true, runAttemptCount = 0),
        )
        assertEquals(
            ListenableWorker.Result.retry(),
            SyncRetryPolicy.resultForCompression(
                allSucceeded = false,
                runAttemptCount = SyncRetryPolicy.MAX_RETRY_ATTEMPTS - 1,
            ),
        )
        assertEquals(
            ListenableWorker.Result.failure(),
            SyncRetryPolicy.resultForCompression(
                allSucceeded = false,
                runAttemptCount = SyncRetryPolicy.MAX_RETRY_ATTEMPTS,
            ),
        )
    }
}
