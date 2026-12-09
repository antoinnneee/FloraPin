package com.florapin.app.network.auth

import com.florapin.app.crypto.VaultOutcome
import com.florapin.app.crypto.VaultSessionHelper
import com.florapin.app.network.api.AuthApi
import com.florapin.app.network.api.CryptoApi
import com.florapin.app.network.dto.ChangeEmailRequest
import com.florapin.app.network.dto.ChangePasswordRequest
import com.florapin.app.network.dto.DeleteAccountRequest
import com.florapin.app.network.dto.ForgotPasswordRequest
import com.florapin.app.network.dto.LoginRequest
import com.florapin.app.network.dto.RefreshRequest
import com.florapin.app.network.dto.RegisterRequest
import com.florapin.app.network.dto.ResetPasswordRequest
import com.florapin.app.network.dto.UpdateProfileRequest
import com.florapin.app.network.dto.UserDto
import com.florapin.app.network.dto.VaultDto
import com.florapin.app.network.dto.VerifyEmailRequest
import java.io.File
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import retrofit2.HttpException

/** Orchestration de la session : connexion, inscription, déconnexion et coffre E2EE. */
class SessionManager(
    private val authApi: AuthApi,
    private val tokenStore: TokenStore,
    private val localData: SessionDataCleaner? = null,
    private val cryptoApi: CryptoApi? = null,
) {
    fun isLoggedIn(): Boolean = tokenStore.refreshToken() != null

    suspend fun login(email: String, password: String): UserDto = storageLock.withLock {
        loginInternal(email, password).first
    }

    suspend fun loginWithVault(email: String, password: String): Pair<UserDto, VaultOutcome?> = storageLock.withLock {
        val (user, isOnline) = loginInternal(email, password)
        if (!isOnline) {
            val kp = tokenStore.identityKeyPair()
            return@withLock user to kp?.let { VaultOutcome.Unlocked(it) }
        }
        val api = cryptoApi ?: return@withLock user to null
        val outcome = VaultSessionHelper.ensureVaultOnLogin(api, tokenStore, password)
        user to outcome
    }

    private suspend fun loginInternal(email: String, password: String): Pair<UserDto, Boolean> {
        return try {
            val res = authApi.login(LoginRequest(email, password))
            persistOnlineLogin(email, password, res.user, res.accessToken, res.refreshToken)
            res.user to true
        } catch (error: IOException) {
            val cached = tokenStore.offlineLogin(email, password) ?: throw error
            val user = UserDto(
                id = cached.id,
                email = cached.email,
                displayName = cached.displayName,
                createdAt = cached.createdAt,
                emailVerified = cached.emailVerified,
                avatarUrl = cached.avatarUrl,
            )
            user to false
        }
    }

    suspend fun register(
        email: String,
        password: String,
        displayName: String,
    ): UserDto = storageLock.withLock { registerInternal(email, password, displayName) }

    private suspend fun registerInternal(email: String, password: String, displayName: String): UserDto {
        val res = authApi.register(RegisterRequest(email, password, displayName))
        tokenStore.save(res.accessToken, res.refreshToken)
        tokenStore.saveUserId(res.user.id)
        tokenStore.saveDisplayName(res.user.displayName)
        tokenStore.saveOfflineLogin(email, password, res.user.toOfflineProfile())
        return res.user
    }

    suspend fun registerWithVault(
        email: String,
        password: String,
        displayName: String,
    ): Pair<UserDto, VaultOutcome.Created?> = storageLock.withLock {
        val user = registerInternal(email, password, displayName)
        val api = cryptoApi ?: return@withLock user to null
        val outcome = VaultSessionHelper.setupVaultOnRegister(api, tokenStore, password)
        user to outcome
    }

    suspend fun recoverVault(
        vault: VaultDto,
        recoveryCode: String,
        currentPassword: String?,
    ) {
        val api = cryptoApi ?: return
        VaultSessionHelper.recoverVault(api, tokenStore, vault, recoveryCode, currentPassword)
    }

    suspend fun resetVaultForced(password: String): VaultOutcome.Created {
        val api = checkNotNull(cryptoApi) { "CryptoApi indisponible" }
        return VaultSessionHelper.resetVaultForced(api, tokenStore, password)
    }

    suspend fun fetchCurrentUser(): UserDto = storageLock.withLock {
        val user = authApi.me()
        tokenStore.saveUserId(user.id)
        tokenStore.saveDisplayName(user.displayName)
        user
    }

    suspend fun logout() = storageLock.withLock {
        val refresh = tokenStore.refreshToken()
        try {
            if (refresh != null) authApi.logout(RefreshRequest(refresh))
        } catch (_: Exception) {
        } finally {
            tokenStore.clear()
        }
    }

    suspend fun deleteAccount(password: String): Unit = storageLock.withLock {
        val response = authApi.deleteAccount(DeleteAccountRequest(password))
        if (!response.isSuccessful) {
            throw HttpException(response)
        }
        tokenStore.clear()
        tokenStore.clearOfflineLogin()
        tokenStore.clearIdentityKeys()
        localData?.clearLocalData()
    }

    suspend fun forgotPassword(email: String) {
        val response = authApi.forgotPassword(ForgotPasswordRequest(email))
        if (!response.isSuccessful) throw HttpException(response)
    }

    suspend fun resetPassword(token: String, newPassword: String) {
        val response = authApi.resetPassword(ResetPasswordRequest(token, newPassword))
        if (!response.isSuccessful) throw HttpException(response)
    }

    suspend fun changePassword(oldPassword: String, newPassword: String): Unit = storageLock.withLock {
        val pair = authApi.changePassword(
            ChangePasswordRequest(oldPassword, newPassword),
        )
        tokenStore.save(pair.accessToken, pair.refreshToken)
        tokenStore.updateOfflinePassword(newPassword)
        cryptoApi?.let { api ->
            runCatching { VaultSessionHelper.rewrapPasswordOnChange(api, tokenStore, newPassword) }
        }
    }

    suspend fun requestEmailVerification() {
        val response = authApi.requestEmailVerification()
        if (!response.isSuccessful) throw HttpException(response)
    }

    suspend fun verifyEmail(token: String) {
        val response = authApi.verifyEmail(VerifyEmailRequest(token))
        if (!response.isSuccessful) throw HttpException(response)
    }

    suspend fun changeEmail(email: String): UserDto {
        val user = authApi.changeEmail(ChangeEmailRequest(email))
        tokenStore.saveDisplayName(user.displayName)
        return user
    }

    suspend fun updateDisplayName(displayName: String): UserDto {
        val user = authApi.updateProfile(UpdateProfileRequest(displayName))
        tokenStore.saveDisplayName(user.displayName)
        return user
    }

    suspend fun uploadAvatar(file: File): UserDto {
        val mediaType = when (file.extension.lowercase()) {
            "webp" -> "image/webp"
            "png" -> "image/png"
            else -> "image/jpeg"
        }
        val body = file.asRequestBody(mediaType.toMediaType())
        val part = MultipartBody.Part.createFormData("file", file.name, body)
        return authApi.uploadAvatar(part)
    }

    private fun persistOnlineLogin(
        email: String,
        password: String,
        user: UserDto,
        accessToken: String,
        refreshToken: String,
    ) {
        tokenStore.save(accessToken, refreshToken)
        tokenStore.saveUserId(user.id)
        tokenStore.saveDisplayName(user.displayName)
        tokenStore.saveOfflineLogin(email, password, user.toOfflineProfile())
    }

    private fun UserDto.toOfflineProfile() = OfflineLoginProfile(
        id = id,
        email = email,
        displayName = displayName,
        createdAt = createdAt,
        emailVerified = emailVerified,
        avatarUrl = avatarUrl,
    )
    companion object {
        internal val storageLock = Mutex()
    }
}
