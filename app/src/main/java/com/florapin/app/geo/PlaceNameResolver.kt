package com.florapin.app.geo

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Résout 100 % hors ligne des coordonnées GPS en nom de lieu lisible
 * (lieu-dit/repère naturel + commune via [OfflinePlaceIndex], avec repli sur
 * la subdivision administrative via [RegionResolver]).
 *
 * N'utilise plus `android.location.Geocoder` : aucune coordonnée GPS ne quitte
 * l'appareil.
 */
object PlaceNameResolver {
    private data class AreaKey(val latitude: Int, val longitude: Int, val wideZone: Boolean)

    private val cache = ConcurrentHashMap<AreaKey, String>()

    suspend fun resolve(context: Context, latitude: Double, longitude: Double): String? =
        withContext(Dispatchers.IO) {
            val key = AreaKey(
                latitude = (latitude * CACHE_PRECISION).roundToInt(),
                longitude = (longitude * CACHE_PRECISION).roundToInt(),
                wideZone = false,
            )
            cache[key]?.let { return@withContext it }

            val locality = OfflinePlaceIndex.fromAssetsOrNull(context)
                ?.resolve(latitude, longitude)
                ?: resolveRegion(context, latitude, longitude)
            locality?.also { cache[key] = it }
        }

    /**
     * Suggère un nom de lieu pour une zone de carte hors ligne d'emprise [spanKm].
     */
    suspend fun resolveZoneName(
        context: Context,
        latitude: Double,
        longitude: Double,
        spanKm: Double,
    ): String? = withContext(Dispatchers.IO) {
        val wide = spanKm >= WIDE_ZONE_SPAN_KM
        val key = AreaKey(
            latitude = (latitude * CACHE_PRECISION).roundToInt(),
            longitude = (longitude * CACHE_PRECISION).roundToInt(),
            wideZone = wide,
        )
        cache[key]?.let { return@withContext it }

        val locality = OfflinePlaceIndex.fromAssetsOrNull(context)
            ?.resolveZoneName(latitude, longitude, spanKm)
            ?: resolveRegion(context, latitude, longitude)
        locality?.also { cache[key] = it }
    }

    private suspend fun resolveRegion(context: Context, latitude: Double, longitude: Double): String? {
        val resolver = RegionResolver.fromAssetsOrNull(context) ?: return null
        return withContext(Dispatchers.Default) {
            resolver.resolve(latitude, longitude)?.name
        }
    }

    private const val CACHE_PRECISION = 10_000.0
    private const val WIDE_ZONE_SPAN_KM = 8.0
}
