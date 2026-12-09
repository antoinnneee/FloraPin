package com.florapin.app.push

import com.florapin.app.network.dto.NotificationDto
import java.time.Instant
import java.time.format.DateTimeParseException

/** Reprend les notifications récentes sans rejouer l'historique déjà observé. */
internal data class NotificationCheckpoint(
    val latest: Instant? = null,
    val idsAtLatest: Set<String> = emptySet(),
) {
    data class Batch(
        val unread: List<NotificationDto>,
        val checkpoint: NotificationCheckpoint,
    )

    companion object {
        fun scan(items: List<NotificationDto>, previous: NotificationCheckpoint?): Batch {
            val ordered = items.mapNotNull { item ->
                try {
                    Instant.parse(item.createdAt) to item
                } catch (_: DateTimeParseException) {
                    null
                }
            }.sortedBy { it.first }

            val watermark = previous?.latest
            val knownIds = previous?.idsAtLatest.orEmpty()
            val fresh = ordered.filter { (time, item) ->
                watermark == null || time > watermark ||
                    (time == watermark && item.id !in knownIds)
            }
            if (fresh.isEmpty()) return Batch(emptyList(), previous ?: NotificationCheckpoint())

            val latest = fresh.last().first
            val ids = fresh.filter { it.first == latest }.mapTo(mutableSetOf()) { it.second.id }
            if (latest == watermark) ids.addAll(knownIds)
            val unread = if (previous == null) {
                emptyList()
            } else {
                fresh.map { it.second }.filter { it.readAt == null }.distinctBy { it.id }
            }
            return Batch(unread, NotificationCheckpoint(latest, ids))
        }
    }
}
