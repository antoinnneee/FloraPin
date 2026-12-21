package com.florapin.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Accès ponctuel à la position via le [LocationManager] natif d'Android
 * (puce GNSS / satellites `GPS_PROVIDER` uniquement — aucune dépendance à
 * Google Play Services ni au fournisseur réseau Google).
 *
 * L'appelant doit s'être assuré qu'une permission de localisation est accordée
 * (gérée par le module permission) — sinon [currentLocation] renvoie `null`.
 */
class LocationProvider(
    context: Context,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {

    private val appContext = context.applicationContext
    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private fun hasFinePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    private fun hasCoarsePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Demande une position fraîche issue du récepteur GNSS natif (`GPS_PROVIDER`),
     * bornée par [timeoutMs].
     *
     * - Si un fix satellite très récent (≤ 15 s, précision ≤ 35 m) est déjà en
     *   cache système, il est retourné immédiatement.
     * - Si l'acquisition expire (ex. en intérieur), repli sur le dernier fix
     *   satellite connu s'il a moins de 5 minutes.
     * - Si seule `ACCESS_COARSE_LOCATION` est accordée, lecture passive sans
     *   jamais solliciter de fournisseur réseau Google.
     *
     * @return la position, ou `null` si la permission manque, si le GPS est
     * désactivé ou si aucun fix récent n'est disponible.
     */
    @SuppressLint("MissingPermission") // vérifié explicitement via hasFinePermission / hasCoarsePermission
    suspend fun currentLocation(): GeoPoint? {
        val manager = locationManager ?: return null
        val fine = hasFinePermission()
        val coarse = hasCoarsePermission()
        if (!fine && !coarse) return null

        val nowMs = System.currentTimeMillis()
        val nowElapsedNanos = SystemClock.elapsedRealtimeNanos()

        // Sans permission FINE, Android n'autorise pas GPS_PROVIDER : on lit
        // uniquement PASSIVE_PROVIDER (aucune requête réseau active).
        if (!fine) {
            val passive = runCatching {
                manager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
            }.getOrNull()
            return passive
                ?.takeIf { isValidCoordinate(it.latitude, it.longitude) }
                ?.takeIf { isAcceptableFallback(locationAgeMs(it, nowElapsedNanos, nowMs)) }
                ?.toGeoPoint()
        }

        val lastGps = runCatching {
            manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        }.getOrNull()?.takeIf { isValidCoordinate(it.latitude, it.longitude) }

        if (lastGps != null && isImmediateFresh(locationAgeMs(lastGps, nowElapsedNanos, nowMs), lastGps.accuracy)) {
            return lastGps.toGeoPoint()
        }

        val gpsEnabled = runCatching {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        }.getOrDefault(false)

        if (!gpsEnabled) {
            return lastGps
                ?.takeIf { isAcceptableFallback(locationAgeMs(it, nowElapsedNanos, nowMs)) }
                ?.toGeoPoint()
        }

        val fresh = withTimeoutOrNull(timeoutMs) {
            requestSingleGpsFix(manager)
        }?.takeIf { isValidCoordinate(it.latitude, it.longitude) }
        if (fresh != null) {
            return fresh.toGeoPoint()
        }

        val fallbackNowMs = System.currentTimeMillis()
        val fallbackNowElapsedNanos = SystemClock.elapsedRealtimeNanos()
        val latestCached = runCatching {
            manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        }.getOrNull()?.takeIf { isValidCoordinate(it.latitude, it.longitude) } ?: lastGps

        return latestCached
            ?.takeIf { isAcceptableFallback(locationAgeMs(it, fallbackNowElapsedNanos, fallbackNowMs)) }
            ?.toGeoPoint()
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun requestSingleGpsFix(manager: LocationManager): Location? =
        suspendCancellableCoroutine { continuation ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                runCatching {
                    manager.getCurrentLocation(
                        LocationManager.GPS_PROVIDER,
                        signal,
                        ContextCompat.getMainExecutor(appContext),
                    ) { location ->
                        if (continuation.isActive) continuation.resume(location)
                    }
                }.onFailure {
                    if (continuation.isActive) continuation.resume(null)
                }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { manager.removeUpdates(this) }
                        if (continuation.isActive) continuation.resume(location)
                    }

                    override fun onProviderDisabled(provider: String) {
                        runCatching { manager.removeUpdates(this) }
                        if (continuation.isActive) continuation.resume(null)
                    }

                    override fun onProviderEnabled(provider: String) = Unit

                    @Deprecated("Deprecated in Android API 29")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                }
                continuation.invokeOnCancellation {
                    runCatching { manager.removeUpdates(listener) }
                }
                runCatching {
                    manager.requestSingleUpdate(
                        LocationManager.GPS_PROVIDER,
                        listener,
                        Looper.getMainLooper(),
                    )
                }.onFailure {
                    runCatching { manager.removeUpdates(listener) }
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }

    companion object {
        internal const val DEFAULT_TIMEOUT_MS = 8_000L
        internal const val IMMEDIATE_FRESH_MAX_AGE_MS = 15_000L
        internal const val IMMEDIATE_FRESH_MAX_ACCURACY_M = 35f
        internal const val FALLBACK_MAX_AGE_MS = 5 * 60_000L
        private const val NANOS_PER_MS = 1_000_000L

        internal fun locationAgeMs(
            locationTimeMs: Long,
            nowMs: Long,
        ): Long = nowMs - locationTimeMs

        /**
         * Privilégie l'horloge monotone (`elapsedRealtimeNanos`) afin de rester
         * insensible aux sauts d'horloge réseau/fuseau ; retombe sur `time` si
         * le fournisseur ne renseigne pas l'horodatage monotone.
         */
        internal fun locationAgeMs(
            elapsedRealtimeNanos: Long,
            nowElapsedNanos: Long,
            locationTimeMs: Long,
            nowMs: Long,
        ): Long = if (elapsedRealtimeNanos > 0L && nowElapsedNanos > 0L) {
            (nowElapsedNanos - elapsedRealtimeNanos) / NANOS_PER_MS
        } else {
            nowMs - locationTimeMs
        }

        private fun locationAgeMs(
            location: Location,
            nowElapsedNanos: Long,
            nowMs: Long,
        ): Long = locationAgeMs(
            elapsedRealtimeNanos = location.elapsedRealtimeNanos,
            nowElapsedNanos = nowElapsedNanos,
            locationTimeMs = location.time,
            nowMs = nowMs,
        )

        internal fun isValidCoordinate(latitude: Double, longitude: Double): Boolean =
            latitude.isFinite() &&
                longitude.isFinite() &&
                latitude in -90.0..90.0 &&
                longitude in -180.0..180.0

        internal fun isImmediateFresh(ageMs: Long, accuracyMeters: Float): Boolean =
            ageMs in 0..IMMEDIATE_FRESH_MAX_AGE_MS &&
                accuracyMeters > 0f &&
                accuracyMeters <= IMMEDIATE_FRESH_MAX_ACCURACY_M

        internal fun isAcceptableFallback(ageMs: Long): Boolean =
            ageMs in 0..FALLBACK_MAX_AGE_MS

        private fun Location.toGeoPoint(): GeoPoint = GeoPoint(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracy,
        )
    }
}
