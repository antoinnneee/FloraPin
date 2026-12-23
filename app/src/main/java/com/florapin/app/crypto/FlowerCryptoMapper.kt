package com.florapin.app.crypto

import com.florapin.app.network.dto.FlowerCommentDto
import com.florapin.app.network.dto.FlowerDto
import com.florapin.app.network.dto.SpeciesProposalDto
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.util.regex.Pattern

@JsonClass(generateAdapter = true)
data class EncryptedFlowerMeta(
    val notes: String = "",
    val species: String? = null,
    val tags: List<String> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class EncryptedFlowerGps(
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Double? = null,
)

/**
 * Conversion et déchiffrement transparents des DTOs E2EE (`encryptionVersion == 1`)
 * tout en préservant la compatibilité avec les objets en clair (`encryptionVersion == 0`).
 *
 * Pur Kotlin / JVM (partagé entre `:app` et `:desktop`).
 */
object FlowerCryptoMapper {
    private val moshi = Moshi.Builder().build()
    private val metaAdapter = moshi.adapter(EncryptedFlowerMeta::class.java)
    private val gpsAdapter = moshi.adapter(EncryptedFlowerGps::class.java)
    private val mentionPattern = Pattern.compile(
        "@\\[([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})]",
        Pattern.CASE_INSENSITIVE,
    )

    fun encryptMeta(
        notes: String,
        species: String?,
        tags: List<String>,
        contentKey: ByteArray,
    ): String {
        val json = metaAdapter.toJson(
            EncryptedFlowerMeta(
                notes = notes,
                species = species?.takeIf { it.isNotBlank() },
                tags = tags,
            ),
        )
        return CryptoEngine.encryptText(json, contentKey, CryptoEngine.AAD_FLOWER_META)
    }

    fun decryptMeta(encryptedPayload: String, contentKey: ByteArray): EncryptedFlowerMeta {
        val json = CryptoEngine.decryptText(encryptedPayload, contentKey, CryptoEngine.AAD_FLOWER_META)
        return metaAdapter.fromJson(json) ?: EncryptedFlowerMeta()
    }

    fun encryptGps(
        latitude: Double,
        longitude: Double,
        accuracyM: Double?,
        gpsKey: ByteArray,
    ): String {
        val json = gpsAdapter.toJson(EncryptedFlowerGps(latitude, longitude, accuracyM))
        return CryptoEngine.encryptText(json, gpsKey, CryptoEngine.AAD_FLOWER_GPS)
    }

    fun decryptGps(encryptedGps: String, gpsKey: ByteArray): EncryptedFlowerGps? {
        val json = CryptoEngine.decryptText(encryptedGps, gpsKey, CryptoEngine.AAD_FLOWER_GPS)
        return gpsAdapter.fromJson(json)
    }

    fun decryptFlower(dto: FlowerDto, keyPair: IdentityKeyPair?): FlowerDto {
        if (dto.encryptionVersion == 0) return dto

        val contentKey = dto.wrappedContentKey?.let { wrapped ->
            keyPair?.let { kp ->
                runCatching {
                    CryptoEngine.unwrapKey(wrapped, kp.privateKeyB64, kp.publicKeyB64)
                }.getOrNull()
            }
        } ?: MediaKeyRegistry.contentKeyForFlower(dto.id)
            ?: return dto

        val gpsKey = dto.wrappedGpsKey?.let { wrapped ->
            keyPair?.let { kp ->
                runCatching {
                    CryptoEngine.unwrapKey(wrapped, kp.privateKeyB64, kp.publicKeyB64)
                }.getOrNull()
            }
        } ?: MediaKeyRegistry.gpsKeyForFlower(dto.id)

        val urls = buildList {
            add(dto.imageUrl)
            add(dto.thumbnailUrl)
            for (photo in dto.photos) {
                add(photo.url)
                add(photo.thumbnailUrl)
            }
        }
        MediaKeyRegistry.registerFlowerKeys(
            flowerId = dto.id,
            contentKey = contentKey,
            gpsKey = gpsKey,
            urls = urls,
        )

        val meta = dto.encryptedPayload?.let { payload ->
            runCatching { decryptMeta(payload, contentKey) }.getOrNull()
        }
        val gps = if (gpsKey != null && !dto.encryptedGps.isNullOrBlank()) {
            runCatching { decryptGps(dto.encryptedGps, gpsKey) }.getOrNull()
        } else {
            null
        }

        return dto.copy(
            notes = meta?.notes ?: dto.notes,
            species = if (meta != null) meta.species else dto.species,
            tags = meta?.tags ?: dto.tags,
            metadataDecrypted = meta != null,
            latitude = gps?.latitude ?: dto.latitude,
            longitude = gps?.longitude ?: dto.longitude,
            accuracyM = gps?.accuracyM ?: dto.accuracyM,
        )
    }

    fun encryptComment(body: String, contentKey: ByteArray): String =
        CryptoEngine.encryptText(body, contentKey, CryptoEngine.AAD_COMMENT)

    fun decryptComment(dto: FlowerCommentDto, explicitContentKey: ByteArray? = null): FlowerCommentDto {
        val key = explicitContentKey ?: MediaKeyRegistry.contentKeyForFlower(dto.flowerId)
            ?: return dto

        val body = if (dto.encryptionVersion == 1 && !dto.encryptedBody.isNullOrBlank()) {
            runCatching {
                CryptoEngine.decryptText(dto.encryptedBody, key, CryptoEngine.AAD_COMMENT)
            }.getOrElse { dto.body }
        } else {
            dto.body
        }

        val replyBody = if (dto.replyToEncryptionVersion == 1 && !dto.replyToEncryptedBody.isNullOrBlank()) {
            runCatching {
                CryptoEngine.decryptText(dto.replyToEncryptedBody, key, CryptoEngine.AAD_COMMENT)
            }.getOrElse { dto.replyToBody }
        } else {
            dto.replyToBody
        }

        return dto.copy(body = body, replyToBody = replyBody)
    }

    fun encryptProposal(species: String, contentKey: ByteArray): String =
        CryptoEngine.encryptText(species, contentKey, CryptoEngine.AAD_PROPOSAL)

    fun decryptProposal(dto: SpeciesProposalDto, explicitContentKey: ByteArray? = null): SpeciesProposalDto {
        if (dto.encryptionVersion == 0 || dto.encryptedSpecies.isNullOrBlank()) return dto
        val key = explicitContentKey ?: MediaKeyRegistry.contentKeyForFlower(dto.flowerId)
            ?: return dto
        val species = runCatching {
            CryptoEngine.decryptText(dto.encryptedSpecies, key, CryptoEngine.AAD_PROPOSAL)
        }.getOrElse { dto.species }
        return dto.copy(species = species)
    }

    fun extractMentionUserIds(body: String): List<String> {
        val matcher = mentionPattern.matcher(body)
        val ids = LinkedHashSet<String>()
        while (matcher.find()) {
            matcher.group(1)?.lowercase()?.let { ids.add(it) }
        }
        return ids.toList()
    }
}
