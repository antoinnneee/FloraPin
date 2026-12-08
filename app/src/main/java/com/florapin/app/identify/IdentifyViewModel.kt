package com.florapin.app.identify

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.IdentityKeyPair
import com.florapin.app.crypto.MediaKeyRegistry
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.api.IdentificationApi
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.identityKeyPair
import com.florapin.app.network.dto.FlowerDto
import com.florapin.app.network.dto.ProposeSpeciesRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** État de l'écran « Fleurs à identifier » (NODE-134). */
data class IdentifyUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val flowers: List<FlowerDto> = emptyList(),
    val error: String? = null,
    val proposedIds: Set<String> = emptySet(),
    val submittingIds: Set<String> = emptySet(),
    val submitErrors: Map<String, String> = emptyMap(),
)

/**
 * Fleurs « à identifier » partagées avec moi : liste (GET /identification-requests)
 * et envoi d'une proposition d'espèce (POST flowers/{id}/proposals) par ami.
 */
class IdentifyViewModel(
    private val api: IdentificationApi,
    private val badgeStore: IdentifyBadgeStore? = null,
    private val keyPairProvider: () -> IdentityKeyPair? = { null },
) : ViewModel() {

    private val _state = MutableStateFlow(IdentifyUiState())
    val state: StateFlow<IdentifyUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load(isRefresh: Boolean = false) {
        _state.update { it.copy(loading = !isRefresh, refreshing = isRefresh, error = null) }
        viewModelScope.launch {
            try {
                val kp = keyPairProvider()
                val flowers = api.listToIdentify()
                    .map { FlowerCryptoMapper.decryptFlower(it, kp) }
                    .sortedByDescending {
                        it.identificationRequestedAt ?: it.createdAt
                    }
                _state.update {
                    it.copy(loading = false, refreshing = false, flowers = flowers, error = null)
                }
                badgeStore?.markSeen(flowers.map { it.id }.toSet())
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        error = e.message ?: "Impossible de charger les demandes.",
                    )
                }
            }
        }
    }

    fun refresh() = load(isRefresh = true)

    fun propose(flowerId: String, species: String) {
        val trimmed = species.trim()
        if (trimmed.isEmpty()) return
        if (flowerId in _state.value.submittingIds) return
        _state.update {
            it.copy(
                submittingIds = it.submittingIds + flowerId,
                submitErrors = it.submitErrors - flowerId,
            )
        }
        viewModelScope.launch {
            try {
                val contentKey = MediaKeyRegistry.contentKeyForFlower(flowerId)
                val req = if (contentKey != null) {
                    ProposeSpeciesRequest(
                        species = null,
                        encryptionVersion = 1,
                        encryptedSpecies = FlowerCryptoMapper.encryptProposal(trimmed, contentKey),
                    )
                } else {
                    ProposeSpeciesRequest(species = trimmed)
                }
                api.propose(flowerId, req)
                _state.update {
                    it.copy(
                        submittingIds = it.submittingIds - flowerId,
                        proposedIds = it.proposedIds + flowerId,
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        submittingIds = it.submittingIds - flowerId,
                        submitErrors = it.submitErrors +
                            (flowerId to (e.message ?: "Échec de l'envoi.")),
                    )
                }
            }
        }
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val tokenStore = EncryptedTokenStore(context.applicationContext)
                    val apis = NetworkModule.createAuthenticated(tokenStore)
                    return IdentifyViewModel(
                        apis.identification,
                        IdentifyBadgeStore(context.applicationContext),
                        keyPairProvider = { tokenStore.identityKeyPair() },
                    ) as T
                }
            }
    }
}
