package com.florapin.app.friends

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.IdentityKeyPair
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.api.FriendshipsApi
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.identityKeyPair
import com.florapin.app.network.dto.FriendProfileDto
import com.florapin.app.ui.components.networkErrorMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** État de l'écran « profil d'ami » (TÂCHE 5.7) : chargement / profil / erreur. */
data class FriendProfileUiState(
    val loading: Boolean = true,
    val profile: FriendProfileDto? = null,
    val error: String? = null,
    val blocking: Boolean = false,
)

class FriendProfileViewModel(
    private val userId: String,
    private val api: FriendshipsApi,
    private val keyPairProvider: () -> IdentityKeyPair? = { null },
) : ViewModel() {

    private val _state = MutableStateFlow(FriendProfileUiState())
    val state: StateFlow<FriendProfileUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val kp = keyPairProvider()
                val raw = api.profile(userId)
                val profile = raw.copy(
                    sharedFlowers = raw.sharedFlowers.map {
                        FlowerCryptoMapper.decryptFlower(it, kp)
                    },
                )
                _state.value = FriendProfileUiState(loading = false, profile = profile)
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, error = networkErrorMessage(e))
                }
            }
        }
    }

    fun blockUser(onBlocked: () -> Unit) {
        if (_state.value.blocking) return
        _state.update { it.copy(blocking = true, error = null) }
        viewModelScope.launch {
            try {
                api.block(userId)
                FriendshipEvents.notifyChanged()
                onBlocked()
            } catch (e: Exception) {
                _state.update {
                    it.copy(blocking = false, error = networkErrorMessage(e))
                }
            }
        }
    }

    companion object {
        fun factory(context: Context, userId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val tokenStore = EncryptedTokenStore(context.applicationContext)
                    val apis = NetworkModule.createAuthenticated(tokenStore)
                    return FriendProfileViewModel(
                        userId,
                        apis.friendships,
                        keyPairProvider = { tokenStore.identityKeyPair() },
                    ) as T
                }
            }
    }
}
