package com.florapin.app.sync

import androidx.work.WorkInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncRestoreAndWaitTest {

    @Test
    fun `isRestoringGallery reste actif apres coupure partielle si des medias restent en attente`() {
        assertTrue(isRestoringGallery(lastSyncCursor = null, pendingDownloadsCount = 0))
        assertTrue(isRestoringGallery(lastSyncCursor = "2026-12-23T20:00:00Z", pendingDownloadsCount = 3))
        assertFalse(isRestoringGallery(lastSyncCursor = "2026-12-23T20:00:00Z", pendingDownloadsCount = 0))
    }

    @Test
    fun `shouldKeepWaitingForSync attend RUNNING et la mise en file initiale en ligne`() {
        assertTrue(shouldKeepWaitingForSync(WorkInfo.State.RUNNING, sawRunning = false, offline = false))
        assertTrue(shouldKeepWaitingForSync(WorkInfo.State.RUNNING, sawRunning = true, offline = true))
        assertTrue(shouldKeepWaitingForSync(WorkInfo.State.ENQUEUED, sawRunning = false, offline = false))
        assertTrue(shouldKeepWaitingForSync(WorkInfo.State.BLOCKED, sawRunning = false, offline = false))
    }

    @Test
    fun `shouldKeepWaitingForSync sort hors ligne, en retry ou sur etat terminal`() {
        assertFalse(shouldKeepWaitingForSync(WorkInfo.State.ENQUEUED, sawRunning = false, offline = true))
        assertFalse(shouldKeepWaitingForSync(WorkInfo.State.BLOCKED, sawRunning = false, offline = true))
        assertFalse(shouldKeepWaitingForSync(WorkInfo.State.ENQUEUED, sawRunning = true, offline = false))
        assertFalse(shouldKeepWaitingForSync(WorkInfo.State.SUCCEEDED, sawRunning = true, offline = false))
        assertFalse(shouldKeepWaitingForSync(WorkInfo.State.FAILED, sawRunning = true, offline = false))
        assertFalse(shouldKeepWaitingForSync(WorkInfo.State.CANCELLED, sawRunning = true, offline = false))
        assertFalse(shouldKeepWaitingForSync(null, sawRunning = false, offline = false))
    }
}
