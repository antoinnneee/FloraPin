package com.florapin.app.map

import android.graphics.RectF
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val DIAMETER = 52
private const val RADIUS = 68f
private const val MAX_PREVIEWS = 5

/** Positions en dp. Une place est réservée au reste du groupe dès qu'il ne tient plus. */
internal fun wheelSlots(
    center: Offset,
    count: Int,
    width: Float,
    height: Float,
    occupied: List<Offset>,
): List<Offset> {
    fun available(p: Offset): Boolean {
        if (p.x !in 30f..(width - 30f) || p.y !in 30f..(height - 30f)) return false
        if (p.x > width - 146 && p.y < 104) return false // commandes et boussole
        if (p.y > height - 108 && p.x > width - 108) return false // recentrage
        if (p.y > height - 60 && p.x < 160) return false // attribution
        return occupied.none { (it - p).getDistanceSquared() < 62f * 62f }
    }

    val wanted = minOf(count, MAX_PREVIEWS + 1)
    for (size in wanted downTo minOf(3, wanted)) {
        for (rotation in 0..3) {
            val slots = List(size) { i ->
                val angle = (i + rotation / 4.0) * 2 * PI / size - PI
                center + Offset(cos(angle).toFloat(), sin(angle).toFloat()) * RADIUS
            }
            if (slots.all(::available)) return slots
        }
    }
    return emptyList()
}

private data class Wheel(
    val feature: Feature,
    val center: Offset,
    val slots: List<Offset>,
    val preview: MapGroup,
    val remaining: Int,
)

private fun MapLibreMap.visibleWheels(
    view: MapView,
    source: GeoJsonSource,
    markers: Map<String, FlowerMarker>,
): List<Wheel> {
    if (cameraPosition.zoom < NEAR_ZOOM || view.width == 0 || view.height == 0) return emptyList()
    val density = view.resources.displayMetrics.density
    val area = RectF(0f, 0f, view.width.toFloat(), view.height.toFloat())
    val features = queryRenderedFeatures(area, MapLayers.CLUSTERS, MapLayers.UNCLUSTERED)
    val occupied = mutableListOf<Offset>()
    val clusters = mutableMapOf<Long, Pair<Feature, Offset>>()
    for (feature in features) {
        val point = feature.geometry() as? Point ?: continue
        val pos = projection.toScreenLocation(LatLng(point.latitude(), point.longitude()))
        val cluster = feature.hasProperty("point_count")
        val center = Offset(pos.x / density, pos.y / density - if (cluster) 32f else 25.6f)
        occupied += center
        if (cluster) clusters[feature.getNumberProperty("cluster_id").toLong()] = feature to center
    }
    val screen = Offset(view.width / density, view.height / density)
    // Priorité au groupe le plus proche du centre lorsque deux roues se disputent la place.
    return buildList {
        for ((feature, center) in clusters.values.sortedBy { (it.second - screen / 2f).getDistanceSquared() }) {
            val count = feature.getNumberProperty("point_count").toInt()
            val slots = wheelSlots(center, count, screen.x, screen.y, occupied)
            if (slots.isEmpty()) continue
            val shown = if (slots.size < count || count > MAX_PREVIEWS) slots.size - 1 else count
            val preview = source.photoGroup(feature, markers, shown.toLong()) ?: continue
            if (preview.markers.size != shown) continue
            add(Wheel(feature, center, slots, preview, count - shown))
            occupied += slots
        }
    }
}

@Composable
internal fun MapPhotoWheels(
    view: MapView,
    map: MapLibreMap,
    style: Style,
    markers: Map<String, FlowerMarker>,
    onOpen: (FlowerMarker) -> Unit,
    onMore: (MapGroup) -> Unit,
) {
    val source = remember(style) { style.getSourceAs<GeoJsonSource>(MapLayers.SOURCE) } ?: return
    var wheels by remember(style, markers) { mutableStateOf(emptyList<Wheel>()) }
    DisposableEffect(map, style, markers) {
        fun refresh() {
            if (map.style === style) wheels = map.visibleWheels(view, source, markers)
        }
        val moving = MapLibreMap.OnCameraMoveStartedListener { wheels = emptyList() }
        val settled = MapLibreMap.OnCameraIdleListener { refresh() }
        val rendered = MapView.OnDidBecomeIdleListener { refresh() }
        map.addOnCameraMoveStartedListener(moving)
        map.addOnCameraIdleListener(settled)
        view.addOnDidBecomeIdleListener(rendered)
        refresh()
        onDispose {
            map.removeOnCameraMoveStartedListener(moving)
            map.removeOnCameraIdleListener(settled)
            view.removeOnDidBecomeIdleListener(rendered)
        }
    }

    val colors = MaterialTheme.colorScheme
    for (wheel in wheels) key(wheel.preview.id) {
        Canvas(Modifier.fillMaxSize()) {
            for (slot in wheel.slots) {
                val direction = (slot - wheel.center) / RADIUS
                drawLine(
                    colors.primary.copy(alpha = 0.8f),
                    (wheel.center + direction * 24f) * density,
                    slot * density,
                    1.5.dp.toPx(),
                )
            }
        }
        wheel.slots.forEachIndexed { index, slot ->
            val marker = wheel.preview.markers.getOrNull(index)
            val label = when {
                marker == null && wheel.remaining == 1 -> "Voir la dernière photo"
                marker == null -> "Voir les ${wheel.remaining} autres photos"
                marker.navigable -> "Ouvrir la photo ${index + 1}"
                else -> "Ouvrir la photo d’un ami ${index + 1}"
            }
            Surface(
                modifier = Modifier.absoluteOffset {
                    IntOffset(
                        ((slot.x - DIAMETER / 2) * density).roundToInt(),
                        ((slot.y - DIAMETER / 2) * density).roundToInt(),
                    )
                }.size(DIAMETER.dp).semantics { contentDescription = label },
                shape = CircleShape,
                shadowElevation = 3.dp,
                border = BorderStroke(2.dp, Color.White),
                color = if (marker == null) colors.primary else colors.surfaceVariant,
                onClick = {
                    if (marker != null) onOpen(marker)
                    else source.photoGroup(wheel.feature, markers)?.let { group ->
                        val firstHidden = wheel.preview.markers.size.coerceAtMost(group.markers.lastIndex)
                        onMore(group.copy(startIndex = firstHidden))
                    }
                },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (marker == null) {
                        val amount = if (wheel.remaining > 999) "999+" else "+${wheel.remaining}"
                        Text(amount, color = colors.onPrimary, style = MaterialTheme.typography.titleMedium)
                    } else {
                        Icon(Icons.Outlined.Photo, null)
                        AsyncImage(marker.thumbnailModel, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            }
        }
    }
}
