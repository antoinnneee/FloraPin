package com.florapin.app.map

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapView

/**
 * Crée un [MapView] MapLibre et relaie les évènements de cycle de vie Compose
 * vers ses callbacks (onStart/onResume/onPause/onStop). La destruction dans
 * `onDispose` s'assure toujours d'appeler `onPause()` puis `onStop()` avant
 * `onDestroy()` (évite les crashs natifs EGL au `popBackStack()`).
 */
@Composable
fun rememberMapViewWithLifecycle(style: MapStyle): MapView {
    val currentStyle = rememberUpdatedState(style)
    val context = LocalContext.current
    val mapView = remember {
        // Doit précéder toute création de MapView.
        MapLibre.getInstance(context)
        MapView(context).apply {
            id = View.generateViewId()
            onCreate(null)
            // Le chiffre est dessiné localement, même si les polices du fond
            // sont indisponibles. Seuls les nombres visibles sont rasterisés.
            getMapAsync { map ->
                addOnStyleImageMissingListener { name ->
                    if (name.startsWith(COUNT_PREFIX)) {
                        val count = name.removePrefix(COUNT_PREFIX).toIntOrNull()
                        if (count != null) {
                            val dark = currentStyle.value.usesDarkPalette(context)
                            map.style?.addImage(name, clusterBadge(context, count, dark))
                        }
                    }
                }
            }
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (!started) {
                        mapView.onStart()
                        started = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!started) {
                        mapView.onStart()
                        started = true
                    }
                    if (!resumed) {
                        mapView.onResume()
                        resumed = true
                    }
                    mapView.visibility = View.VISIBLE
                }
                Lifecycle.Event.ON_PAUSE -> {
                    // Une MapView contient une surface native qui peut rester
                    // dessinée jusqu'à la fin de la transition Compose. La masquer
                    // dès la perte du focus évite qu'elle disparaisse après le
                    // reste de l'écran lors d'un retour/navigation.
                    mapView.visibility = View.INVISIBLE
                    if (resumed) {
                        mapView.onPause()
                        resumed = false
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    mapView.visibility = View.INVISIBLE
                    if (resumed) {
                        mapView.onPause()
                        resumed = false
                    }
                    if (started) {
                        mapView.onStop()
                        started = false
                    }
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.visibility = View.INVISIBLE
            if (resumed) {
                mapView.onPause()
                resumed = false
            }
            if (started) {
                mapView.onStop()
                started = false
            }
            mapView.onDestroy()
        }
    }
    return mapView
}
