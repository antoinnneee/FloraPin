package com.florapin.app.sync

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncStatusTest {

    @Test
    fun `en ERROR sans lastSuccessAt le curseur last_sync_at est ignore`() {
        val status = SyncStatus(
            outcome = SyncOutcome.ERROR,
            errorMessage = "Erreur réseau",
            lastSuccessAt = null,
        )
        assertNull(resolveLastSuccessMillis(status, "2026-12-20T19:00:00Z"))
    }

    @Test
    fun `en RUNNING sans lastSuccessAt le curseur last_sync_at est ignore`() {
        val status = SyncStatus(
            outcome = SyncOutcome.RUNNING,
            errorMessage = null,
            lastSuccessAt = null,
        )
        assertNull(resolveLastSuccessMillis(status, "2026-12-20T19:00:00Z"))
    }

    @Test
    fun `un lastSuccessAt precedent est conserve meme si le curseur est plus recent`() {
        val previousSuccess = Instant.parse("2026-12-19T08:30:00Z").toEpochMilli()
        val status = SyncStatus(
            outcome = SyncOutcome.ERROR,
            errorMessage = "Échec après pull",
            lastSuccessAt = previousSuccess,
        )
        assertEquals(
            previousSuccess,
            resolveLastSuccessMillis(status, "2026-12-20T19:00:00Z"),
        )
    }

    @Test
    fun `repli compat sur le curseur en SUCCESS ou IDLE sans lastSuccessAt`() {
        val cursorIso = "2026-12-18T12:00:00Z"
        val expected = Instant.parse(cursorIso).toEpochMilli()

        val success = SyncStatus(SyncOutcome.SUCCESS, null, lastSuccessAt = null)
        val idle = SyncStatus(SyncOutcome.IDLE, null, lastSuccessAt = null)

        assertEquals(expected, resolveLastSuccessMillis(success, cursorIso))
        assertEquals(expected, resolveLastSuccessMillis(idle, cursorIso))
        assertNull(resolveLastSuccessMillis(success, null))
        assertNull(resolveLastSuccessMillis(idle, "invalide"))
    }
}
