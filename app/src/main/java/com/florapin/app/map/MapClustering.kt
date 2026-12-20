package com.florapin.app.map

import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

object MapLayers {
    const val SOURCE = "flowers"
    const val CLUSTERS = "flowers-clusters"
    const val UNCLUSTERED = "flowers-unclustered"
    const val PROP_ID = "id"
    const val PROP_KEY = "markerKey"
    const val PROP_EMOJI = "emoji"
    const val PROP_PHOTO = "photoPin"
    const val SELECTED = "selected-photo"
}

internal const val NEAR_ZOOM = 15.0
internal const val MAX_MAP_ZOOM = 20
internal const val COUNT_PREFIX = "flower-count-"

internal val FlowerMarker.photoIcon: String
    get() {
        val stableSource = when (val model = thumbnailModel) {
            is String -> model.substringBefore('?')
            else -> model
        }
        return "flower-photo-$key-${stableSource.hashCode()}"
    }

// Les vues de détail conservent leur dégroupement à partir du zoom 15.
fun Style.setupFlowerClustering(proximity: Boolean = false) {
    if (getSource(MapLayers.SOURCE) != null) return
    if (!proximity) FlowerEmoji.all.forEach { emoji -> addImage(emoji, emojiToBitmap(emoji)) }
    val options = GeoJsonOptions().withCluster(true).withClusterRadius(56)
    if (proximity) {
        // Même des prises au même endroit restent accessibles au zoom maximal.
        options.withMaxZoom(MAX_MAP_ZOOM + 1).withClusterMaxZoom(MAX_MAP_ZOOM)
    } else {
        options.withClusterMaxZoom(14)
    }
    addSource(GeoJsonSource(MapLayers.SOURCE, FeatureCollection.fromFeatures(emptyList()), options))

    addLayer(
        SymbolLayer(MapLayers.UNCLUSTERED, MapLayers.SOURCE).withProperties(
            iconImage(Expression.get(if (proximity) MapLayers.PROP_PHOTO else MapLayers.PROP_EMOJI)),
            iconSize(if (proximity) 0.8f else 0.6f),
            iconOffset(arrayOf(0f, if (proximity) -32f else 0f)),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ).withFilter(Expression.not(Expression.has("point_count"))),
    )

    // Décalage en dp dans le repère de l'écran pour laisser le point GPS visible.
    val shift = arrayOf(0f, if (proximity) -32f else 0f)
    addLayer(
        SymbolLayer(MapLayers.CLUSTERS, MapLayers.SOURCE).withProperties(
            iconOffset(shift),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ).withFilter(Expression.has("point_count")),
    )
    showClusterPhoto(null)
}

/** Une seule vignette active, sans recréer la source ni les groupes. */
internal fun Style.showClusterPhoto(clusterId: Long?) {
    val number = Expression.toString(Expression.get("point_count"))
    val badge = Expression.concat(Expression.literal(COUNT_PREFIX), number)
    val image = if (clusterId == null) badge else Expression.switchCase(
        Expression.eq(Expression.get("cluster_id"), clusterId),
        Expression.literal(MapLayers.SELECTED),
        badge,
    )
    getLayerAs<SymbolLayer>(MapLayers.CLUSTERS)?.setProperties(iconImage(image))
}

fun Style.updateFlowerMarkers(markers: List<FlowerMarker>) {
    val source = getSourceAs<GeoJsonSource>(MapLayers.SOURCE) ?: return
    val features = markers.map { marker ->
        Feature.fromGeometry(Point.fromLngLat(marker.longitude, marker.latitude)).apply {
            addStringProperty(MapLayers.PROP_KEY, marker.key)
            addStringProperty(MapLayers.PROP_PHOTO, marker.photoIcon)
            if (marker.navigable) addNumberProperty(MapLayers.PROP_ID, marker.id)
            addStringProperty(MapLayers.PROP_EMOJI, marker.emoji)
        }
    }
    source.setGeoJson(FeatureCollection.fromFeatures(features))
}
