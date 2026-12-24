package com.florapin.app.species

import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Entrée du catalogue botanique local embarqué (TAXREF v18.0, PatriNat / MNHN,
 * Licence Ouverte 2.0). Pur Kotlin / JVM, partagé entre `:app` et `:desktop`.
 */
data class LocalSpecies(
    val scientificName: String,
    val commonName: String,
    val family: String,
    val aliases: List<String> = emptyList(),
    val emoji: String? = null,
) {
    /** Identifiant local stable (nom scientifique canonique). */
    val id: String get() = scientificName
}

/** Résultat de recherche enrichi de l'alias ayant déclenché la correspondance. */
data class LocalSpeciesMatch(
    val species: LocalSpecies,
    val matchedAlias: String? = null,
)

/**
 * Catalogue botanique hors ligne (34 490 espèces acceptées, France + outre-mer,
 * noms français et langues locales/régionales).
 *
 * Chargement paresseux depuis l'asset `taxref-plants-v18.tsv` (non `.gz` pour
 * éviter le renommage/décompression automatique par `aapt2` sur Android ; le
 * ZIP de l'APK/JAR le compresse déjà à ~0,52 Mo).
 * Aucun appel réseau : la recherche reste instantanée, fonctionne hors ligne et
 * ne révèle jamais au serveur ce que l'utilisateur saisit.
 */
class LocalSpeciesCatalog private constructor(
    private val entries: List<IndexedEntry>,
    private val byScientificNorm: Map<String, LocalSpecies>,
) {
    private class IndexedEntry(
        val species: LocalSpecies,
        val sciNorm: String,
        val comNorm: String,
        val aliasNorms: List<String>,
        val hasCommon: Boolean,
        val hasEmoji: Boolean,
    )

    val size: Int get() = entries.size

    /**
     * Recherche insensible à la casse, aux accents et aux tirets/apostrophes
     * sur le nom scientifique, le nom commun et tous les alias locaux.
     *
     * Retourne une liste vide si [query] contient moins de [MIN_QUERY_LENGTH]
     * caractères utiles.
     */
    fun search(query: String, limit: Int = DEFAULT_LIMIT): List<LocalSpecies> =
        searchMatches(query, limit).map { it.species }

    /** Variante retournant également l'alias ayant matché (utile pour l'UI). */
    fun searchMatches(query: String, limit: Int = DEFAULT_LIMIT): List<LocalSpeciesMatch> {
        val needle = normalize(query)
        if (needle.length < MIN_QUERY_LENGTH || limit <= 0) return emptyList()
        val spacedNeedle = " $needle"

        data class Scored(val entry: IndexedEntry, val score: Int, val matchedAlias: String?)

        val matches = ArrayList<Scored>(limit * 2)
        for (entry in entries) {
            var bestScore = Int.MAX_VALUE
            var matchedAlias: String? = null

            when {
                entry.comNorm == needle || entry.sciNorm == needle -> bestScore = 0
                entry.comNorm.startsWith(needle) || entry.sciNorm.startsWith(needle) -> bestScore = 1
                entry.comNorm.contains(spacedNeedle) || entry.sciNorm.contains(spacedNeedle) -> bestScore = 3
                entry.comNorm.contains(needle) || entry.sciNorm.contains(needle) -> bestScore = 5
            }

            if (bestScore > 2 && entry.aliasNorms.isNotEmpty()) {
                for (i in entry.aliasNorms.indices) {
                    val aliasNorm = entry.aliasNorms[i]
                    val aliasScore = when {
                        aliasNorm == needle -> 2
                        aliasNorm.startsWith(needle) -> 4
                        aliasNorm.contains(spacedNeedle) -> 6
                        aliasNorm.contains(needle) -> 7
                        else -> Int.MAX_VALUE
                    }
                    if (aliasScore < bestScore) {
                        bestScore = aliasScore
                        matchedAlias = entry.species.aliases[i]
                    }
                }
            }

            if (bestScore < Int.MAX_VALUE) {
                matches.add(Scored(entry, bestScore, matchedAlias))
            }
        }

        matches.sortWith(
            compareBy<Scored> { it.score }
                .thenByDescending { it.entry.hasEmoji }
                .thenByDescending { it.entry.hasCommon }
                .thenBy { it.entry.species.commonName.ifEmpty { it.entry.species.scientificName } }
                .thenBy { it.entry.species.scientificName },
        )

        val count = minOf(limit, matches.size)
        return (0 until count).map { idx ->
            val m = matches[idx]
            LocalSpeciesMatch(m.entry.species, m.matchedAlias)
        }
    }

    /** Retrouve une espèce par nom scientifique (exact normalisé), puis nom commun/alias. */
    fun findByName(name: String): LocalSpecies? {
        val needle = normalize(name)
        if (needle.isEmpty()) return null
        byScientificNorm[needle]?.let { return it }
        for (entry in entries) {
            if (entry.comNorm == needle) return entry.species
        }
        for (entry in entries) {
            if (entry.aliasNorms.any { it == needle }) return entry.species
        }
        return null
    }

    companion object {
        const val ASSET_FILE_NAME = "taxref-plants-v18.tsv"
        const val MIN_QUERY_LENGTH = 2
        const val DEFAULT_LIMIT = 8

        private val combiningMarks = Regex("\\p{Mn}+")
        private val separators = Regex("['’\\-_]+")
        private val whitespace = Regex("\\s+")

        @Volatile
        private var cached: LocalSpeciesCatalog? = null

        /** Normalise un texte pour recherche sans accents, casse ni tirets. */
        internal fun normalize(raw: String): String {
            if (raw.isBlank()) return ""
            val nfd = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
            return combiningMarks.replace(nfd, "")
                .replace(separators, " ")
                .replace(whitespace, " ")
                .trim()
                .lowercase(Locale.ROOT)
        }

        /**
         * Charge (une seule fois par processus) le catalogue à partir du flux
         * fourni par l'hôte (Android `assets.open` ou JVM `getResourceAsStream`).
         */
        fun loadFromProvider(openStream: () -> InputStream): LocalSpeciesCatalog {
            cached?.let { return it }
            return synchronized(this) {
                cached ?: openStream().use { parseStream(it) }.also { cached = it }
            }
        }

        /**
         * Parse un flux généré par `scripts/generate-taxref-species.py`, qu'il
         * soit en clair (`.tsv`) ou compressé gzip (détection des octets `1F 8B`).
         */
        fun parseStream(input: InputStream): LocalSpeciesCatalog {
            val buffered = if (input.markSupported()) input else BufferedInputStream(input, 8 * 1024)
            buffered.mark(2)
            val b1 = buffered.read()
            val b2 = buffered.read()
            buffered.reset()
            val dataStream: InputStream = if (b1 == 0x1F && b2 == 0x8B) {
                GZIPInputStream(buffered)
            } else {
                buffered
            }
            dataStream.use { stream ->
                return parseReader(BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 32 * 1024))
            }
        }

        /** Parse un flux `.tsv.gz` généré par `scripts/generate-taxref-species.py`. */
        fun parseGzip(input: InputStream): LocalSpeciesCatalog = parseStream(input)

        internal fun parseReader(reader: BufferedReader): LocalSpeciesCatalog {
            var families: List<String> = emptyList()
            val entries = ArrayList<IndexedEntry>(35_000)
            val bySci = HashMap<String, LocalSpecies>(48_000)

            reader.forEachLine { line ->
                if (line.isEmpty()) return@forEachLine
                if (line.startsWith("#f\t")) {
                    families = line.split('\t').drop(1)
                    return@forEachLine
                }
                if (line.startsWith('#')) return@forEachLine

                val parts = line.split('\t')
                if (parts.size < 3) return@forEachLine
                val sci = parts[0]
                val com = parts[1]
                val famIdx = parts[2].toIntOrNull() ?: -1
                val family = families.getOrNull(famIdx).orEmpty()
                val rawAliases = parts.getOrNull(3).orEmpty()
                val aliases = if (rawAliases.isEmpty()) emptyList() else rawAliases.split('|')
                val emoji = parts.getOrNull(4)?.takeIf { it.isNotEmpty() }

                val sp = LocalSpecies(
                    scientificName = sci,
                    commonName = com,
                    family = family,
                    aliases = aliases,
                    emoji = emoji,
                )
                val sciNorm = normalize(sci)
                val comNorm = normalize(com)
                val aliasNorms = if (aliases.isEmpty()) emptyList() else aliases.map(::normalize)
                entries.add(
                    IndexedEntry(
                        species = sp,
                        sciNorm = sciNorm,
                        comNorm = comNorm,
                        aliasNorms = aliasNorms,
                        hasCommon = com.isNotEmpty(),
                        hasEmoji = emoji != null,
                    ),
                )
                bySci[sciNorm] = sp
            }

            return LocalSpeciesCatalog(entries, bySci)
        }
    }
}
