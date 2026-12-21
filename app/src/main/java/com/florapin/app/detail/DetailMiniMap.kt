package com.florapin.app.detail

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.view.MotionEvent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import com.florapin.app.BuildConfig
import com.florapin.app.R
import com.florapin.app.data.FlowerEntity
import com.florapin.app.location.GeoPoint
import com.florapin.app.map.FlowerMarker
import com.florapin.app.map.MapLayers
import com.florapin.app.map.MapStyle
import com.florapin.app.map.MapStylePreferences
import com.florapin.app.map.applyMapPalette
import com.florapin.app.map.emojiToBitmap
import com.florapin.app.map.mapTilerStyleUrl
import com.florapin.app.map.rememberMapViewWithLifecycle
import com.florapin.app.map.setupFlowerClustering
import com.florapin.app.map.updateFlowerMarkers
import com.florapin.app.ui.components.BotanicalIcon
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng

private const val MINI_MAP_ZOOM = 16.0
private const val MINI_MAP_NEARBY_RADIUS_METERS = 500.0
private const val MINI_MAP_MAX_NEARBY_FLOWERS = 20
private const val MINI_MAP_TOUCH_SLOP = 18f
private const val MINI_MAP_CURRENT_ICON = "detail-current-flower"
private const val MINI_MAP_NEARBY_ICON = "detail-nearby-flower"
private const val EARTH_RADIUS_METERS = 6_371_000.0

/**
 * Mini-carte interactive (NODE-11) : situe la fleur sur une carte MapLibre avec
 * les autres observations proches, ou affiche les coordonnées sans clé MapTiler.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
internal fun MiniMap(
    point: GeoPoint,
    flowerId: Long,
    nearbyFlowers: List<FlowerEntity>,
    onFlowerClick: (Long) -> Unit,
    height: Dp = 180.dp,
    showMenu: Boolean = true,
) {
    val apiKey = BuildConfig.MAPTILER_API_KEY
    val context = LocalContext.current
    val mapStyle = remember { MapStylePreferences(context).get() }
    Box(modifier = Modifier.fillMaxWidth().height(height)) {
        Card(
            modifier = Modifier.fillMaxSize(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            if (apiKey.isBlank()) {
                MiniMapFallback(point)
            } else {
                MiniMapView(
                    point = point,
                    flowerId = flowerId,
                    nearbyFlowers = nearbyFlowers,
                    apiKey = apiKey,
                    mapStyle = mapStyle,
                    onFlowerClick = onFlowerClick,
                )
            }
        }
        if (showMenu) {
            MiniMapMenu(point, modifier = Modifier.align(Alignment.TopEnd))
        }
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun MiniMapView(
    point: GeoPoint,
    flowerId: Long,
    nearbyFlowers: List<FlowerEntity>,
    apiKey: String,
    mapStyle: MapStyle,
    onFlowerClick: (Long) -> Unit,
) {
    val target = remember(point.latitude, point.longitude) { LatLng(point.latitude, point.longitude) }
    val mapView = rememberMapViewWithLifecycle(mapStyle)
    val currentOnFlowerClick by rememberUpdatedState(onFlowerClick)
    val currentFlowerId by rememberUpdatedState(flowerId)
    val markers = remember(flowerId, point, nearbyFlowers) {
        buildList {
            add(FlowerMarker(flowerId, point.latitude, point.longitude, emoji = MINI_MAP_CURRENT_ICON, navigable = true))
            nearbyFlowers.forEach { nearby ->
                add(
                    FlowerMarker(
                        id = nearby.id,
                        latitude = nearby.latitude ?: return@forEach,
                        longitude = nearby.longitude ?: return@forEach,
                        emoji = MINI_MAP_NEARBY_ICON,
                        navigable = true,
                    ),
                )
            }
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { map ->
            map.addOnMapClickListener { latLng ->
                val screenPoint = map.projection.toScreenLocation(latLng)
                val hitArea = RectF(
                    screenPoint.x - MINI_MAP_TOUCH_SLOP,
                    screenPoint.y - MINI_MAP_TOUCH_SLOP,
                    screenPoint.x + MINI_MAP_TOUCH_SLOP,
                    screenPoint.y + MINI_MAP_TOUCH_SLOP,
                )
                val clickedId = map.queryRenderedFeatures(hitArea, MapLayers.UNCLUSTERED)
                    .firstOrNull { it.hasProperty(MapLayers.PROP_ID) }
                    ?.getNumberProperty(MapLayers.PROP_ID)
                    ?.toLong()
                if (clickedId != null && clickedId != currentFlowerId) {
                    currentOnFlowerClick(clickedId)
                    true
                } else {
                    false
                }
            }
        }
    }

    LaunchedEffect(mapView, target, markers, mapStyle) {
        mapView.getMapAsync { map ->
            map.cameraPosition = CameraPosition.Builder().target(target).zoom(MINI_MAP_ZOOM).build()
            map.setStyle(mapTilerStyleUrl(apiKey, mapStyle)) { style ->
                style.applyMapPalette(mapStyle, mapView.context)
                style.setupFlowerClustering()
                style.addImage(MINI_MAP_CURRENT_ICON, emojiToBitmap("📍", 84))
                style.addImage(MINI_MAP_NEARBY_ICON, emojiToBitmap("📷", 68))
                style.updateFlowerMarkers(markers)
            }
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            mapView.apply {
                setOnTouchListener { view, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> view.parent?.requestDisallowInterceptTouchEvent(true)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    false
                }
            }
        },
    )
}

internal fun findNearbyFlowers(current: FlowerEntity, flowers: List<FlowerEntity>): List<FlowerEntity> {
    val latitude = current.latitude ?: return emptyList()
    val longitude = current.longitude ?: return emptyList()
    return flowers.asSequence()
        .filter { it.id != current.id && it.latitude != null && it.longitude != null }
        .map { flower -> flower to distanceMeters(latitude, longitude, flower.latitude!!, flower.longitude!!) }
        .filter { (_, distance) -> distance <= MINI_MAP_NEARBY_RADIUS_METERS }
        .sortedBy { (_, distance) -> distance }
        .take(MINI_MAP_MAX_NEARBY_FLOWERS)
        .map { (flower, _) -> flower }
        .toList()
}

private fun distanceMeters(latitudeA: Double, longitudeA: Double, latitudeB: Double, longitudeB: Double): Double {
    val latitudeDelta = Math.toRadians(latitudeB - latitudeA)
    val longitudeDelta = Math.toRadians(longitudeB - longitudeA)
    val a = sin(latitudeDelta / 2) * sin(latitudeDelta / 2) +
        cos(Math.toRadians(latitudeA)) * cos(Math.toRadians(latitudeB)) *
        sin(longitudeDelta / 2) * sin(longitudeDelta / 2)
    return 2 * EARTH_RADIUS_METERS * asin(sqrt(a))
}

@Composable
private fun MiniMapMenu(point: GeoPoint, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            BotanicalIcon(R.drawable.ic_more_botanical, "Options de localisation")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Ouvrir dans Maps") },
                leadingIcon = { BotanicalIcon(R.drawable.ic_nav_map, contentDescription = null, size = 24.dp) },
                onClick = { open = false; openPointInMaps(context, point) },
            )
            DropdownMenuItem(
                text = { Text("Copier les coordonnées") },
                leadingIcon = { BotanicalIcon(R.drawable.ic_copy_botanical, contentDescription = null, size = 24.dp) },
                onClick = { open = false; copyPointCoordinates(context, point) },
            )
        }
    }
}

@Composable
private fun MiniMapFallback(point: GeoPoint) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BotanicalIcon(R.drawable.ic_nav_map, contentDescription = null, size = 48.dp)
            Text(
                text = "${"%.5f".format(point.latitude)}, ${"%.5f".format(point.longitude)}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(text = "Carte indisponible (clé MapTiler manquante)", style = MaterialTheme.typography.labelSmall)
        }
    }
}

internal fun openPointInMaps(context: Context, point: GeoPoint) {
    val coords = point.toLatLngString()
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, "geo:$coords?q=$coords".toUri()))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Aucune application de cartes", Toast.LENGTH_SHORT).show()
    }
}

private fun copyPointCoordinates(context: Context, point: GeoPoint) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Coordonnées", point.toLatLngString()))
    Toast.makeText(context, "Coordonnées copiées", Toast.LENGTH_SHORT).show()
}

private fun GeoPoint.toLatLngString(): String =
    String.format(Locale.US, "%.6f,%.6f", latitude, longitude)
