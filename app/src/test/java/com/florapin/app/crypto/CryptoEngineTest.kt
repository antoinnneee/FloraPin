package com.florapin.app.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class CryptoEngineTest {

    @Test
    fun encryptDecryptBlob_roundTripAndTamperRejection() {
        val key = CryptoEngine.generateAesKey()
        val plain = "RIFFdemoWEBPbytes".toByteArray(StandardCharsets.UTF_8)
        val cipher = CryptoEngine.encryptBlob(plain, key, CryptoEngine.AAD_MEDIA)

        assertTrue(CryptoEngine.isEncryptedBlob(cipher))
        assertEquals("FPE1", String(cipher.copyOfRange(0, 4), StandardCharsets.US_ASCII))
        assertArrayEquals(plain, CryptoEngine.decryptBlob(cipher, key, CryptoEngine.AAD_MEDIA))

        // Altération d'un octet -> rejet GCM.
        val corrupted = cipher.copyOf()
        corrupted[corrupted.size - 1] = (corrupted[corrupted.size - 1].toInt() xor 0xff).toByte()
        var failed = false
        try {
            CryptoEngine.decryptBlob(corrupted, key, CryptoEngine.AAD_MEDIA)
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun encryptDecryptText_roundTripAndWrongAadRejection() {
        val key = CryptoEngine.generateAesKey()
        val enc = CryptoEngine.encryptText("""{"notes":"Coquelicot 🌸"}""", key, CryptoEngine.AAD_FLOWER_META)
        assertTrue(CryptoEngine.isEncryptedText(enc))
        assertEquals("""{"notes":"Coquelicot 🌸"}""", CryptoEngine.decryptText(enc, key, CryptoEngine.AAD_FLOWER_META))

        var failed = false
        try {
            CryptoEngine.decryptText(enc, key, CryptoEngine.AAD_COMMENT)
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun crossPlatformVector_matchesNodeJsFormat() {
        // Clé fixe 0x00..0x1f + IV 0x10..0x1b + AAD "flower:meta:v1" + texte "{\"notes\":\"ok\"}"
        val key = ByteArray(32) { it.toByte() }
        val iv = ByteArray(12) { (it + 0x10).toByte() }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD("flower:meta:v1".toByteArray(StandardCharsets.UTF_8))
        val ct = cipher.doFinal("""{"notes":"ok"}""".toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ct, 0, combined, iv.size, ct.size)
        val encoded = "FPE1:" + CryptoEngine.encodeBase64(combined)

        assertEquals("""{"notes":"ok"}""", CryptoEngine.decryptText(encoded, key, CryptoEngine.AAD_FLOWER_META))
    }

    @Test
    fun eciesWrapUnwrap_roundTrip() {
        val alice = CryptoEngine.generateIdentityKeyPair()
        val bob = CryptoEngine.generateIdentityKeyPair()
        val secret = CryptoEngine.generateAesKey()

        val wrappedForBob = CryptoEngine.wrapKey(secret, bob.publicKeyB64)
        assertTrue(wrappedForBob.startsWith("W1:"))

        val unwrappedByBob = CryptoEngine.unwrapKey(wrappedForBob, bob.privateKeyB64, bob.publicKeyB64)
        assertArrayEquals(secret, unwrappedByBob)

        // Alice ne doit pas pouvoir déballer ce qu'elle a enveloppé pour Bob.
        var failedForAlice = false
        try {
            CryptoEngine.unwrapKey(wrappedForBob, alice.privateKeyB64, alice.publicKeyB64)
        } catch (_: Exception) {
            failedForAlice = true
        }
        assertTrue(failedForAlice)
    }

    @Test
    fun vaultAndRecoveryCode_createUnlockAndRewrap() {
        val kp = CryptoEngine.generateIdentityKeyPair()
        val code = CryptoEngine.generateRecoveryCode()
        assertTrue(code.startsWith("FP-"))
        assertFalse(code.contains(" "))

        val vault = CryptoEngine.createVault(kp, "motdepasse123", code)
        val byPwd = CryptoEngine.unlockVaultWithPassword(
            publicKey = vault.publicKey,
            encryptedPrivateKeyByPassword = vault.encryptedPrivateKeyByPassword,
            passwordSaltB64 = vault.passwordSalt,
            iterations = vault.passwordKdfIterations,
            password = "motdepasse123",
        )
        assertEquals(kp.privateKeyB64, byPwd.privateKeyB64)

        val byCode = CryptoEngine.unlockVaultWithRecoveryCode(
            publicKey = vault.publicKey,
            encryptedPrivateKeyByRecovery = vault.encryptedPrivateKeyByRecovery,
            recoverySaltB64 = vault.recoverySalt,
            iterations = vault.recoveryKdfIterations,
            recoveryCode = "  " + code.lowercase().replace("-", " ") + " ",
        )
        assertEquals(kp.privateKeyB64, byCode.privateKeyB64)

        val patch = CryptoEngine.rewrapVaultPassword(kp, "nouveaupass999")
        val unlockedNew = CryptoEngine.unlockVaultWithPassword(
            publicKey = vault.publicKey,
            encryptedPrivateKeyByPassword = patch.encryptedPrivateKeyByPassword,
            passwordSaltB64 = patch.passwordSalt,
            iterations = patch.passwordKdfIterations,
            password = "nouveaupass999",
        )
        assertEquals(kp.privateKeyB64, unlockedNew.privateKeyB64)
    }
}
