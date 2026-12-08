package com.florapin.app.crypto

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Registre en mémoire reliant les URLs présignées (normalisées par leur chemin
 * d'objet, sans signature SigV4 éphémère) et les identifiants de fleurs à leurs
 * clés AES-256 déballées. Partagé entre `:app` et `:desktop`.
 */
object MediaKeyRegistry {
    private val keyByPath = ConcurrentHashMap<String, ByteArray>()
    private val contentKeyByFlower = ConcurrentHashMap<String, ByteArray>()
    private val gpsKeyByFlower = ConcurrentHashMap<String, ByteArray>()

    fun registerFlowerKeys(
        flowerId: String,
        contentKey: ByteArray,
        gpsKey: ByteArray? = null,
        urls: Collection<String?> = emptyList(),
    ) {
        contentKeyByFlower[flowerId] = contentKey.copyOf()
        if (gpsKey != null) {
            gpsKeyByFlower[flowerId] = gpsKey.copyOf()
        }
        for (url in urls) {
            if (!url.isNullOrBlank()) {
                normalizePath(url)?.let { keyByPath[it] = contentKey.copyOf() }
            }
        }
    }

    fun keyForUrl(url: String): ByteArray? =
        normalizePath(url)?.let { keyByPath[it]?.copyOf() }

    fun contentKeyForFlower(flowerId: String): ByteArray? =
        contentKeyByFlower[flowerId]?.copyOf()

    fun contentKeyB64ForFlower(flowerId: String): String? =
        contentKeyByFlower[flowerId]?.let { CryptoEngine.encodeBase64(it) }

    fun gpsKeyForFlower(flowerId: String): ByteArray? =
        gpsKeyByFlower[flowerId]?.copyOf()

    fun clear() {
        keyByPath.clear()
        contentKeyByFlower.clear()
        gpsKeyByFlower.clear()
    }

    internal fun normalizePath(url: String): String? {
        val raw = runCatching { URI(url).path }.getOrNull() ?: url.substringBefore('?')
        return raw.takeIf { it.isNotBlank() }
    }
}
