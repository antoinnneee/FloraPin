package com.florapin.app.network.api

import com.florapin.app.network.dto.LookupPublicKeysRequest
import com.florapin.app.network.dto.PendingKeyGrantDto
import com.florapin.app.network.dto.PublicKeysResponse
import com.florapin.app.network.dto.UpdateVaultPasswordRequest
import com.florapin.app.network.dto.UpsertFlowerKeysRequest
import com.florapin.app.network.dto.UpsertFlowerKeysResponse
import com.florapin.app.network.dto.UpsertVaultRequest
import com.florapin.app.network.dto.VaultDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT

interface CryptoApi {
    @GET("crypto/vault")
    suspend fun getVault(): VaultDto

    @PUT("crypto/vault")
    suspend fun upsertVault(@Body body: UpsertVaultRequest): VaultDto

    @PATCH("crypto/vault/password")
    suspend fun updateVaultPassword(@Body body: UpdateVaultPasswordRequest): VaultDto

    @POST("crypto/public-keys")
    suspend fun lookupPublicKeys(@Body body: LookupPublicKeysRequest): PublicKeysResponse

    @POST("crypto/flower-keys")
    suspend fun upsertFlowerKeys(@Body body: UpsertFlowerKeysRequest): UpsertFlowerKeysResponse

    @GET("crypto/pending-key-grants")
    suspend fun pendingKeyGrants(): List<PendingKeyGrantDto>
}
