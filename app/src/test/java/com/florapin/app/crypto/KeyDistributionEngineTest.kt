package com.florapin.app.crypto

import com.florapin.app.network.api.CryptoApi
import com.florapin.app.network.auth.TokenStore
import com.florapin.app.network.dto.LookupPublicKeysRequest
import com.florapin.app.network.dto.PendingKeyGrantDto
import com.florapin.app.network.dto.PublicKeysResponse
import com.florapin.app.network.dto.UpdateVaultPasswordRequest
import com.florapin.app.network.dto.UpsertFlowerKeysRequest
import com.florapin.app.network.dto.UpsertFlowerKeysResponse
import com.florapin.app.network.dto.UpsertVaultRequest
import com.florapin.app.network.dto.VaultDto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

private class InMemoryTokenStore(kp: IdentityKeyPair) : TokenStore {
    private var pub: String? = kp.publicKeyB64
    private var priv: String? = kp.privateKeyB64
    override fun accessToken(): String? = null
    override fun refreshToken(): String? = null
    override fun save(accessToken: String, refreshToken: String) {}
    override fun clear() {}
    override fun identityPublicKey(): String? = pub
    override fun identityPrivateKey(): String? = priv
    override fun saveIdentityKeys(publicKey: String, privateKey: String) {
        pub = publicKey
        priv = privateKey
    }
    override fun clearIdentityKeys() {
        pub = null
        priv = null
    }
}

class KeyDistributionEngineTest {

    @Test
    fun syncPendingGrants_rewrapsContentAndOptionalGpsKeysForRecipients() = runBlocking {
        val owner = CryptoEngine.generateIdentityKeyPair()
        val friendA = CryptoEngine.generateIdentityKeyPair()
        val friendB = CryptoEngine.generateIdentityKeyPair()

        val contentKey = CryptoEngine.generateAesKey()
        val gpsKey = CryptoEngine.generateAesKey()
        val ownerContentWrap = CryptoEngine.wrapKey(contentKey, owner.publicKeyB64)
        val ownerGpsWrap = CryptoEngine.wrapKey(gpsKey, owner.publicKeyB64)

        val uploaded = mutableListOf<UpsertFlowerKeysRequest>()
        val api = object : CryptoApi {
            override suspend fun getVault(): VaultDto = error("unused")
            override suspend fun upsertVault(body: UpsertVaultRequest): VaultDto = error("unused")
            override suspend fun updateVaultPassword(body: UpdateVaultPasswordRequest): VaultDto = error("unused")
            override suspend fun lookupPublicKeys(body: LookupPublicKeysRequest) = PublicKeysResponse()
            override suspend fun upsertFlowerKeys(body: UpsertFlowerKeysRequest): UpsertFlowerKeysResponse {
                uploaded.add(body)
                return UpsertFlowerKeysResponse(saved = body.grants.size)
            }
            override suspend fun pendingKeyGrants() = listOf(
                PendingKeyGrantDto(
                    flowerId = "f-1",
                    recipientUserId = "friend-a",
                    recipientPublicKey = friendA.publicKeyB64,
                    includeGps = true,
                    ownerWrappedContentKey = ownerContentWrap,
                    ownerWrappedGpsKey = ownerGpsWrap,
                ),
                PendingKeyGrantDto(
                    flowerId = "f-1",
                    recipientUserId = "friend-b",
                    recipientPublicKey = friendB.publicKeyB64,
                    includeGps = false,
                    ownerWrappedContentKey = ownerContentWrap,
                    ownerWrappedGpsKey = ownerGpsWrap,
                ),
            )
        }

        val savedCount = KeyDistributionEngine(api, InMemoryTokenStore(owner)).syncPendingGrants()
        assertEquals(2, savedCount)
        val grants = uploaded.single().grants

        val grantA = grants.first { it.recipientUserId == "friend-a" }
        assertArrayEquals(contentKey, CryptoEngine.unwrapKey(grantA.wrappedContentKey, friendA.privateKeyB64, friendA.publicKeyB64))
        assertNotNull(grantA.wrappedGpsKey)
        assertArrayEquals(gpsKey, CryptoEngine.unwrapKey(grantA.wrappedGpsKey!!, friendA.privateKeyB64, friendA.publicKeyB64))

        val grantB = grants.first { it.recipientUserId == "friend-b" }
        assertArrayEquals(contentKey, CryptoEngine.unwrapKey(grantB.wrappedContentKey, friendB.privateKeyB64, friendB.publicKeyB64))
        assertNull(grantB.wrappedGpsKey)
    }
}
