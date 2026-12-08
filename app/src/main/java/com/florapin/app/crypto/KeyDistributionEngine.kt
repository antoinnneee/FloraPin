package com.florapin.app.crypto

import com.florapin.app.network.api.CryptoApi
import com.florapin.app.network.auth.TokenStore
import com.florapin.app.network.auth.identityKeyPair
import com.florapin.app.network.dto.FlowerKeyGrantRequest
import com.florapin.app.network.dto.UpsertFlowerKeysRequest

/**
 * Distribue les clés AES-256 des fleurs chiffrées aux amis et membres
 * d'albums collaboratifs nouvellement autorisés :
 * - Récupère la liste des enveloppes manquantes sur le serveur (`GET crypto/pending-key-grants`).
 * - Déballe chaque `ownerWrappedContentKey` (et `ownerWrappedGpsKey` si `includeGps`).
 * - Ré-enveloppe avec la clé publique P-256 du destinataire.
 * - Pousse par lots (`POST crypto/flower-keys`).
 */
class KeyDistributionEngine(
    private val cryptoApi: CryptoApi,
    private val tokenStore: TokenStore,
) {
    suspend fun syncPendingGrants(): Int {
        val myKeys = tokenStore.identityKeyPair() ?: return 0
        val pending = cryptoApi.pendingKeyGrants()
        if (pending.isEmpty()) return 0

        val grants = ArrayList<FlowerKeyGrantRequest>(pending.size)
        for (item in pending) {
            val contentKey = runCatching {
                CryptoEngine.unwrapKey(
                    item.ownerWrappedContentKey,
                    myKeys.privateKeyB64,
                    myKeys.publicKeyB64,
                )
            }.getOrNull() ?: continue

            val wrappedContent = runCatching {
                CryptoEngine.wrapKey(contentKey, item.recipientPublicKey)
            }.getOrNull() ?: continue

            val wrappedGps = if (item.includeGps && !item.ownerWrappedGpsKey.isNullOrBlank()) {
                runCatching {
                    val gpsKey = CryptoEngine.unwrapKey(
                        item.ownerWrappedGpsKey,
                        myKeys.privateKeyB64,
                        myKeys.publicKeyB64,
                    )
                    CryptoEngine.wrapKey(gpsKey, item.recipientPublicKey)
                }.getOrNull()
            } else {
                null
            }

            grants.add(
                FlowerKeyGrantRequest(
                    flowerId = item.flowerId,
                    recipientUserId = item.recipientUserId,
                    wrappedContentKey = wrappedContent,
                    wrappedGpsKey = wrappedGps,
                ),
            )
        }

        if (grants.isEmpty()) return 0

        var saved = 0
        for (chunk in grants.chunked(100)) {
            saved += cryptoApi.upsertFlowerKeys(UpsertFlowerKeysRequest(chunk)).saved
        }
        return saved
    }
}
