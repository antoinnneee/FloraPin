package com.florapin.app.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

internal const val MAX_CACHED_PHOTO_PINS = 160

/** Suit les identifiants d'images injectés dans un [Style] MapLibre avec éviction LRU bornée. */
internal class StyleImageCache(private val maxEntries: Int = MAX_CACHED_PHOTO_PINS) {
    private val entries = LinkedHashMap<String, Unit>(16, 0.75f, true)

    fun touch(name: String): List<String> {
        entries[name] = Unit
        val evicted = mutableListOf<String>()
        val iterator = entries.entries.iterator()
        while (entries.size > maxEntries && iterator.hasNext()) {
            evicted += iterator.next().key
            iterator.remove()
        }
        return evicted
    }

    fun retainOnly(active: Set<String>): List<String> {
        val removed = mutableListOf<String>()
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val key = iterator.next().key
            if (key !in active) {
                removed += key
                iterator.remove()
            }
        }
        return removed
    }

    fun size(): Int = entries.size
}

/** MapLibre demande uniquement les images des points dégroupés sur ses tuiles. */
@Composable
internal fun BindPhotoPins(
    view: MapView,
    map: MapLibreMap?,
    style: Style?,
    markers: List<FlowerMarker>,
) {
    val currentMarkers = rememberUpdatedState(markers)
    LaunchedEffect(view, map, style) {
        if (style == null || map == null) return@LaunchedEffect
        var photos = emptyMap<String, FlowerMarker>()
        val fallback = pendingPhotoPin(view.context)
        val permits = Semaphore(4)
        val cache = StyleImageCache()

        fun canMutateStyle(): Boolean = map.style === style && style.isFullyLoaded

        fun removeImages(names: List<String>) {
            if (!canMutateStyle()) return
            for (name in names) {
                runCatching { style.removeImage(name) }
            }
        }

        val listener = MapView.OnStyleImageMissingListener { name ->
            val marker = photos[name] ?: return@OnStyleImageMissingListener
            if (!canMutateStyle()) return@OnStyleImageMissingListener
            // Le symbole reste cliquable pendant le décodage et en cas d'échec.
            style.addImage(name, fallback)
            removeImages(cache.touch(name))
            launch {
                val pin = permits.withPermit {
                    loadPhotoPin(view.context, marker.thumbnailModel, 1)
                }
                if (pin != null && canMutateStyle()) {
                    style.addImage(name, pin)
                    removeImages(cache.touch(name))
                }
            }
        }
        view.addOnStyleImageMissingListener(listener)
        try {
            // L'arrivée du flux des amis ne doit pas annuler les vignettes en cours.
            snapshotFlow { currentMarkers.value }.collect { visible ->
                photos = visible.associateBy { it.photoIcon }
                removeImages(cache.retainOnly(photos.keys))
                style.updateFlowerMarkers(visible)
            }
        } finally {
            view.removeOnStyleImageMissingListener(listener)
        }
    }
}
