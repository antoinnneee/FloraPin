package com.florapin.app.identify

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.IdentityKeyPair
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.api.IdentificationApi
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.identityKeyPair
import com.florapin.app.network.dto.MyIdentificationRequestDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** État de l'onglet « Mes demandes » (TÂCHE 4.1). */
data class MyRequestsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val requests: List<MyIdentificationRequestDto> = emptyList(),
    val error: String? = null,
    val remindingIds: Set<String> = emptySet(),
    val remindedIds: Set<String> = emptySet(),
    val remindErrors: Map<String, String> = emptyMap(),
)

/**
 * Onglet « Mes demandes » (TÂCHE 4.1) : l'état de mes propres sollicitations
 * d'identification — mes fleurs en attente et « qui a proposé quoi ».
 */
class MyRequestsViewModel(
    private val api: IdentificationApi,
    private val keyPairProvider: () -> IdentityKeyPair? = { null },
) : ViewModel() {

    private val _state = MutableStateFlow(MyRequestsUiState())
    val state: StateFlow<MyRequestsUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load(isRefresh: Boolean = false) {
        _state.update { it.copy(loading = !isRefresh, refreshing = isRefresh, error = null) }
        viewModelScope.launch {
            _state.value = try {
                val kp = keyPairProvider()
                val requests = api.listMyRequests()
                    .map { req ->
                        val decFlower = FlowerCryptoMapper.decryptFlower(req.flower, kp)
                        req.copy(
                            flower = decFlower,
                            proposals = req.proposals.map { p ->
                                FlowerCryptoMapper.decryptProposal(p)
                            },
                        )
                    }
                    .sortedByDescending {
                        it.flower.identificationRequestedAt ?: it.flower.createdAt
                    }
                _state.value.copy(
                    loading = false,
                    refreshing = false,
                    requests = requests,
                    error = null,
                )
            } catch (e: Exception) {
                _state.value.copy(
                    loading = false,
                    refreshing = false,
                    error = e.message ?: "Impossible de charger vos demandes.",
                )
            }
        }
    }

    fun refresh() = load(isRefresh = true)

    fun remind(flowerId: String) {
        if (flowerId in _state.value.remindingIds) return
        _state.update {
            it.copy(
                remindingIds = it.remindingIds + flowerId,
                remindErrors = it.remindErrors - flowerId,
            )
        }
        viewModelScope.launch {
            _state.update {
                try {
                    val response = api.remind(flowerId)
                    if (response.isSuccessful) {
                        it.copy(
                            remindingIds = it.remindingIds - flowerId,
                            remindedIds = it.remindedIds + flowerId,
                        )
                    } else {
                        val message = if (response.code() == 409) {
                            "Vous avez déjà relancé vos amis récemment."
                        } else {
                            "Échec de la relance (${response.code()})."
                        }
                        it.copy(
                            remindingIds = it.remindingIds - flowerId,
                            remindErrors = it.remindErrors + (flowerId to message),
                        )
                    }
                } catch (e: Exception) {
                    it.copy(
                        remindingIds = it.remindingIds - flowerId,
                        remindErrors = it.remindErrors +
                            (flowerId to (e.message ?: "Impossible de relancer.")),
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
                    return MyRequestsViewModel(
                        apis.identification,
                        keyPairProvider = { tokenStore.identityKeyPair() },
                    ) as T
                }
            }
    }
}
