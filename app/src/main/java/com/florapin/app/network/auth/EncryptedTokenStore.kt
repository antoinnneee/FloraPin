@file:Suppress("DEPRECATION")

package com.florapin.app.network.auth

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.florapin.app.crypto.MediaKeyRegistry
import com.florapin.app.data.LegacyAccountData
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class AndroidSessionState {
    SIGNED_OUT, ONLINE, OFFLINE, EXPIRED;

    val hasLocalAccess: Boolean get() = this == ONLINE || this == OFFLINE
}

/**
 * Stockage des jetons dans des EncryptedSharedPreferences (chiffrées au repos).
 *
 * Résilience (C4) : si le fichier de prefs est indéchiffrable (typiquement une
 * restauration de sauvegarde sur un autre appareil, où la clé Keystore d'origine
 * n'existe pas), on supprime le fichier corrompu et on repart d'un stockage
 * vierge au lieu de crasher au lancement — l'utilisateur devra simplement se
 * reconnecter.
 */
class EncryptedTokenStore(context: Context) : TokenStore {

    // L'ouverture d'EncryptedSharedPreferences initialise Android Keystore et
    // Tink. Elle est coûteuse, alors que SharedPreferences est thread-safe et
    // peut être partagée par toutes les façades TokenStore du processus.
    private val prefs: SharedPreferences = sharedPreferences(context.applicationContext)

    init {
        synchronized(prefs) {
            if (!prefs.contains(KEY_LEGACY_DATA_OWNER)) {
                val owner = LegacyAccountData.owner(
                    context.applicationContext,
                    current = prefs.getString(KEY_USER_ID, null),
                    previous = prefs.getString(KEY_OFFLINE_USER_ID, null),
                    accountCreatedAt = prefs.getString(KEY_OFFLINE_CREATED_AT, null),
                )
                prefs.edit().putString(KEY_LEGACY_DATA_OWNER, owner.orEmpty()).apply()
            }
            publishSessionState()
        }
    }

    internal val sessionState = currentSessionState.asStateFlow()

    /** Appelé après la mise à jour des identifiants, sous le verrou des préférences. */
    private fun publishSessionState() {
        currentSessionState.value = when {
            offlineSession != null -> AndroidSessionState.OFFLINE
            userId() != null && refreshToken() != null -> AndroidSessionState.ONLINE
            prefs.getBoolean(KEY_SESSION_EXPIRED, false) -> AndroidSessionState.EXPIRED
            else -> AndroidSessionState.SIGNED_OUT
        }
    }

    /** Seul le compte identifié lors de la mise à jour ouvre les données historiques. */
    internal fun legacyDataOwnerId(): String? =
        prefs.getString(KEY_LEGACY_DATA_OWNER, null)?.takeIf(String::isNotEmpty)

    override fun accessToken(): String? = prefs.getString(KEY_ACCESS, null)

    override fun refreshToken(): String? = prefs.getString(KEY_REFRESH, null)

    override fun authorization(): SessionAuthorization = synchronized(prefs) { super.authorization() }

    override fun refreshIfCurrent(expected: SessionAuthorization, accessToken: String, refreshToken: String): Boolean =
        synchronized(prefs) { super.refreshIfCurrent(expected, accessToken, refreshToken) }

    override fun expireIfCurrent(expected: SessionAuthorization) {
        synchronized(prefs) {
            if (authorization() != expected) return
            offlineSession = null
            prefs.edit().removeActiveLogin().putBoolean(KEY_SESSION_EXPIRED, true).apply()
            MediaKeyRegistry.clear()
            publishSessionState()
        }
    }

    override fun save(accessToken: String, refreshToken: String) {
        synchronized(prefs) {
            prefs.edit()
                .putString(KEY_ACCESS, accessToken)
                .putString(KEY_REFRESH, refreshToken)
                .apply()
            publishSessionState()
        }
    }

    override fun startSession(accessToken: String, refreshToken: String, profile: OfflineLoginProfile) {
        synchronized(prefs) {
            val editor = prefs.edit()
            if (userId() != profile.id) {
                editor.remove(KEY_IDENTITY_PUBLIC).remove(KEY_IDENTITY_PRIVATE)
            }
            editor.putString(KEY_USER_ID, profile.id)
                .putString(KEY_DISPLAY_NAME, profile.displayName)
                .putString(KEY_ACCESS, accessToken)
                .putString(KEY_REFRESH, refreshToken)
                .remove(KEY_SESSION_EXPIRED)
                .apply()
            offlineSession = null
            publishSessionState()
        }
    }

    override fun startOfflineSession(profile: OfflineLoginProfile) {
        synchronized(prefs) {
            check(prefs.getString(KEY_OFFLINE_USER_ID, null) == profile.id)
            prefs.edit().removeActiveLogin()
                .remove(KEY_SESSION_EXPIRED)
                .putString(KEY_IDENTITY_PUBLIC, prefs.getString(KEY_OFFLINE_IDENTITY_PUBLIC, null))
                .putString(KEY_IDENTITY_PRIVATE, prefs.getString(KEY_OFFLINE_IDENTITY_PRIVATE, null))
                .apply()
            offlineSession = profile
            publishSessionState()
        }
    }

    override fun userId(): String? = prefs.getString(KEY_USER_ID, null) ?: offlineSession?.id

    override fun saveUserId(userId: String) {
        synchronized(prefs) {
            if (prefs.getBoolean(KEY_SESSION_EXPIRED, false)) return
            prefs.edit().putString(KEY_USER_ID, userId).apply()
            publishSessionState()
        }
    }

    override fun displayName(): String? = prefs.getString(KEY_DISPLAY_NAME, null) ?: offlineSession?.displayName

    override fun saveDisplayName(displayName: String) {
        prefs.edit().putString(KEY_DISPLAY_NAME, displayName).apply()
    }

    override fun identityPublicKey(): String? = prefs.getString(KEY_IDENTITY_PUBLIC, null)

    override fun identityPrivateKey(): String? = prefs.getString(KEY_IDENTITY_PRIVATE, null)

    override fun saveIdentityKeys(publicKey: String, privateKey: String) {
        val editor = prefs.edit()
            .putString(KEY_IDENTITY_PUBLIC, publicKey)
            .putString(KEY_IDENTITY_PRIVATE, privateKey)
        if (prefs.contains(KEY_OFFLINE_EMAIL)) {
            editor
                .putString(KEY_OFFLINE_IDENTITY_PUBLIC, publicKey)
                .putString(KEY_OFFLINE_IDENTITY_PRIVATE, privateKey)
        }
        editor.apply()
    }

    override fun clearIdentityKeys() {
        prefs.edit()
            .remove(KEY_IDENTITY_PUBLIC)
            .remove(KEY_IDENTITY_PRIVATE)
            .remove(KEY_OFFLINE_IDENTITY_PUBLIC)
            .remove(KEY_OFFLINE_IDENTITY_PRIVATE)
            .apply()
    }

    override fun clear() {
        // La déconnexion termine la session réseau mais conserve le vérificateur
        // du dernier compte pour permettre une reconnexion locale hors-ligne.
        synchronized(prefs) {
            offlineSession = null
            prefs.edit().removeActiveLogin().remove(KEY_SESSION_EXPIRED).apply()
            publishSessionState()
        }
    }

    override fun saveOfflineLogin(
        email: String,
        password: String,
        profile: OfflineLoginProfile,
    ) {
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        val verifier = derivePassword(password, salt)
        val accountChanged = prefs.getString(KEY_OFFLINE_USER_ID, null) != profile.id
        val editor = prefs.edit()
            .putString(KEY_OFFLINE_EMAIL, email.normalizedEmail())
            .putString(KEY_OFFLINE_USER_ID, profile.id)
            .putString(KEY_OFFLINE_DISPLAY_NAME, profile.displayName)
            .putString(KEY_OFFLINE_CREATED_AT, profile.createdAt)
            .putBoolean(KEY_OFFLINE_EMAIL_VERIFIED, profile.emailVerified)
            .putString(KEY_OFFLINE_AVATAR_URL, profile.avatarUrl)
            .putString(KEY_OFFLINE_SALT, salt.base64())
            .putString(KEY_OFFLINE_VERIFIER, verifier.base64())
        if (accountChanged) {
            editor.remove(KEY_OFFLINE_IDENTITY_PUBLIC).remove(KEY_OFFLINE_IDENTITY_PRIVATE)
        }
        val pub = identityPublicKey()
        val priv = identityPrivateKey()
        if (!pub.isNullOrBlank() && !priv.isNullOrBlank()) {
            editor
                .putString(KEY_OFFLINE_IDENTITY_PUBLIC, pub)
                .putString(KEY_OFFLINE_IDENTITY_PRIVATE, priv)
        }
        editor.apply()
    }

    override fun offlineLogin(email: String, password: String): OfflineLoginProfile? =
        runCatching {
            val cachedEmail = prefs.getString(KEY_OFFLINE_EMAIL, null) ?: return null
            if (cachedEmail != email.normalizedEmail()) return null
            val salt = prefs.getString(KEY_OFFLINE_SALT, null)?.decodeBase64() ?: return null
            val expected = prefs.getString(KEY_OFFLINE_VERIFIER, null)?.decodeBase64() ?: return null
            val actual = derivePassword(password, salt)
            if (!MessageDigest.isEqual(expected, actual)) return null
            val userId = prefs.getString(KEY_OFFLINE_USER_ID, null) ?: return null
            OfflineLoginProfile(
                id = userId,
                email = cachedEmail,
                displayName = prefs.getString(KEY_OFFLINE_DISPLAY_NAME, null) ?: return null,
                createdAt = prefs.getString(KEY_OFFLINE_CREATED_AT, "").orEmpty(),
                emailVerified = prefs.getBoolean(KEY_OFFLINE_EMAIL_VERIFIED, false),
                avatarUrl = prefs.getString(KEY_OFFLINE_AVATAR_URL, null),
            )
        }.getOrNull()

    override fun updateOfflinePassword(password: String) {
        if (!prefs.contains(KEY_OFFLINE_EMAIL)) return
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        prefs.edit()
            .putString(KEY_OFFLINE_SALT, salt.base64())
            .putString(KEY_OFFLINE_VERIFIER, derivePassword(password, salt).base64())
            .apply()
    }

    override fun clearOfflineLogin() {
        prefs.edit().removeOfflineLogin()
            .remove(KEY_IDENTITY_PUBLIC)
            .remove(KEY_IDENTITY_PRIVATE)
            .apply()
    }

    override fun clearDeletedAccount(accountId: String) {
        synchronized(prefs) {
            val editor = prefs.edit()
            if (userId() == accountId) {
                offlineSession = null
                editor.removeActiveLogin().remove(KEY_SESSION_EXPIRED)
            }
            if (prefs.getString(KEY_OFFLINE_USER_ID, null) == accountId) {
                editor.removeOfflineLogin()
                if (userId() == null) editor.remove(KEY_SESSION_EXPIRED)
            }
            editor.apply()
            publishSessionState()
        }
    }

    private fun SharedPreferences.Editor.removeActiveLogin(): SharedPreferences.Editor =
        remove(KEY_ACCESS)
            .remove(KEY_REFRESH)
            .remove(KEY_USER_ID)
            .remove(KEY_DISPLAY_NAME)
            .remove(KEY_IDENTITY_PUBLIC)
            .remove(KEY_IDENTITY_PRIVATE)

    private fun SharedPreferences.Editor.removeOfflineLogin(): SharedPreferences.Editor =
        remove(KEY_OFFLINE_EMAIL)
            .remove(KEY_OFFLINE_USER_ID)
            .remove(KEY_OFFLINE_DISPLAY_NAME)
            .remove(KEY_OFFLINE_CREATED_AT)
            .remove(KEY_OFFLINE_EMAIL_VERIFIED)
            .remove(KEY_OFFLINE_AVATAR_URL)
            .remove(KEY_OFFLINE_SALT)
            .remove(KEY_OFFLINE_VERIFIER)
            .remove(KEY_OFFLINE_IDENTITY_PUBLIC)
            .remove(KEY_OFFLINE_IDENTITY_PRIVATE)

    private fun derivePassword(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, HASH_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun ByteArray.base64(): String = Base64.encodeToString(this, Base64.NO_WRAP)
    private fun String.decodeBase64(): ByteArray = Base64.decode(this, Base64.NO_WRAP)
    private fun String.normalizedEmail(): String = trim().lowercase()

    private companion object {
        @Volatile
        private var cachedPrefs: SharedPreferences? = null

        @Volatile
        private var offlineSession: OfflineLoginProfile? = null
        private val currentSessionState = MutableStateFlow(AndroidSessionState.SIGNED_OUT)

        private fun sharedPreferences(context: Context): SharedPreferences =
            cachedPrefs ?: synchronized(this) {
                cachedPrefs ?: createRecoverableEncryptedPrefs(context).also {
                    cachedPrefs = it
                }
            }

        private fun createRecoverableEncryptedPrefs(context: Context): SharedPreferences =
            try {
                createEncryptedPrefs(context)
            } catch (_: Exception) {
                // Purge aussi l'alias maître corrompu dans AndroidKeyStore (évite
                // les crash-loops sur OEM Samsung/Xiaomi après restauration/reset).
                runCatching {
                    val keyStore = KeyStore.getInstance("AndroidKeyStore")
                    keyStore.load(null)
                    if (keyStore.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                        keyStore.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
                    }
                }
                context.deleteSharedPreferences(PREFS_FILE)
                createEncryptedPrefs(context)
            }

        private fun createEncryptedPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }

        /** Nom du fichier de prefs — exclu des sauvegardes (voir res/xml). */
        const val PREFS_FILE = "florapin_auth"
        const val KEY_ACCESS = "access_token"
        const val KEY_REFRESH = "refresh_token"
        const val KEY_USER_ID = "user_id"
        const val KEY_SESSION_EXPIRED = "session_expired"
        const val KEY_LEGACY_DATA_OWNER = "legacy_data_owner"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_OFFLINE_EMAIL = "offline_email"
        const val KEY_OFFLINE_USER_ID = "offline_user_id"
        const val KEY_OFFLINE_DISPLAY_NAME = "offline_display_name"
        const val KEY_OFFLINE_CREATED_AT = "offline_created_at"
        const val KEY_OFFLINE_EMAIL_VERIFIED = "offline_email_verified"
        const val KEY_OFFLINE_AVATAR_URL = "offline_avatar_url"
        const val KEY_OFFLINE_SALT = "offline_password_salt"
        const val KEY_OFFLINE_VERIFIER = "offline_password_verifier"
        const val KEY_IDENTITY_PUBLIC = "identity_public_key"
        const val KEY_IDENTITY_PRIVATE = "identity_private_key"
        const val KEY_OFFLINE_IDENTITY_PUBLIC = "offline_identity_public_key"
        const val KEY_OFFLINE_IDENTITY_PRIVATE = "offline_identity_private_key"
        const val SALT_BYTES = 16
        const val PBKDF2_ITERATIONS = 120_000
        const val HASH_BITS = 256
    }
}
