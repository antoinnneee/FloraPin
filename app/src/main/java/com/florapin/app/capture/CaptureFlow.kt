package com.florapin.app.capture

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.florapin.app.data.AlbumRepository
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.PhotoRepository
import com.florapin.app.location.GeoPoint
import com.florapin.app.location.GpsFixState
import com.florapin.app.location.LocationProvider
import com.florapin.app.permission.AppPermission
import com.florapin.app.permission.PermissionsScreen
import com.florapin.app.permission.isGranted
import com.florapin.app.permission.rememberMultiplePermissionsState
import com.florapin.app.sync.SyncScheduler
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Intervalle de sondage de la position pendant la visée (indicateur de fix GPS).
 * Assez court pour refléter rapidement l'obtention d'un fix, sans marteler le
 * Localisation GNSS native via LocationManager.
 */
private const val GPS_PROBE_INTERVAL_MS = 3_000L
internal const val GPS_PREFETCH_MAX_AGE_MS = 15_000L
private const val TIMING_TAG = "CaptureTiming"

/** Indique si une position pré-chargée pendant la visée est encore assez fraîche. */
internal fun isFreshPrefetchedFix(
    fixedAtElapsedMs: Long?,
    nowElapsedMs: Long,
    maxAgeMs: Long = GPS_PREFETCH_MAX_AGE_MS,
): Boolean = fixedAtElapsedMs != null && (nowElapsedMs - fixedAtElapsedMs) in 0..maxAgeMs

/**
 * État de la récupération GPS pour la capture courante.
 *
 * `internal` (et non `private`) pour permettre aux tests UI de piloter directement
 * l'écran de revue [CapturedPhotoScreen] avec une source d'image factice, sans
 * caméra réelle (voir `CaptureFlowTest`).
 */
internal sealed interface LocationState {
    data object Loading : LocationState
    data class Available(val point: GeoPoint) : LocationState
    data object Unavailable : LocationState
}

/**
 * Photo qui vient d'être prise et est en cours de revue. La première photo d'un
 * groupe est la couverture (portée par la fleur) ; les suivantes sont des photos
 * additionnelles (table `flower_photos`).
 *
 * `internal` pour la testabilité (cf. [LocationState]).
 */
internal sealed interface Captured {
    val uri: Uri

    data class Cover(override val uri: Uri) : Captured
    data class Added(override val uri: Uri, val photoId: Long) : Captured
}

/**
 * Flux complet de capture (NODE-6 + NODE-7) :
 * 1. s'assure que la permission caméra est accordée (la localisation est
 *    demandée en même temps mais reste optionnelle) ;
 * 2. affiche l'aperçu caméra ;
 * 3. après chaque prise, propose d'**annuler** la photo, d'en **ajouter** une
 *    autre au même groupe (même fleur), ou de **terminer**.
 *
 * La synchronisation cloud est déclenchée à « Terminer » : on pousse alors la
 * fleur et toutes ses photos en une fois (et une annulation avant n'a donc rien
 * envoyé au serveur).
 */
@Composable
fun CaptureFlow(
    modifier: Modifier = Modifier,
    /** Album local cible ; la première photo y est rattachée dès sa persistance. */
    albumId: Long? = null,
    onFinished: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (permissions, requestPermissions) = rememberMultiplePermissionsState(
        permissions = listOf(AppPermission.CAMERA, AppPermission.LOCATION),
    )
    val cameraGranted = permissions.statuses[AppPermission.CAMERA]?.isGranted == true
    val locationGranted = permissions.statuses[AppPermission.LOCATION]?.isGranted == true

    val locationProvider = remember(context) { LocationProvider(context) }
    val flowerRepo = remember(context) { FlowerRepository.from(context) }
    val photoRepo = remember(context) { PhotoRepository.from(context) }
    val albumRepo = remember(context) { AlbumRepository.from(context) }
    var albumName by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(albumId) {
        albumName = albumId?.let { albumRepo.getById(it)?.name }
    }

    // Identifiant de la fleur du groupe en cours (null tant qu'aucune photo prise).
    var flowerId: Long? by rememberSaveable { mutableStateOf(null) }
    var photoCount by rememberSaveable { mutableIntStateOf(0) }
    // URI brut renvoyé par la caméra, en attente de persistance.
    var pendingUri: Uri? by remember { mutableStateOf(null) }
    // Horodatage monotone du dernier appui sur l'obturateur (mesure de latence).
    var lastShutterElapsedMs: Long? by remember { mutableStateOf(null) }
    // Enrichissement GPS différé si la couverture a été enregistrée avant le fix.
    var pendingGpsEnrichment by rememberSaveable { mutableStateOf(false) }
    // Photo actuellement en revue (null => on affiche la caméra).
    var captured: Captured? by remember { mutableStateOf(null) }
    var locationState: LocationState by remember { mutableStateOf(LocationState.Loading) }
    // État du fix GPS affiché pendant la visée : permet d'avertir *avant* la
    // prise si aucune position n'est disponible (et non après coup).
    var gpsFix: GpsFixState by remember { mutableStateOf(GpsFixState.Searching) }
    var gpsFixElapsedMs: Long? by remember { mutableStateOf(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Invalide toute position pré-chargée lorsque l'écran quitte le premier plan
    // afin d'éviter de réutiliser un fix d'avant un déplacement.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                gpsFix = GpsFixState.Searching
                gpsFixElapsedMs = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Pré-charge la position dès l'ouverture de la capture (dès que la permission
    // localisation est accordée) et sonde en continu tant que l'aperçu caméra est
    // affiché. Suspendu pendant la persistance et la revue.
    LaunchedEffect(locationGranted, cameraGranted, captured, pendingUri) {
        if (!locationGranted) {
            if (cameraGranted) {
                gpsFix = GpsFixState.Unavailable
                gpsFixElapsedMs = null
            }
            return@LaunchedEffect
        }
        if (captured != null || pendingUri != null) return@LaunchedEffect
        while (isActive) {
            val startedAt = SystemClock.elapsedRealtime()
            val point = runCatching { locationProvider.currentLocation() }.getOrNull()
            val completedAt = SystemClock.elapsedRealtime()
            val elapsedMs = completedAt - startedAt
            Log.d(TIMING_TAG, "gps_probe_done found=${point != null} elapsedMs=$elapsedMs")
            if (point != null) {
                gpsFix = GpsFixState.Fixed(point)
                gpsFixElapsedMs = completedAt
            } else {
                gpsFix = GpsFixState.Unavailable
                gpsFixElapsedMs = null
            }
            delay(GPS_PROBE_INTERVAL_MS)
        }
    }

    // Persiste la photo immédiatement sans bloquer l'affichage de la revue sur le
    // GPS : la première photo réutilise le fix déjà obtenu ou déclenche un
    // enrichissement asynchrone en arrière-plan.
    LaunchedEffect(pendingUri) {
        val uri = pendingUri ?: return@LaunchedEffect
        val shutterAt = lastShutterElapsedMs
        val deliveredAt = SystemClock.elapsedRealtime()
        val path = uri.path
        if (path == null) {
            pendingUri = null
            return@LaunchedEffect
        }
        val existing = flowerId
        if (existing == null) {
            val freshPrefetch = isFreshPrefetchedFix(gpsFixElapsedMs, deliveredAt)
            val initialPoint = if (freshPrefetch) (gpsFix as? GpsFixState.Fixed)?.point else null
            locationState = when {
                initialPoint != null -> LocationState.Available(initialPoint)
                locationGranted -> LocationState.Loading
                else -> LocationState.Unavailable
            }
            val id = runCatching {
                flowerRepo.saveCapture(imagePath = path, location = initialPoint)
            }.getOrNull()
            val dbSavedAt = SystemClock.elapsedRealtime()
            Log.d(
                TIMING_TAG,
                "db_saved cover=${id != null} gpsPrefetched=${initialPoint != null} " +
                    "fromDeliverMs=${dbSavedAt - deliveredAt} " +
                    "fromShutterMs=${shutterAt?.let { dbSavedAt - it } ?: -1}",
            )
            if (id != null) {
                albumId?.let { targetAlbumId ->
                    runCatching { albumRepo.addFlower(targetAlbumId, id) }
                }
                flowerId = id
                photoCount = 1
                pendingGpsEnrichment = initialPoint == null && locationGranted
                captured = Captured.Cover(uri)
                val shownAt = SystemClock.elapsedRealtime()
                Log.d(
                    TIMING_TAG,
                    "review_shown cover fromShutterMs=${shutterAt?.let { shownAt - it } ?: -1}",
                )
            }
        } else {
            val photoId = runCatching {
                photoRepo.addLocalPhoto(existing, path)
            }.getOrNull()
            val dbSavedAt = SystemClock.elapsedRealtime()
            Log.d(
                TIMING_TAG,
                "db_saved added=${photoId != null} fromDeliverMs=${dbSavedAt - deliveredAt} " +
                    "fromShutterMs=${shutterAt?.let { dbSavedAt - it } ?: -1}",
            )
            if (photoId != null) {
                photoCount += 1
                captured = Captured.Added(uri, photoId)
            }
        }
        pendingUri = null
    }

    // Complète la position en arrière-plan si la couverture a été enregistrée
    // avant l'obtention du premier fix GPS. Annulé automatiquement si la capture
    // est annulée ou quittée.
    LaunchedEffect(flowerId, pendingGpsEnrichment) {
        val id = flowerId ?: return@LaunchedEffect
        if (!pendingGpsEnrichment) return@LaunchedEffect
        val startedAt = SystemClock.elapsedRealtime()
        Log.d(TIMING_TAG, "gps_enrich_start flowerId=$id")
        val point = runCatching { locationProvider.currentLocation() }.getOrNull()
        val completedAt = SystemClock.elapsedRealtime()
        val elapsedMs = completedAt - startedAt
        Log.d(TIMING_TAG, "gps_enrich_done flowerId=$id found=${point != null} elapsedMs=$elapsedMs")
        if (point != null) {
            runCatching { flowerRepo.updateLocation(id, point) }
            gpsFix = GpsFixState.Fixed(point)
            gpsFixElapsedMs = completedAt
            locationState = LocationState.Available(point)
        } else {
            locationState = LocationState.Unavailable
        }
        pendingGpsEnrichment = false
    }

    val cancelCapturedPhoto: () -> Unit = {
        val c = captured
        if (c != null) scope.launch {
            when (c) {
                is Captured.Cover -> {
                    // Annule entièrement la capture (fleur mono-photo).
                    pendingGpsEnrichment = false
                    gpsFix = GpsFixState.Searching
                    gpsFixElapsedMs = null
                    flowerId?.let { id ->
                        albumId?.let { albumRepo.removeFlower(it, id) }
                        flowerRepo.getById(id)?.let { flowerRepo.delete(it) }
                    }
                    flowerId = null
                    photoCount = 0
                }

                is Captured.Added -> {
                    // Retire seulement cette photo additionnelle.
                    photoRepo.hardDelete(c.photoId)
                    photoCount = (photoCount - 1).coerceAtLeast(1)
                }
            }
            c.uri.path?.let { runCatching { File(it).delete() } }
            captured = null
        }
    }

    BackHandler(enabled = captured != null) {
        cancelCapturedPhoto()
    }

    when {
        !cameraGranted -> {
            PermissionsScreen(
                state = permissions,
                onRequest = requestPermissions,
                modifier = modifier,
            )
        }

        captured == null -> {
            CameraScreen(
                onPhotoSaved = { uri -> if (pendingUri == null) pendingUri = uri },
                gpsFix = gpsFix,
                modifier = modifier,
                isSavingPhoto = pendingUri != null,
                onShutterTimestamp = { lastShutterElapsedMs = it },
            )
        }

        else -> {
            CapturedPhotoScreen(
                captured = captured!!,
                photoCount = photoCount,
                locationState = locationState,
                albumName = albumName,
                onCancelPhoto = cancelCapturedPhoto,
                onAddAnother = { captured = null },
                onFinish = {
                    scope.launch {
                        // Pousse la fleur et toutes ses photos d'un coup ; no-op si
                        // la synchronisation cloud est désactivée (reste sur l'appareil).
                        if (flowerId != null) SyncScheduler.processCapture(context)
                        onFinished()
                    }
                },
                modifier = modifier,
            )
        }
    }
}

/**
 * Aperçu de la photo prise + actions (annuler / ajouter au groupe / terminer).
 *
 * `internal` + [VisibleForTesting] : c'est le point d'entrée testable du flux de
 * capture (l'aperçu caméra CameraX n'est pas instrumentable sur émulateur).
 */
@VisibleForTesting
@Composable
internal fun CapturedPhotoScreen(
    captured: Captured,
    photoCount: Int,
    locationState: LocationState,
    albumName: String? = null,
    onCancelPhoto: () -> Unit,
    onAddAnother: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = captured.uri,
                contentDescription = "Photo capturée",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "📸 $photoCount photo${if (photoCount > 1) "s" else ""} dans ce groupe",
                style = MaterialTheme.typography.titleMedium,
            )
            albumName?.let {
                Text(
                    text = "Ajoutée à « $it »",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            LocationLine(locationState)
            Button(
                onClick = onFinish,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Terminer")
            }
            OutlinedButton(
                onClick = onAddAnother,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("➕ Ajouter une photo")
            }
            TextButton(
                onClick = onCancelPhoto,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (captured is Captured.Cover) {
                        "Annuler cette capture"
                    } else {
                        "Annuler cette photo"
                    },
                )
            }
        }
    }
}

@Composable
private fun LocationLine(state: LocationState) {
    val text = when (state) {
        LocationState.Loading -> "📍 Localisation en cours…"
        is LocationState.Available -> "📍 ${state.point.format()}"
        LocationState.Unavailable -> "📍 Localisation indisponible"
    }
    Text(text = text, style = MaterialTheme.typography.bodyMedium)
}
