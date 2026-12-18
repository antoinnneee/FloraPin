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
        val listener = MapView.OnStyleImageMissingListener { name ->
            val marker = photos[name] ?: return@OnStyleImageMissingListener
            if (map.style !== style) return@OnStyleImageMissingListener
            // Le symbole reste cliquable pendant le décodage et en cas d'échec.
            style.addImage(name, fallback)
            launch {
                val pin = permits.withPermit {
                    loadPhotoPin(view.context, marker.thumbnailModel, 1)
                }
                if (pin != null && map.style === style) style.addImage(name, pin)
            }
        }
        view.addOnStyleImageMissingListener(listener)
        try {
            // L'arrivée du flux des amis ne doit pas annuler les vignettes en cours.
            snapshotFlow { currentMarkers.value }.collect { visible ->
                photos = visible.associateBy { it.photoIcon }
                style.updateFlowerMarkers(visible)
            }
        } finally {
            view.removeOnStyleImageMissingListener(listener)
        }
    }
}
