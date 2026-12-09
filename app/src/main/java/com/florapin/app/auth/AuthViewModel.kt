package com.florapin.app.auth

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.florapin.app.crypto.VaultOutcome
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.SessionManager
import com.florapin.app.network.dto.UserDto
import com.florapin.app.network.dto.VaultDto
import com.florapin.app.ui.components.networkErrorMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** État de l'UI d'authentification et du déverrouillage E2EE. */
sealed interface AuthUiState {
    data object Idle : AuthUiState
    data object Loading : AuthUiState
    data class ShowRecoveryCode(val user: UserDto, val recoveryCode: String) : AuthUiState
    data class NeedsRecoveryCode(
        val user: UserDto,
        val vault: VaultDto,
        val isBusy: Boolean = false,
        val error: String? = null,
    ) : AuthUiState
    data class Success(val user: UserDto) : AuthUiState
    data class Error(val message: String) : AuthUiState
}

/** ViewModel partagé des écrans Login/Register. */
class AuthViewModel(private val session: SessionManager) : ViewModel() {

    private val _state = MutableStateFlow<AuthUiState>(AuthUiState.Idle)
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    /** Conservé uniquement en RAM pendant le flux login/récupération pour re-chiffrer le coffre. */
    private var pendingPassword: String? = null

    fun login(email: String, password: String) {
        pendingPassword = password
        _state.value = AuthUiState.Loading
        viewModelScope.launch {
            _state.value = try {
                val (user, outcome) = session.loginWithVault(email, password)
                when (outcome) {
                    is VaultOutcome.Created ->
                        AuthUiState.ShowRecoveryCode(user, outcome.recoveryCode)
                    is VaultOutcome.NeedsRecoveryCode ->
                        AuthUiState.NeedsRecoveryCode(user, outcome.vault)
                    is VaultOutcome.Unlocked, null -> {
                        pendingPassword = null
                        AuthUiState.Success(user)
                    }
                }
            } catch (e: Exception) {
                pendingPassword = null
                AuthUiState.Error(messageOf(e))
            }
        }
    }

    fun register(email: String, password: String, displayName: String) {
        pendingPassword = password
        _state.value = AuthUiState.Loading
        viewModelScope.launch {
            _state.value = try {
                val (user, outcome) = session.registerWithVault(email, password, displayName)
                if (outcome != null) {
                    AuthUiState.ShowRecoveryCode(user, outcome.recoveryCode)
                } else {
                    pendingPassword = null
                    AuthUiState.Success(user)
                }
            } catch (e: Exception) {
                pendingPassword = null
                AuthUiState.Error(messageOf(e))
            }
        }
    }

    fun submitRecoveryCode(code: String) {
        val current = _state.value as? AuthUiState.NeedsRecoveryCode ?: return
        if (current.isBusy) return
        _state.value = current.copy(isBusy = true, error = null)
        viewModelScope.launch {
            _state.value = try {
                session.recoverVault(current.vault, code, pendingPassword)
                pendingPassword = null
                AuthUiState.Success(current.user)
            } catch (_: Exception) {
                current.copy(
                    isBusy = false,
                    error = "Clé de récupération invalide. Vérifiez les caractères saisis.",
                )
            }
        }
    }

    fun resetVault() {
        val current = _state.value as? AuthUiState.NeedsRecoveryCode ?: return
        val password = pendingPassword ?: return
        if (current.isBusy) return
        _state.value = current.copy(isBusy = true, error = null)
        viewModelScope.launch {
            _state.value = try {
                val created = session.resetVaultForced(password)
                AuthUiState.ShowRecoveryCode(current.user, created.recoveryCode)
            } catch (e: Exception) {
                current.copy(isBusy = false, error = messageOf(e))
            }
        }
    }

    fun confirmRecoveryCodeShown() {
        val current = _state.value as? AuthUiState.ShowRecoveryCode ?: return
        pendingPassword = null
        _state.value = AuthUiState.Success(current.user)
    }

    fun logout(onComplete: () -> Unit) {
        viewModelScope.launch {
            pendingPassword = null
            session.logout()
            _state.value = AuthUiState.Idle
            onComplete()
        }
    }

    fun clearError() {
        if (_state.value is AuthUiState.Error) _state.value = AuthUiState.Idle
    }

    fun discardExpiredVaultFlow() {
        when (_state.value) {
            is AuthUiState.ShowRecoveryCode, is AuthUiState.NeedsRecoveryCode, is AuthUiState.Success -> {
                pendingPassword = null
                _state.value = AuthUiState.Idle
            }
            else -> Unit
        }
    }

    private fun messageOf(error: Exception): String = networkErrorMessage(error) { code ->
        when (code) {
            401 -> "Identifiants invalides."
            403 -> "Ce compte a été suspendu."
            409 -> "Un compte existe déjà avec cet email."
            else -> null
        }
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val tokenStore = EncryptedTokenStore(context.applicationContext)
                    val apis = NetworkModule.createAuthenticated(tokenStore)
                    val session = NetworkModule.sessionManager(apis, tokenStore)
                    return AuthViewModel(session) as T
                }
            }
    }
}
