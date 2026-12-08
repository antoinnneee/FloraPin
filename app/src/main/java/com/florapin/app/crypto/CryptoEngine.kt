package com.florapin.app.crypto

import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class IdentityKeyPair(
    val publicKeyB64: String,
    val privateKeyB64: String,
)

data class VaultPayload(
    val keyVersion: Int = 1,
    val publicKey: String,
    val encryptedPrivateKeyByPassword: String,
    val passwordSalt: String,
    val passwordKdfIterations: Int,
    val encryptedPrivateKeyByRecovery: String,
    val recoverySalt: String,
    val recoveryKdfIterations: Int,
)

data class VaultPasswordPatch(
    val encryptedPrivateKeyByPassword: String,
    val passwordSalt: String,
    val passwordKdfIterations: Int,
)

/**
 * Moteur cryptographique pur JVM/Android (API 26+ & JDK 17) sans dépendance Android.
 *
 * Primitives :
 * - AES-256-GCM (IV 12 octets, tag 16 octets) avec AAD par domaine.
 * - ECIES sur NIST P-256 (secp256r1) + ECDH + HKDF-SHA256 pour l'enveloppement de clés.
 * - PBKDF2WithHmacSHA256 (200 000 itérations) pour le coffre mot de passe & récupération.
 */
object CryptoEngine {
    const val AAD_MEDIA = "media:v1"
    const val AAD_FLOWER_META = "flower:meta:v1"
    const val AAD_FLOWER_GPS = "flower:gps:v1"
    const val AAD_COMMENT = "comment:v1"
    const val AAD_PROPOSAL = "proposal:v1"
    const val AAD_VAULT_PASSWORD = "vault:password:v1"
    const val AAD_VAULT_RECOVERY = "vault:recovery:v1"
    const val AAD_WRAP = "wrap:v1"

    const val KDF_ITERATIONS = 200_000
    private const val AES_KEY_BYTES = 32
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val TAG_BYTES = 16
    private const val SALT_BYTES = 16
    private const val WRAP_INFO = "florapin-e2ee-v1-wrap"

    private val BLOB_MAGIC = byteArrayOf('F'.code.toByte(), 'P'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte())
    private const val TEXT_PREFIX = "FPE1:"
    private const val WRAP_PREFIX = "W1:"
    private const val CROCKFORD = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    private val random = SecureRandom()

    fun generateAesKey(): ByteArray = ByteArray(AES_KEY_BYTES).also(random::nextBytes)

    fun encodeBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun decodeBase64(text: String): ByteArray = Base64.getDecoder().decode(text.trim())

    fun isEncryptedBlob(bytes: ByteArray): Boolean {
        if (bytes.size < BLOB_MAGIC.size + IV_BYTES + TAG_BYTES) return false
        for (i in BLOB_MAGIC.indices) {
            if (bytes[i] != BLOB_MAGIC[i]) return false
        }
        return true
    }

    fun isEncryptedText(text: String?): Boolean = text != null && text.startsWith(TEXT_PREFIX)

    fun encryptBlob(plain: ByteArray, key: ByteArray, aad: String = AAD_MEDIA): ByteArray {
        require(key.size == AES_KEY_BYTES) { "Clé AES-256 invalide" }
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val ct = aesGcmEncrypt(plain, key, iv, aad.toByteArray(StandardCharsets.UTF_8))
        return ByteArray(BLOB_MAGIC.size + iv.size + ct.size).apply {
            System.arraycopy(BLOB_MAGIC, 0, this, 0, BLOB_MAGIC.size)
            System.arraycopy(iv, 0, this, BLOB_MAGIC.size, iv.size)
            System.arraycopy(ct, 0, this, BLOB_MAGIC.size + iv.size, ct.size)
        }
    }

    fun decryptBlob(cipher: ByteArray, key: ByteArray, aad: String = AAD_MEDIA): ByteArray {
        require(key.size == AES_KEY_BYTES) { "Clé AES-256 invalide" }
        require(isEncryptedBlob(cipher)) { "Blob chiffré FPE1 invalide" }
        val iv = cipher.copyOfRange(BLOB_MAGIC.size, BLOB_MAGIC.size + IV_BYTES)
        val ct = cipher.copyOfRange(BLOB_MAGIC.size + IV_BYTES, cipher.size)
        return aesGcmDecrypt(ct, key, iv, aad.toByteArray(StandardCharsets.UTF_8))
    }

    fun encryptText(plain: String, key: ByteArray, aad: String): String {
        require(key.size == AES_KEY_BYTES) { "Clé AES-256 invalide" }
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val ct = aesGcmEncrypt(
            plain.toByteArray(StandardCharsets.UTF_8),
            key,
            iv,
            aad.toByteArray(StandardCharsets.UTF_8),
        )
        val combined = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ct, 0, combined, iv.size, ct.size)
        return TEXT_PREFIX + encodeBase64(combined)
    }

    fun decryptText(encoded: String, key: ByteArray, aad: String): String {
        require(key.size == AES_KEY_BYTES) { "Clé AES-256 invalide" }
        require(isEncryptedText(encoded)) { "Texte chiffré FPE1 invalide" }
        val raw = decodeBase64(encoded.removePrefix(TEXT_PREFIX))
        require(raw.size >= IV_BYTES + TAG_BYTES) { "Charge chiffrée tronquée" }
        val iv = raw.copyOfRange(0, IV_BYTES)
        val ct = raw.copyOfRange(IV_BYTES, raw.size)
        val plain = aesGcmDecrypt(ct, key, iv, aad.toByteArray(StandardCharsets.UTF_8))
        return String(plain, StandardCharsets.UTF_8)
    }

    fun generateIdentityKeyPair(): IdentityKeyPair {
        val gen = KeyPairGenerator.getInstance("EC")
        gen.initialize(ECGenParameterSpec("secp256r1"), random)
        val pair = gen.generateKeyPair()
        return IdentityKeyPair(
            publicKeyB64 = encodeBase64(pair.public.encoded),
            privateKeyB64 = encodeBase64(pair.private.encoded),
        )
    }

    fun wrapKey(rawKey: ByteArray, recipientPublicKeyB64: String): String {
        val recipientBytes = decodeBase64(recipientPublicKeyB64)
        val kf = KeyFactory.getInstance("EC")
        val recipientPub = kf.generatePublic(X509EncodedKeySpec(recipientBytes))

        val gen = KeyPairGenerator.getInstance("EC")
        gen.initialize(ECGenParameterSpec("secp256r1"), random)
        val eph = gen.generateKeyPair()
        val ephPubBytes = eph.public.encoded

        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(eph.private)
        agreement.doPhase(recipientPub, true)
        val shared = agreement.generateSecret()

        val kek = deriveWrapKek(shared, ephPubBytes, recipientBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val ct = aesGcmEncrypt(rawKey, kek, iv, AAD_WRAP.toByteArray(StandardCharsets.UTF_8))
        val payload = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, payload, 0, iv.size)
        System.arraycopy(ct, 0, payload, iv.size, ct.size)
        return WRAP_PREFIX + encodeBase64(ephPubBytes) + ":" + encodeBase64(payload)
    }

    fun unwrapKey(
        wrapped: String,
        myPrivateKeyB64: String,
        myPublicKeyB64: String,
    ): ByteArray {
        require(wrapped.startsWith(WRAP_PREFIX)) { "Format d'enveloppe ECIES invalide" }
        val parts = wrapped.removePrefix(WRAP_PREFIX).split(':')
        require(parts.size == 2) { "Enveloppe ECIES malformée" }
        val ephPubBytes = decodeBase64(parts[0])
        val payload = decodeBase64(parts[1])
        require(payload.size >= IV_BYTES + TAG_BYTES) { "Enveloppe tronquée" }

        val kf = KeyFactory.getInstance("EC")
        val ephPub = kf.generatePublic(X509EncodedKeySpec(ephPubBytes))
        val myPriv = kf.generatePrivate(PKCS8EncodedKeySpec(decodeBase64(myPrivateKeyB64)))
        val myPubBytes = decodeBase64(myPublicKeyB64)

        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(myPriv)
        agreement.doPhase(ephPub, true)
        val shared = agreement.generateSecret()

        val kek = deriveWrapKek(shared, ephPubBytes, myPubBytes)
        val iv = payload.copyOfRange(0, IV_BYTES)
        val ct = payload.copyOfRange(IV_BYTES, payload.size)
        return aesGcmDecrypt(ct, kek, iv, AAD_WRAP.toByteArray(StandardCharsets.UTF_8))
    }

    fun generateRecoveryCode(): String {
        val bytes = ByteArray(16).also(random::nextBytes)
        val encoded = encodeBase32Crockford(bytes)
        return "FP-" + encoded.chunked(5).joinToString("-")
    }

    fun normalizeRecoveryCode(input: String): String {
        val cleaned = input.trim().uppercase()
            .replace("-", "")
            .replace(" ", "")
        return if (cleaned.startsWith("FP")) cleaned.drop(2) else cleaned
    }

    fun createVault(
        keyPair: IdentityKeyPair,
        password: String,
        recoveryCode: String,
    ): VaultPayload {
        val pwdSalt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val recSalt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val pwdKek = pbkdf2(password, pwdSalt, KDF_ITERATIONS)
        val recKek = pbkdf2(normalizeRecoveryCode(recoveryCode), recSalt, KDF_ITERATIONS)
        val privPlain = keyPair.privateKeyB64

        return VaultPayload(
            keyVersion = 1,
            publicKey = keyPair.publicKeyB64,
            encryptedPrivateKeyByPassword = encryptText(privPlain, pwdKek, AAD_VAULT_PASSWORD),
            passwordSalt = encodeBase64(pwdSalt),
            passwordKdfIterations = KDF_ITERATIONS,
            encryptedPrivateKeyByRecovery = encryptText(privPlain, recKek, AAD_VAULT_RECOVERY),
            recoverySalt = encodeBase64(recSalt),
            recoveryKdfIterations = KDF_ITERATIONS,
        )
    }

    fun unlockVaultWithPassword(
        publicKey: String,
        encryptedPrivateKeyByPassword: String,
        passwordSaltB64: String,
        iterations: Int,
        password: String,
    ): IdentityKeyPair {
        val kek = pbkdf2(password, decodeBase64(passwordSaltB64), iterations)
        val privB64 = decryptText(encryptedPrivateKeyByPassword, kek, AAD_VAULT_PASSWORD)
        return IdentityKeyPair(publicKeyB64 = publicKey, privateKeyB64 = privB64)
    }

    fun unlockVaultWithRecoveryCode(
        publicKey: String,
        encryptedPrivateKeyByRecovery: String,
        recoverySaltB64: String,
        iterations: Int,
        recoveryCode: String,
    ): IdentityKeyPair {
        val kek = pbkdf2(
            normalizeRecoveryCode(recoveryCode),
            decodeBase64(recoverySaltB64),
            iterations,
        )
        val privB64 = decryptText(encryptedPrivateKeyByRecovery, kek, AAD_VAULT_RECOVERY)
        return IdentityKeyPair(publicKeyB64 = publicKey, privateKeyB64 = privB64)
    }

    fun rewrapVaultPassword(
        keyPair: IdentityKeyPair,
        newPassword: String,
    ): VaultPasswordPatch {
        val pwdSalt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val pwdKek = pbkdf2(newPassword, pwdSalt, KDF_ITERATIONS)
        return VaultPasswordPatch(
            encryptedPrivateKeyByPassword = encryptText(
                keyPair.privateKeyB64,
                pwdKek,
                AAD_VAULT_PASSWORD,
            ),
            passwordSalt = encodeBase64(pwdSalt),
            passwordKdfIterations = KDF_ITERATIONS,
        )
    }

    private fun deriveWrapKek(
        sharedSecret: ByteArray,
        ephPubBytes: ByteArray,
        recipientPubBytes: ByteArray,
    ): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(ephPubBytes)
        digest.update(recipientPubBytes)
        val salt = digest.digest()

        val extractMac = Mac.getInstance("HmacSHA256")
        extractMac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = extractMac.doFinal(sharedSecret)

        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
        expandMac.update(WRAP_INFO.toByteArray(StandardCharsets.UTF_8))
        expandMac.update(0x01.toByte())
        return expandMac.doFinal()
    }

    private fun pbkdf2(secret: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, iterations, AES_KEY_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun aesGcmEncrypt(
        plain: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(plain)
    }

    private fun aesGcmDecrypt(
        ct: ByteArray,
        key: ByteArray,
        iv: ByteArray,
        aad: ByteArray,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    private fun encodeBase32Crockford(data: ByteArray): String {
        val out = StringBuilder()
        var buffer = 0
        var bitsLeft = 0
        for (byte in data) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xff)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                val index = (buffer shr (bitsLeft - 5)) and 0x1f
                out.append(CROCKFORD[index])
                bitsLeft -= 5
            }
        }
        if (bitsLeft > 0) {
            val index = (buffer shl (5 - bitsLeft)) and 0x1f
            out.append(CROCKFORD[index])
        }
        return out.toString()
    }
}
