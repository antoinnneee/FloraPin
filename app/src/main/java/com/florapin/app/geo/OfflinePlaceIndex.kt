package com.florapin.app.geo

import android.content.Context
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max

/**
 * Index géographique hors ligne (format `FPL1` compressé gzip) basé sur GeoNames
 * (CC BY 4.0) : communes, villes mondiales, hameaux/lieux-dits et repères
 * naturels (forêts, cols, sommets).
 *
 * Stocké en tableaux primitifs plats avec indexation par grille spatiale
 * 0,25° × 0,25° pour minimiser l'empreinte mémoire et résoudre un lieu en moins
 * d'une milliseconde, 100 % sur l'appareil (aucune requête réseau ni fuite GPS).
 */
class OfflinePlaceIndex private constructor(
    private val latE4: IntArray,
    private val lonE4: IntArray,
    private val kinds: ByteArray,
    private val nameOffsets: IntArray,
    private val nameBytes: ByteArray,
    private val cellKeys: IntArray,
    private val cellStarts: IntArray,
    private val cellEnds: IntArray,
) {
    val size: Int
        get() = latE4.size

    /**
     * Résout un nom de lieu lisible pour une fleur géolocalisée :
     * combine lieu-dit / repère naturel proche et commune lorsque pertinent
     * (ex. « L'Abbaye, Cendras », « Mont Aigoual, Valleraugue »), ou « Près de … »
     * entre 5 et 25 km d'une localité.
     */
    fun resolve(latitude: Double, longitude: Double): String? {
        val candidates = findNearest(latitude, longitude) ?: return null
        val townIdx = candidates.townIdx
        val townDist = candidates.townDistKm
        val spotIdx = candidates.spotIdx
        val spotDist = candidates.spotDistKm

        val townName = if (townIdx >= 0 && townDist <= MAX_TOWN_KM) nameAt(townIdx) else null
        val spotName = if (spotIdx >= 0 && spotDist <= MAX_SPOT_FALLBACK_KM) nameAt(spotIdx) else null

        // En plein cœur de la commune / ville : inutile d'ajouter un lieu-dit plus éloigné.
        if (townName != null && townDist <= TOWN_CENTER_KM && (spotName == null || townDist <= spotDist)) {
            return townName
        }

        // Lieu-dit ou site naturel tout proche (≤ 2,5 km) : enrichi par la commune voisine.
        if (spotName != null && spotDist <= SPOT_NEAR_KM) {
            return formatSpotWithTown(spotName, townName, townDist, MAX_TOWN_FOR_NEAR_SPOT_KM)
        }

        // Commune ou ville proche (≤ 5 km).
        if (townName != null && townDist <= TOWN_DIRECT_KM) {
            return townName
        }

        // Site naturel / hameau isolé (2,5 à 4,5 km) : ex. forêt ou col de montagne.
        if (spotName != null && spotDist <= MAX_SPOT_FALLBACK_KM) {
            return formatSpotWithTown(spotName, townName, townDist, MAX_TOWN_FOR_REMOTE_SPOT_KM)
        }

        // En pleine nature entre 5 et 25 km d'une commune.
        if (townName != null) {
            return "Près de $townName"
        }

        return null
    }

    /**
     * Suggère un nom concis pour une zone de carte hors ligne :
     * privilégie la commune/ville principale pour une zone large (`spanKm >= 8`),
     * et inclut le lieu-dit/repère naturel pour un zoom local (`spanKm < 8`).
     */
    fun resolveZoneName(latitude: Double, longitude: Double, spanKm: Double): String? {
        if (spanKm < ZONE_LOCAL_SPAN_KM) {
            return resolve(latitude, longitude)
        }
        val candidates = findNearest(latitude, longitude) ?: return null
        if (candidates.townIdx >= 0 && candidates.townDistKm <= MAX_ZONE_TOWN_KM) {
            return nameAt(candidates.townIdx)
        }
        if (candidates.spotIdx >= 0 && candidates.spotDistKm <= MAX_SPOT_FALLBACK_KM) {
            return nameAt(candidates.spotIdx)
        }
        return null
    }

    private fun formatSpotWithTown(
        spotName: String,
        townName: String?,
        townDistKm: Double,
        maxTownKm: Double,
    ): String {
        if (townName != null && townDistKm <= maxTownKm && !sameNormalizedName(spotName, townName)) {
            return "$spotName, $townName"
        }
        return spotName
    }

    private data class NearestCandidates(
        val townIdx: Int,
        val townDistKm: Double,
        val spotIdx: Int,
        val spotDistKm: Double,
    )

    private fun findNearest(latitude: Double, longitude: Double): NearestCandidates? {
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        if (latitude < -90.0 || latitude > 90.0 || longitude < -180.0 || longitude > 180.0) {
            return null
        }
        if (cellKeys.isEmpty()) return null

        val centerCellLat = cellLatOf(latitude)
        val centerCellLon = cellLonOf(longitude)
        val cosLat = max(0.05, cos(Math.toRadians(latitude)))

        var bestTownIdx = -1
        var bestTownDist = Double.POSITIVE_INFINITY
        var bestSpotIdx = -1
        var bestSpotDist = Double.POSITIVE_INFINITY

        for (dLat in -1..1) {
            val cLat = centerCellLat + dLat
            if (cLat < 0 || cLat >= LAT_CELLS) continue
            for (dLon in -1..1) {
                val cLon = Math.floorMod(centerCellLon + dLon, LON_CELLS)
                val key = cLat * LON_CELLS + cLon
                val bucket = cellKeys.binarySearch(key)
                if (bucket < 0) continue

                val start = cellStarts[bucket]
                val end = cellEnds[bucket]
                for (i in start until end) {
                    val pLat = latE4[i] / COORD_SCALE
                    val pLon = lonE4[i] / COORD_SCALE
                    val distKm = approxDistanceKm(latitude, longitude, pLat, pLon, cosLat)
                    val kind = kinds[i].toInt()
                    if (kind >= KIND_COMMUNE) {
                        if (distKm < bestTownDist) {
                            bestTownDist = distKm
                            bestTownIdx = i
                        }
                    } else {
                        if (distKm < bestSpotDist) {
                            bestSpotDist = distKm
                            bestSpotIdx = i
                        }
                    }
                }
            }
        }

        if (bestTownIdx < 0 && bestSpotIdx < 0) return null
        return NearestCandidates(
            townIdx = bestTownIdx,
            townDistKm = bestTownDist,
            spotIdx = bestSpotIdx,
            spotDistKm = bestSpotDist,
        )
    }

    private fun nameAt(index: Int): String =
        nameBytes.decodeToString(nameOffsets[index], nameOffsets[index + 1])

    companion object {
        const val ASSET_NAME = "places-offline.bin.gz"

        const val KIND_NATURAL: Byte = 0
        const val KIND_LOCALITY: Byte = 1
        const val KIND_COMMUNE: Byte = 2
        const val KIND_CITY: Byte = 3

        private const val MAGIC = 0x46504C31 // "FPL1"
        private const val COORD_SCALE = 10_000.0
        private const val CELLS_PER_DEGREE = 4.0
        private const val LAT_CELLS = 721
        private const val LON_CELLS = 1440
        private const val KM_PER_DEGREE_LAT = 111.32

        private const val TOWN_CENTER_KM = 0.8
        private const val SPOT_NEAR_KM = 2.5
        private const val TOWN_DIRECT_KM = 5.0
        private const val MAX_SPOT_FALLBACK_KM = 4.5
        private const val MAX_TOWN_FOR_NEAR_SPOT_KM = 15.0
        private const val MAX_TOWN_FOR_REMOTE_SPOT_KM = 20.0
        private const val MAX_TOWN_KM = 25.0
        private const val MAX_ZONE_TOWN_KM = 30.0
        private const val ZONE_LOCAL_SPAN_KM = 8.0

        @Volatile
        private var cached: OfflinePlaceIndex? = null

        @Volatile
        private var loadAttempted = false

        fun fromAssetsOrNull(context: Context): OfflinePlaceIndex? {
            cached?.let { return it }
            return synchronized(this) {
                cached?.let { return@synchronized it }
                if (loadAttempted) return@synchronized null
                loadAttempted = true
                runCatching {
                    val assets = context.applicationContext.assets
                    // AAPT peut décompresser le .gz et retirer son suffixe dans l'APK.
                    try {
                        assets.open(ASSET_NAME.removeSuffix(".gz")).use {
                            loadRaw(DataInputStream(BufferedInputStream(it, 64 * 1024)))
                        }
                    } catch (_: FileNotFoundException) {
                        assets.open(ASSET_NAME).use { loadGzip(it) }
                    }
                }.getOrNull()?.also { cached = it }
            }
        }

        /** Charge un flux gzip au format binaire `FPL1` (utilisable hors Android en test). */
        fun loadGzip(input: InputStream): OfflinePlaceIndex =
            GZIPInputStream(BufferedInputStream(input, 32 * 1024)).use { gz ->
                loadRaw(DataInputStream(BufferedInputStream(gz, 64 * 1024)))
            }

        /** Construit un index en mémoire à partir d'une liste de lieux (pratique pour les tests). */
        fun fromEntries(entries: List<Entry>): OfflinePlaceIndex {
            val sorted = entries.sortedWith(
                compareBy<Entry>(
                    { cellKeyOf(it.latitude, it.longitude) },
                    { -it.kind.toInt() },
                    { it.latitude },
                    { it.longitude },
                ),
            )
            val count = sorted.size
            val latE4 = IntArray(count)
            val lonE4 = IntArray(count)
            val kinds = ByteArray(count)
            val nameOffsets = IntArray(count + 1)
            val namesOut = ByteArrayOutputStream(count * 14)

            for (i in 0 until count) {
                val e = sorted[i]
                latE4[i] = Math.round(e.latitude * COORD_SCALE).toInt()
                lonE4[i] = Math.round(e.longitude * COORD_SCALE).toInt()
                kinds[i] = e.kind
                nameOffsets[i] = namesOut.size()
                namesOut.write(e.name.encodeToByteArray())
            }
            nameOffsets[count] = namesOut.size()
            return buildWithGrid(latE4, lonE4, kinds, nameOffsets, namesOut.toByteArray())
        }

        private fun loadRaw(data: DataInputStream): OfflinePlaceIndex {
            val magic = data.readInt()
            require(magic == MAGIC) { "Format d'index géographique invalide." }
            val count = data.readInt()
            require(count >= 0) { "Nombre de lieux invalide." }

            val latE4 = IntArray(count)
            val lonE4 = IntArray(count)
            val kinds = ByteArray(count)
            val nameOffsets = IntArray(count + 1)
            val namesOut = ByteArrayOutputStream(max(1024, count * 13))
            val nameScratch = ByteArray(255)

            for (i in 0 until count) {
                latE4[i] = data.readInt()
                lonE4[i] = data.readInt()
                kinds[i] = data.readByte()
                val nameLen = data.readUnsignedByte()
                data.readFully(nameScratch, 0, nameLen)
                nameOffsets[i] = namesOut.size()
                namesOut.write(nameScratch, 0, nameLen)
            }
            nameOffsets[count] = namesOut.size()

            return buildWithGrid(latE4, lonE4, kinds, nameOffsets, namesOut.toByteArray())
        }

        private fun buildWithGrid(
            latE4: IntArray,
            lonE4: IntArray,
            kinds: ByteArray,
            nameOffsets: IntArray,
            nameBytes: ByteArray,
        ): OfflinePlaceIndex {
            val count = latE4.size
            if (count == 0) {
                return OfflinePlaceIndex(
                    latE4, lonE4, kinds, nameOffsets, nameBytes,
                    IntArray(0), IntArray(0), IntArray(0),
                )
            }

            // Premier passage : compter les cellules distinctes (les entrées sont déjà triées par cellule).
            var distinctCells = 0
            var prevKey = Int.MIN_VALUE
            for (i in 0 until count) {
                val key = cellKeyOf(latE4[i] / COORD_SCALE, lonE4[i] / COORD_SCALE)
                if (key != prevKey) {
                    distinctCells++
                    prevKey = key
                }
            }

            val cellKeys = IntArray(distinctCells)
            val cellStarts = IntArray(distinctCells)
            val cellEnds = IntArray(distinctCells)
            var bucket = -1
            prevKey = Int.MIN_VALUE
            for (i in 0 until count) {
                val key = cellKeyOf(latE4[i] / COORD_SCALE, lonE4[i] / COORD_SCALE)
                if (key != prevKey) {
                    if (bucket >= 0) cellEnds[bucket] = i
                    bucket++
                    cellKeys[bucket] = key
                    cellStarts[bucket] = i
                    prevKey = key
                }
            }
            if (bucket >= 0) cellEnds[bucket] = count

            return OfflinePlaceIndex(
                latE4 = latE4,
                lonE4 = lonE4,
                kinds = kinds,
                nameOffsets = nameOffsets,
                nameBytes = nameBytes,
                cellKeys = cellKeys,
                cellStarts = cellStarts,
                cellEnds = cellEnds,
            )
        }

        private fun cellLatOf(latitude: Double): Int =
            floor((latitude + 90.0) * CELLS_PER_DEGREE).toInt().coerceIn(0, LAT_CELLS - 1)

        private fun cellLonOf(longitude: Double): Int =
            Math.floorMod(floor((longitude + 180.0) * CELLS_PER_DEGREE).toInt(), LON_CELLS)

        private fun cellKeyOf(latitude: Double, longitude: Double): Int =
            cellLatOf(latitude) * LON_CELLS + cellLonOf(longitude)

        private fun approxDistanceKm(
            lat1: Double,
            lon1: Double,
            lat2: Double,
            lon2: Double,
            cosLat: Double,
        ): Double {
            var dLon = abs(lon2 - lon1)
            if (dLon > 180.0) dLon = 360.0 - dLon
            val dx = dLon * KM_PER_DEGREE_LAT * cosLat
            val dy = (lat2 - lat1) * KM_PER_DEGREE_LAT
            return hypot(dx, dy)
        }

        private fun sameNormalizedName(a: String, b: String): Boolean =
            normalizeForCompare(a) == normalizeForCompare(b)

        private fun normalizeForCompare(text: String): String {
            val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
            val sb = StringBuilder(decomposed.length)
            for (ch in decomposed) {
                if (Character.getType(ch) == Character.NON_SPACING_MARK.toInt()) continue
                if (ch.isLetterOrDigit()) sb.append(ch.lowercaseChar())
            }
            return sb.toString().lowercase(Locale.ROOT)
        }
    }

    data class Entry(
        val latitude: Double,
        val longitude: Double,
        val kind: Byte,
        val name: String,
    )
}
