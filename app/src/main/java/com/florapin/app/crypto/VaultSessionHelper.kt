package com.florapin.app.crypto

import com.florapin.app.network.api.CryptoApi
import com.florapin.app.network.auth.TokenStore
import com.florapin.app.network.auth.identityKeyPair
import com.florapin.app.network.dto.UpdateVaultPasswordRequest
import com.florapin.app.network.dto.UpsertVaultRequest
import com.florapin.app.network.dto.VaultDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException

sealed class VaultOutcome {
    data class Unlocked(val keyPair: IdentityKeyPair) : VaultOutcome()
    data class Created(val keyPair: IdentityKeyPair, val recoveryCode: String) : VaultOutcome()
    data class NeedsRecoveryCode(val vault: VaultDto) : VaultOutcome()
}

/**
 * Orchestration pure Kotlin du coffre d'identité E2EE (création, déverrouillage
 * par mot de passe, récupération par code `FP-...`, et rechiffrement lors d'un
 * changement de mot de passe).
 *
 * Toutes les dérivations PBKDF2 s'exécutent sous [Dispatchers.Default].
 */
object VaultSessionHelper {

    suspend fun ensureVaultOnLogin(
        cryptoApi: CryptoApi,
        tokenStore: TokenStore,
        password: String,
    ): VaultOutcome {
        val existingVault = try {
            cryptoApi.getVault()
        } catch (e: HttpException) {
            if (e.code() == 404) {
                return createAndUploadVault(cryptoApi, tokenStore, password, force = false)
            }
            throw e
        }

        val unlocked = withContext(Dispatchers.Default) {
            runCatching {
                CryptoEngine.unlockVaultWithPassword(
                    publicKey = existingVault.publicKey,
                    encryptedPrivateKeyByPassword = existingVault.encryptedPrivateKeyByPassword,
                    passwordSaltB64 = existingVault.passwordSalt,
                    iterations = existingVault.passwordKdfIterations,
                    password = password,
                )
            }.getOrNull()
        } ?: return VaultOutcome.NeedsRecoveryCode(existingVault)

        tokenStore.saveIdentityKeys(unlocked.publicKeyB64, unlocked.privateKeyB64)
        return VaultOutcome.Unlocked(unlocked)
    }

    suspend fun setupVaultOnRegister(
        cryptoApi: CryptoApi,
        tokenStore: TokenStore,
        password: String,
    ): VaultOutcome.Created =
        createAndUploadVault(cryptoApi, tokenStore, password, force = false)

    suspend fun recoverVault(
        cryptoApi: CryptoApi,
        tokenStore: TokenStore,
        vault: VaultDto,
        recoveryCode: String,
        currentPassword: String?,
    ): IdentityKeyPair {
        val keyPair = withContext(Dispatchers.Default) {
            CryptoEngine.unlockVaultWithRecoveryCode(
                publicKey = vault.publicKey,
                encryptedPrivateKeyByRecovery = vault.encryptedPrivateKeyByRecovery,
                recoverySaltB64 = vault.recoverySalt,
                iterations = vault.recoveryKdfIterations,
                recoveryCode = recoveryCode,
            )
        }
        if (!currentPassword.isNullOrBlank()) {
            val patch = withContext(Dispatchers.Default) {
                CryptoEngine.rewrapVaultPassword(keyPair, currentPassword)
            }
            cryptoApi.updateVaultPassword(
                UpdateVaultPasswordRequest(
                    encryptedPrivateKeyByPassword = patch.encryptedPrivateKeyByPassword,
                    passwordSalt = patch.passwordSalt,
                    passwordKdfIterations = patch.passwordKdfIterations,
                ),
            )
        }
        tokenStore.saveIdentityKeys(keyPair.publicKeyB64, keyPair.privateKeyB64)
        return keyPair
    }

    suspend fun resetVaultForced(
        cryptoApi: CryptoApi,
        tokenStore: TokenStore,
        password: String,
    ): VaultOutcome.Created =
        createAndUploadVault(cryptoApi, tokenStore, password, force = true)

    suspend fun rewrapPasswordOnChange(
        cryptoApi: CryptoApi,
        tokenStore: TokenStore,
        newPassword: String,
    ) {
        val keyPair = tokenStore.identityKeyPair() ?: return
        val patch = withContext(Dispatchers.Default) {
            CryptoEngine.rewrapVaultPassword(keyPair, newPassword)
        }
        cryptoApi.updateVaultPassword(
            UpdateVaultPasswordRequest(
                encryptedPrivateKeyByPassword = patch.encryptedPrivateKeyByPassword,
                passwordSalt = patch.passwordSalt,
                passwordKdfIterations = patch.passwordKdfIterations,
            ),
        )
    }

    /**
     * Vérifie si une paire de clés E2EE est déjà active localement (ou si un
     * coffre existe sans clé déverrouillée localement).
     */
    suspend fun ensureVaultReadyForExistingSession(
        cryptoApi: CryptoApi,
        tokenStore: TokenStore,
    ): Boolean {
        if (tokenStore.identityKeyPair() != null) return true
        return try {
            cryptoApi.getVault()
            // Coffre présent sur le serveur mais mot de passe non en cache :
            // l'utilisateur reste connecté et sera invité à saisir son mot de passe
            // ou son code de récupération lors d'une reconnexion explicite.
            false
        } catch (e: HttpException) {
            if (e.code() == 404) false else throw e
        }
    }

    private suspend fun createAndUploadVault(
        cryptoApi: CryptoApi,
        tokenStore: TokenStore,
        password: String,
        force: Boolean,
    ): VaultOutcome.Created {
        val (keyPair, recoveryCode, payload) = withContext(Dispatchers.Default) {
            val kp = CryptoEngine.generateIdentityKeyPair()
            val code = CryptoEngine.generateRecoveryCode()
            val vaultPayload = CryptoEngine.createVault(kp, password, code)
            Triple(kp, code, vaultPayload)
        }
        cryptoApi.upsertVault(
            UpsertVaultRequest(
                keyVersion = payload.keyVersion,
                publicKey = payload.publicKey,
                encryptedPrivateKeyByPassword = payload.encryptedPrivateKeyByPassword,
                passwordSalt = payload.passwordSalt,
                passwordKdfIterations = payload.passwordKdfIterations,
                encryptedPrivateKeyByRecovery = payload.encryptedPrivateKeyByRecovery,
                recoverySalt = payload.recoverySalt,
                recoveryKdfIterations = payload.recoveryKdfIterations,
                force = force,
            ),
        )
        tokenStore.saveIdentityKeys(keyPair.publicKeyB64, keyPair.privateKeyB64)
        return VaultOutcome.Created(keyPair, recoveryCode)
    }
}
