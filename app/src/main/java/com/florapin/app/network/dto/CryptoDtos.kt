package com.florapin.app.network.dto

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class VaultDto(
    val userId: String,
    val keyVersion: Int = 1,
    val publicKey: String,
    val encryptedPrivateKeyByPassword: String,
    val passwordSalt: String,
    val passwordKdfIterations: Int,
    val encryptedPrivateKeyByRecovery: String,
    val recoverySalt: String,
    val recoveryKdfIterations: Int,
)

@JsonClass(generateAdapter = true)
data class UpsertVaultRequest(
    val keyVersion: Int = 1,
    val publicKey: String,
    val encryptedPrivateKeyByPassword: String,
    val passwordSalt: String,
    val passwordKdfIterations: Int,
    val encryptedPrivateKeyByRecovery: String,
    val recoverySalt: String,
    val recoveryKdfIterations: Int,
    val force: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class UpdateVaultPasswordRequest(
    val encryptedPrivateKeyByPassword: String,
    val passwordSalt: String,
    val passwordKdfIterations: Int,
)

@JsonClass(generateAdapter = true)
data class LookupPublicKeysRequest(
    val userIds: List<String>,
)

@JsonClass(generateAdapter = true)
data class PublicKeyEntryDto(
    val userId: String,
    val publicKey: String,
    val keyVersion: Int = 1,
)

@JsonClass(generateAdapter = true)
data class PublicKeysResponse(
    val keys: List<PublicKeyEntryDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class FlowerKeyGrantRequest(
    val flowerId: String,
    val recipientUserId: String,
    val wrappedContentKey: String,
    val wrappedGpsKey: String? = null,
    val keyVersion: Int = 1,
)

@JsonClass(generateAdapter = true)
data class UpsertFlowerKeysRequest(
    val grants: List<FlowerKeyGrantRequest>,
)

@JsonClass(generateAdapter = true)
data class UpsertFlowerKeysResponse(
    val saved: Int,
)

@JsonClass(generateAdapter = true)
data class PendingKeyGrantDto(
    val flowerId: String,
    val recipientUserId: String,
    val recipientPublicKey: String,
    val includeGps: Boolean,
    val ownerWrappedContentKey: String,
    val ownerWrappedGpsKey: String? = null,
)
