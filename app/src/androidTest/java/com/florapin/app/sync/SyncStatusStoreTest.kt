package com.florapin.app.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.florapin.app.data.AccountStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SyncStatusStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun reset() {
        context.getSharedPreferences(
            AccountStorage.current(context).name("florapin_sync_status"),
            Context.MODE_PRIVATE,
        ).edit().clear().commit()
    }

    @Test
    fun markSuccess_recordsTimestamp_andRunningOrErrorPreserveIt() {
        val store = SyncStatusStore(context)
        assertNull(store.read().lastSuccessAt)

        val successTime = 1_700_000_000_000L
        store.markSuccess(successTime)
        assertEquals(SyncOutcome.SUCCESS, store.read().outcome)
        assertEquals(successTime, store.read().lastSuccessAt)

        store.markRunning()
        assertEquals(SyncOutcome.RUNNING, store.read().outcome)
        assertEquals(successTime, store.read().lastSuccessAt)

        store.markError("Erreur de test")
        val afterError = store.read()
        assertEquals(SyncOutcome.ERROR, afterError.outcome)
        assertEquals("Erreur de test", afterError.errorMessage)
        assertEquals(successTime, afterError.lastSuccessAt)
    }
}
