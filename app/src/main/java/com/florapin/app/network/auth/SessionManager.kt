package com.florapin.app.network.auth

import com.florapin.app.crypto.MediaKeyRegistry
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
) {
    fun isLoggedIn(): Boolean = tokenStore.refreshToken() != null

    suspend fun login(email: String, password: String): UserDto = storageLock.withLock {
        loginInternal(email, password).first
    }

    suspend fun loginWithVault(email: String, password: String): Pair<UserDto, VaultOutcome?> = storageLock.withLock {
        val (user, isOnline) = loginInternal(email, password)
        if (!isOnline) return@withLock user to localVault()
        val api = cryptoApi ?: return@withLock user to null
        try {
            user to VaultSessionHelper.ensureVaultOnLogin(api, tokenStore, password)
        } catch (error: Exception) {
            if (!error.isServiceUnavailable()) throw error
            loginOffline(email, password, error) to localVault()
        }
    }

    private suspend fun loginInternal(email: String, password: String): Pair<UserDto, Boolean> {
        val res = try {
            authApi.login(LoginRequest(email, password))
        } catch (error: Exception) {
            if (!error.isServiceUnavailable()) throw error
            return loginOffline(email, password, error) to false
        }
        persistOnlineLogin(email, password, res.user, res.accessToken, res.refreshToken)
        return res.user to true
    }

    private suspend fun loginOffline(email: String, password: String, error: Exception): UserDto {
        val cached = withContext(computeDispatcher) {
            tokenStore.offlineLogin(email, password)
        } ?: throw error
        MediaKeyRegistry.clear()
        tokenStore.startOfflineSession(cached)
        return UserDto(
            id = cached.id,
            email = cached.email,
            displayName = cached.displayName,
            createdAt = cached.createdAt,
            emailVerified = cached.emailVerified,
            avatarUrl = cached.avatarUrl,
        )
    }

    private fun localVault(): VaultOutcome.Unlocked? = tokenStore.identityKeyPair()?.let { VaultOutcome.Unlocked(it) }

    private fun Exception.isServiceUnavailable(): Boolean =
        this is IOException || (this is HttpException && (code() == 408 || code() in 500..599))

    suspend fun register(
        email: String,
        password: String,
        displayName: String,
    ): UserDto = storageLock.withLock { registerInternal(email, password, displayName) }

    private suspend fun registerInternal(email: String, password: String, displayName: String): UserDto {
        val res = authApi.register(RegisterRequest(email, password, displayName))
        persistOnlineLogin(email, password, res.user, res.accessToken, res.refreshToken)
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
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
        } finally {
            tokenStore.clear()
            MediaKeyRegistry.clear()
        }
    }

    suspend fun deleteAccount(accountId: String, password: String) = storageLock.withLock {
        if (accountId.isBlank() || tokenStore.userId() != accountId) throw AccountDeletionIdentityChanged()
        val serverAccount = try {
            authApi.me().id
        } catch (error: HttpException) {
            if (error.code() == 401) throw AccountDeletionIdentityChanged()
            throw error
        }
        if (serverAccount != accountId || tokenStore.userId() != accountId) throw AccountDeletionIdentityChanged()

        val response = authApi.deleteAccount(DeleteAccountRequest(password))
        if (!response.isSuccessful) {
            throw HttpException(response)
        }
        withContext(NonCancellable) {
            tokenStore.clearDeletedAccount(accountId)
            MediaKeyRegistry.clear()
            localData?.clearLocalData(accountId)
            Unit
        }
    }

    suspend fun forgotPassword(email: String) {
        val response = authApi.forgotPassword(ForgotPasswordRequest(email))
        if (!response.isSuccessful) throw HttpException(response)
    }

    suspend fun resetPassword(token: String, newPassword: String) {
        val response = authApi.resetPassword(ResetPasswordRequest(token, newPassword))
        if (!response.isSuccessful) throw HttpException(response)
    }

    suspend fun changePassword(oldPassword: String, newPassword: String) = storageLock.withLock {
        val pair = authApi.changePassword(
            ChangePasswordRequest(oldPassword, newPassword),
        )
        tokenStore.save(pair.accessToken, pair.refreshToken)
        withContext(computeDispatcher) {
            tokenStore.updateOfflinePassword(newPassword)
        }
        cryptoApi?.let { api ->
            runCatching { VaultSessionHelper.rewrapPasswordOnChange(api, tokenStore, newPassword) }
        }
        Unit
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

    private suspend fun persistOnlineLogin(
        email: String,
        password: String,
        user: UserDto,
        accessToken: String,
        refreshToken: String,
    ) {
        val profile = user.toOfflineProfile()
        MediaKeyRegistry.clear()
        tokenStore.startSession(accessToken, refreshToken, profile)
        withContext(computeDispatcher) {
            tokenStore.saveOfflineLogin(email, password, profile)
        }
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
        /** La synchronisation garde la même bibliothèque et la même session pour toute sa passe. */
        internal val storageLock = Mutex()
    }
}

internal class AccountDeletionIdentityChanged : IllegalStateException("Le compte à supprimer n'est plus connecté.")
