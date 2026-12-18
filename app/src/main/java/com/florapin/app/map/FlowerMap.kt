package com.florapin.app.map

import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

@Composable
internal fun FlowerMap(
    mapRef: MutableState<MapLibreMap?>,
    markers: List<FlowerMarker>,
    selectedStyle: MapStyle,
    styleBuilder: () -> Style.Builder,
    locationGranted: Boolean,
    offlineRegions: List<OfflineMapRegionUi>,
    onOpen: (FlowerMarker) -> Unit,
    modifier: Modifier = Modifier,
    initialCamera: CameraPosition = CameraPosition.Builder().target(LatLng(46.6, 2.5)).zoom(4.0).build(),
    controls: @Composable BoxScope.(dismiss: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val mapView = rememberMapViewWithLifecycle(selectedStyle)
    val map = mapRef.value
    val currentOpen by rememberUpdatedState(onOpen)
    var style by remember(selectedStyle, map) { mutableStateOf<Style?>(null) }
    var group by remember(style, markers) { mutableStateOf<MapGroup?>(null) }
    var active by remember(group) { mutableStateOf(group?.let { it.markers[it.startIndex] }) }
    val currentActive by rememberUpdatedState(active)
    BackHandler(enabled = group != null) { group = null }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { ready ->
            ready.setMaxZoomPreference(MAX_MAP_ZOOM.toDouble())
            ready.cameraPosition = initialCamera
            val density = context.resources.displayMetrics.density
            ready.uiSettings.setCompassMargins(0, (72 * density).toInt(), (12 * density).toInt(), 0)
            mapRef.value = ready
        }
    }

    LaunchedEffect(map, selectedStyle) {
        map?.setStyle(styleBuilder()) { loaded ->
            loaded.applyMapPalette(selectedStyle, context)
            loaded.setupFlowerClustering(proximity = true)
            style = loaded
        }
    }
    LaunchedEffect(style, locationGranted) {
        val loaded = style ?: return@LaunchedEffect
        if (locationGranted) map?.enableMyLocation(context, loaded)
    }
    LaunchedEffect(offlineRegions, style) { style?.updateOfflineRegionLayers(offlineRegions) }
    val byKey = remember(markers) { markers.associateBy { it.key } }
    BindPhotoPins(mapView, map, style, markers)

    LaunchedEffect(style, group, active) {
        val loaded = style ?: return@LaunchedEffect
        val selection = group
        loaded.showClusterPhoto(null)
        if (selection != null) {
            val pin = loadPhotoPin(context, active?.thumbnailModel, selection.markers.size)
            if (pin != null && loaded.isFullyLoaded && map?.style === loaded) {
                loaded.addImage(MapLayers.SELECTED, pin)
                loaded.showClusterPhoto(selection.id)
            }
        }
    }

    DisposableEffect(map, style, markers) {
        val loaded = style
        if (map == null || loaded == null) return@DisposableEffect onDispose {}

        val onMove = MapLibreMap.OnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) group = null
        }
        val onClick = MapLibreMap.OnMapClickListener { point ->
            val previous = group
            group = null
            map.handleFlowerTap(loaded, point, byKey, context.resources.displayMetrics.density, currentOpen) { tapped ->
                if (previous?.id == tapped.id) {
                    currentActive?.let(currentOpen)
                } else {
                    group = tapped
                    map.animateCamera(CameraUpdateFactory.newLatLng(LatLng(tapped.latitude, tapped.longitude)))
                }
            }
        }
        map.addOnCameraMoveStartedListener(onMove)
        map.addOnMapClickListener(onClick)
        onDispose {
            map.removeOnCameraMoveStartedListener(onMove)
            map.removeOnMapClickListener(onClick)
        }
    }

    Column(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { mapView })
            val loaded = style
            if (group == null && map != null && loaded != null) {
                MapPhotoWheels(mapView, map, loaded, byKey, onOpen) { tapped ->
                    group = tapped
                    map.animateCamera(CameraUpdateFactory.newLatLng(LatLng(tapped.latitude, tapped.longitude)))
                }
            }
            controls { group = null }
        }
        group?.let { selection ->
            key(selection.id) {
                MapPhotoStrip(
                    group = selection,
                    active = active ?: selection.markers.first(),
                    onSelect = { active = it },
                    onOpen = onOpen,
                    onDismiss = { group = null },
                )
            }
        }
    }
}

private fun MapLibreMap.handleFlowerTap(
    style: Style,
    latLng: LatLng,
    markers: Map<String, FlowerMarker>,
    density: Float,
    open: (FlowerMarker) -> Unit,
    select: (MapGroup) -> Unit,
): Boolean {
    val screen = projection.toScreenLocation(latLng)
    val hit = RectF(screen.x, screen.y, screen.x, screen.y).apply { inset(-10f * density, -10f * density) }
    val feature = queryRenderedFeatures(hit, MapLayers.CLUSTERS, MapLayers.UNCLUSTERED).firstOrNull()
        ?: return false
    if (!feature.hasProperty("point_count")) {
        val marker = markers[feature.getStringProperty(MapLayers.PROP_KEY)] ?: return false
        open(marker)
        return true
    }

    val source = style.getSourceAs<GeoJsonSource>(MapLayers.SOURCE) ?: return false
    val point = feature.geometry() as? Point ?: return false
    val zoom = cameraPosition.zoom
    if (zoom < NEAR_ZOOM) {
        val expansion = runCatching { source.getClusterExpansionZoom(feature).toDouble() }.getOrNull()
        val targetZoom = expansion?.takeIf { it > zoom } ?: (zoom + 2)
        animateCamera(CameraUpdateFactory.newLatLngZoom(
            LatLng(point.latitude(), point.longitude()), minOf(targetZoom, NEAR_ZOOM),
        ))
        return true
    }

    val group = source.photoGroup(feature, markers) ?: return false
    select(group)
    return true
}

internal fun GeoJsonSource.photoGroup(
    feature: Feature,
    markers: Map<String, FlowerMarker>,
    limit: Long = Long.MAX_VALUE,
): MapGroup? {
    val point = feature.geometry() as? Point ?: return null
    val count = minOf(feature.getNumberProperty("point_count").toLong(), limit)
    val leaves = runCatching { getClusterLeaves(feature, count, 0).features() }.getOrNull()
    val members = leaves.orEmpty().mapNotNull { markers[it.getStringProperty(MapLayers.PROP_KEY)] }
    if (members.isEmpty()) return null
    return MapGroup(feature.getNumberProperty("cluster_id").toLong(), members, point.latitude(), point.longitude())
}
