package com.florapin.app.push

import com.florapin.app.network.dto.NotificationDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationCheckpointTest {
    @Test
    fun `la premiere verification ne rejoue pas les notifications existantes`() {
        val existing = item("older", 1)
        val baseline = NotificationCheckpoint.scan(listOf(existing), null)

        assertTrue(baseline.unread.isEmpty())
        val fresh = item("fresh", 2)
        val next = NotificationCheckpoint.scan(listOf(fresh, existing), baseline.checkpoint)
        assertEquals(listOf(fresh), next.unread)
        assertTrue(NotificationCheckpoint.scan(listOf(fresh, existing), next.checkpoint).unread.isEmpty())
    }

    @Test
    fun `un resultat vide au demarrage permet de signaler la premiere notification`() {
        val baseline = NotificationCheckpoint.scan(emptyList(), null)
        val first = item("first", 1)

        assertEquals(listOf(first), NotificationCheckpoint.scan(listOf(first), baseline.checkpoint).unread)
    }

    @Test
    fun `les notifications lues et celles devenues visibles apres une suppression restent silencieuses`() {
        val newest = item("newest", 3)
        val baseline = NotificationCheckpoint.scan(listOf(newest), null)
        val old = item("old", 2)
        val read = item("read", 4).copy(readAt = "2026-12-09T12:00:05Z")

        val next = NotificationCheckpoint.scan(listOf(read, old), baseline.checkpoint)
        assertTrue(next.unread.isEmpty())
        assertTrue(NotificationCheckpoint.scan(listOf(old), next.checkpoint).unread.isEmpty())
    }

    @Test
    fun `des notifications distinctes au meme instant sont chacune signalees une fois`() {
        val first = item("first", 2)
        val second = item("second", 2)
        val newest = item("newest", 3)
        val baseline = NotificationCheckpoint.scan(listOf(first), null)

        val next = NotificationCheckpoint.scan(listOf(second, first), baseline.checkpoint)
        assertEquals(listOf(second), next.unread)
        val last = NotificationCheckpoint.scan(listOf(newest, first, second), next.checkpoint)
        assertEquals(listOf(newest), last.unread)
    }

    private fun item(id: String, second: Int) = NotificationDto(
        id = id,
        type = "flower_liked",
        createdAt = "2026-12-09T12:00:0${second}Z",
    )
}
