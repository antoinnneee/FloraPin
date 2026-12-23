package com.florapin.app.data

import com.florapin.app.crypto.CryptoEngine
import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.IdentityKeyPair
import com.florapin.app.crypto.MediaKeyRegistry
import com.florapin.app.network.dto.CreateFlowerRequest
import com.florapin.app.network.dto.FlowerDto
import com.florapin.app.network.dto.PushItem
import com.florapin.app.network.dto.UpdateFlowerRequest
import java.time.Instant

/** Conversions entre l'entité Room locale et les DTOs de l'API. */

private fun Long.toIso(): String = Instant.ofEpochMilli(this).toString()

private fun String.isoToEpochMillis(): Long = Instant.parse(this).toEpochMilli()

/** Métadonnées de capture locale → requête de création serveur. */
fun FlowerEntity.toCreateRequest(): CreateFlowerRequest = CreateFlowerRequest(
    takenAt = createdAt.toIso(),
    latitude = latitude,
    longitude = longitude,
    accuracyM = accuracyMeters?.toDouble(),
    notes = notes,
    visibility = visibility,
    feedIncludeGps = feedIncludeGps,
    species = species,
    tags = tags.ifEmpty { null },
)

/** Clé persistée par capture, indépendante du compteur local sur les nouvelles bases. */
fun FlowerEntity.toPushItem(): PushItem = PushItem(
    localId = clientId,
    takenAt = createdAt.toIso(),
    latitude = latitude,
    longitude = longitude,
    accuracyM = accuracyMeters?.toDouble(),
    notes = notes,
    visibility = visibility,
    feedIncludeGps = feedIncludeGps,
    species = species,
    tags = tags.ifEmpty { null },
)

/**
 * Construit un élément de push chiffré E2EE v1 si [keyPair] est disponible, et
 * renvoie l'entité locale enrichie des clés symétriques à persister dans Room.
 */
fun FlowerEntity.toEncryptedPushItem(keyPair: IdentityKeyPair?): Pair<PushItem, FlowerEntity> {
    if (keyPair == null) return toPushItem() to this

    val contentKey = contentKeyB64
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { CryptoEngine.decodeBase64(it) }.getOrNull() }
        ?: CryptoEngine.generateAesKey()
    val contentKeyStr = CryptoEngine.encodeBase64(contentKey)
    val encryptedPayload = FlowerCryptoMapper.encryptMeta(notes, species, tags, contentKey)
    val wrappedContentKey = CryptoEngine.wrapKey(contentKey, keyPair.publicKeyB64)

    var gpsKeyStr = gpsKeyB64
    var encryptedGps: String? = null
    var wrappedGpsKey: String? = null
    val lat = latitude
    val lon = longitude
    if (lat != null && lon != null) {
        val gpsKey = gpsKeyStr
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { CryptoEngine.decodeBase64(it) }.getOrNull() }
            ?: CryptoEngine.generateAesKey()
        gpsKeyStr = CryptoEngine.encodeBase64(gpsKey)
        encryptedGps = FlowerCryptoMapper.encryptGps(lat, lon, accuracyMeters?.toDouble(), gpsKey)
        wrappedGpsKey = CryptoEngine.wrapKey(gpsKey, keyPair.publicKeyB64)
    }

    val updatedEntity = copy(
        encryptionVersion = 1,
        contentKeyB64 = contentKeyStr,
        gpsKeyB64 = gpsKeyStr,
    )
    val item = PushItem(
        localId = clientId,
        takenAt = createdAt.toIso(),
        latitude = null,
        longitude = null,
        accuracyM = null,
        notes = "",
        visibility = visibility,
        feedIncludeGps = feedIncludeGps,
        species = null,
        tags = emptyList(),
        encryptionVersion = 1,
        encryptedPayload = encryptedPayload,
        encryptedGps = encryptedGps,
        wrappedContentKey = wrappedContentKey,
        wrappedGpsKey = wrappedGpsKey,
    )
    return item to updatedEntity
}

/**
 * Assure qu'une fleur E2EE v1 dotée de coordonnées GPS possède sa clé symétrique
 * `gpsKeyB64` persistée localement avant un PATCH serveur.
 */
fun FlowerEntity.withEnsuredGpsKey(): FlowerEntity {
    if (encryptionVersion != 1 || latitude == null || longitude == null) return this
    if (!gpsKeyB64.isNullOrBlank()) return this
    val gpsKey = CryptoEngine.generateAesKey()
    return copy(gpsKeyB64 = CryptoEngine.encodeBase64(gpsKey))
}

/** Requête PATCH pour mettre à jour une fleur (chiffrée v1 ou en clair v0). */
fun FlowerEntity.toUpdateRequest(keyPair: IdentityKeyPair?): UpdateFlowerRequest {
    val explicitClearGps = latitude == null && longitude == null && gpsKeyB64 == ""
    val keyStr = contentKeyB64?.takeIf { it.isNotBlank() }
    if (encryptionVersion == 1 && keyStr != null) {
        val contentKey = runCatching { CryptoEngine.decodeBase64(keyStr) }.getOrNull()
        if (contentKey != null) {
            val encryptedPayload = FlowerCryptoMapper.encryptMeta(notes, species, tags, contentKey)
            var encryptedGps: String? = null
            var wrappedGpsKey: String? = null
            val lat = latitude
            val lon = longitude
            if (lat != null && lon != null) {
                val gpsKey = gpsKeyB64
                    ?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { CryptoEngine.decodeBase64(it) }.getOrNull() }
                    ?: CryptoEngine.generateAesKey()
                encryptedGps = FlowerCryptoMapper.encryptGps(lat, lon, accuracyMeters?.toDouble(), gpsKey)
                if (keyPair != null) {
                    wrappedGpsKey = CryptoEngine.wrapKey(gpsKey, keyPair.publicKeyB64)
                }
            }
            return UpdateFlowerRequest(
                visibility = visibility,
                feedIncludeGps = feedIncludeGps,
                clearGps = if (explicitClearGps) true else null,
                encryptionVersion = 1,
                encryptedPayload = encryptedPayload,
                encryptedGps = encryptedGps,
                wrappedGpsKey = wrappedGpsKey,
            )
        }
    }
    return UpdateFlowerRequest(
        notes = notes,
        visibility = visibility,
        feedIncludeGps = feedIncludeGps,
        latitude = if (!explicitClearGps) latitude else null,
        longitude = if (!explicitClearGps) longitude else null,
        accuracyM = if (!explicitClearGps && latitude != null && longitude != null) accuracyMeters?.toDouble() else null,
        clearGps = if (explicitClearGps) true else null,
        species = species,
        tags = tags,
    )
}

/** Enregistre les clés locales de la fleur dans [MediaKeyRegistry] si disponibles. */
fun FlowerEntity.registerLocalKeys() {
    val sid = serverId ?: return
    val keyStr = contentKeyB64?.takeIf { it.isNotBlank() } ?: return
    if (encryptionVersion != 1) return
    val contentKey = runCatching { CryptoEngine.decodeBase64(keyStr) }.getOrNull() ?: return
    val gpsKey = gpsKeyB64?.takeIf { it.isNotBlank() }
        ?.let { runCatching { CryptoEngine.decodeBase64(it) }.getOrNull() }
    MediaKeyRegistry.registerFlowerKeys(
        flowerId = sid,
        contentKey = contentKey,
        gpsKey = gpsKey,
        urls = listOf(remoteImageUrl, remoteThumbnailUrl),
    )
}

/**
 * Applique l'état serveur à une ligne locale existante (réconciliation) :
 * conserve l'id local et le chemin image, marque comme synchronisée.
 */
fun FlowerDto.applyTo(local: FlowerEntity): FlowerEntity {
    val metadataAvailable = encryptionVersion == 0 || metadataDecrypted
    val replaceSpecies = if (encryptionVersion == 0) speciesExplicit else metadataDecrypted
    val nextSpecies = when {
        replaceSpecies -> species
        else -> species ?: local.species
    }
    val keepLocalSpeciesCache =
        encryptionVersion > 0 &&
            metadataDecrypted &&
            species != null &&
            species == local.species &&
            speciesId == null &&
            speciesRef == null
    val nextSpeciesId = when {
        !replaceSpecies -> speciesId ?: local.speciesId
        keepLocalSpeciesCache -> local.speciesId
        else -> speciesId
    }
    val nextSpeciesScientificName = when {
        !replaceSpecies -> speciesRef?.scientificName ?: local.speciesScientificName
        keepLocalSpeciesCache -> local.speciesScientificName
        else -> speciesRef?.scientificName
    }
    val nextSpeciesCommonName = when {
        !replaceSpecies -> speciesRef?.commonName ?: local.speciesCommonName
        keepLocalSpeciesCache -> local.speciesCommonName
        else -> speciesRef?.commonName
    }
    val registryContentKey = MediaKeyRegistry.contentKeyB64ForFlower(id)
    val registryGpsKey = MediaKeyRegistry.gpsKeyForFlower(id)?.let { CryptoEngine.encodeBase64(it) }
    return local.copy(
        serverId = id,
        notes = if (metadataAvailable) notes else local.notes,
        latitude = latitude ?: local.latitude,
        longitude = longitude ?: local.longitude,
        accuracyMeters = accuracyM?.toFloat() ?: local.accuracyMeters,
        updatedAt = updatedAt.isoToEpochMillis(),
        syncState = SyncState.SYNCED.name,
        remoteImageUrl = imageUrl,
        remoteThumbnailUrl = thumbnailUrl,
        species = nextSpecies,
        speciesId = nextSpeciesId,
        speciesScientificName = nextSpeciesScientificName,
        speciesCommonName = nextSpeciesCommonName,
        tags = if (metadataAvailable) tags else local.tags,
        visibility = visibility,
        feedIncludeGps = feedIncludeGps,
        ownerId = ownerId,
        encryptionVersion = if (encryptionVersion > 0) encryptionVersion else local.encryptionVersion,
        contentKeyB64 = registryContentKey ?: local.contentKeyB64,
        gpsKeyB64 = registryGpsKey ?: local.gpsKeyB64,
    )
}

/**
 * Crée une entité locale à partir d'une fleur serveur (ex. fleur d'un autre
 * appareil reçue par sync). `imagePath` est vide tant que l'image n'est pas
 * téléchargée ; l'`imageUrl` présignée sert à l'affichage distant.
 */
fun FlowerDto.toEntity(imagePath: String = ""): FlowerEntity {
    val registryContentKey = MediaKeyRegistry.contentKeyB64ForFlower(id)
    val registryGpsKey = MediaKeyRegistry.gpsKeyForFlower(id)?.let { CryptoEngine.encodeBase64(it) }
    return FlowerEntity(
        imagePath = imagePath,
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = accuracyM?.toFloat(),
        createdAt = takenAt.isoToEpochMillis(),
        notes = notes,
        serverId = id,
        syncState = SyncState.SYNCED.name,
        updatedAt = updatedAt.isoToEpochMillis(),
        remoteImageUrl = imageUrl,
        remoteThumbnailUrl = thumbnailUrl,
        species = species,
        speciesId = speciesId,
        speciesScientificName = speciesRef?.scientificName,
        speciesCommonName = speciesRef?.commonName,
        tags = tags,
        visibility = visibility,
        feedIncludeGps = feedIncludeGps,
        ownerId = ownerId,
        encryptionVersion = encryptionVersion,
        contentKeyB64 = registryContentKey,
        gpsKeyB64 = registryGpsKey,
    )
}
