package com.florapin.app.detail

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.MediaKeyRegistry
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.registerLocalKeys
import com.florapin.app.identify.IdentificationStatusBadge
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.api.IdentificationApi
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.dto.AcceptProposalRequest
import com.florapin.app.network.dto.IdentificationStatus
import com.florapin.app.network.dto.SpeciesProposalDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** État de la section « Propositions reçues » (NODE-134, côté propriétaire). */
data class ReceivedProposalsUiState(
    val proposals: List<SpeciesProposalDto> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val acceptingId: String? = null,
    val rejectingId: String? = null,
    val thankingId: String? = null,
)

class ReceivedProposalsViewModel(
    private val api: IdentificationApi,
    private val flowersRepo: FlowerRepository? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(ReceivedProposalsUiState())
    val state: StateFlow<ReceivedProposalsUiState> = _state.asStateFlow()

    /** (Re)charge les propositions reçues pour la fleur [flowerServerId]. */
    fun load(flowerServerId: String) {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            _state.value = try {
                flowersRepo?.findByServerId(flowerServerId)?.registerLocalKeys()
                val contentKey = MediaKeyRegistry.contentKeyForFlower(flowerServerId)
                val proposals = api.listProposals(flowerServerId)
                    .filter { it.status == "pending" }
                    .map { FlowerCryptoMapper.decryptProposal(it, contentKey) }
                _state.value.copy(loading = false, proposals = proposals, error = null)
            } catch (e: Exception) {
                _state.value.copy(loading = false, proposals = emptyList(), error = null)
            }
        }
    }

    fun accept(
        flowerServerId: String,
        proposal: SpeciesProposalDto,
        onAccepted: (String) -> Unit,
    ) {
        if (_state.value.acceptingId != null) return
        _state.update { it.copy(acceptingId = proposal.id, error = null) }
        viewModelScope.launch {
            try {
                val local = flowersRepo?.findByServerId(flowerServerId)
                local?.registerLocalKeys()
                val contentKey = MediaKeyRegistry.contentKeyForFlower(flowerServerId)
                val req = if (local != null && local.encryptionVersion == 1 && contentKey != null) {
                    AcceptProposalRequest(
                        encryptedPayload = FlowerCryptoMapper.encryptMeta(
                            notes = local.notes,
                            species = proposal.species,
                            tags = local.tags,
                            contentKey = contentKey,
                        ),
                    )
                } else {
                    AcceptProposalRequest()
                }
                api.acceptProposal(flowerServerId, proposal.id, req)
                onAccepted(proposal.species)
                _state.update {
                    it.copy(
                        acceptingId = null,
                        proposals = it.proposals.filterNot { p -> p.id == proposal.id },
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        acceptingId = null,
                        error = e.message ?: "Échec de l'acceptation.",
                    )
                }
            }
        }
    }

    fun thank(flowerServerId: String, proposal: SpeciesProposalDto) {
        if (_state.value.thankingId != null) return
        if (proposal.thankedAt != null) return
        _state.update { it.copy(thankingId = proposal.id, error = null) }
        viewModelScope.launch {
            try {
                val contentKey = MediaKeyRegistry.contentKeyForFlower(flowerServerId)
                val updated = FlowerCryptoMapper.decryptProposal(
                    api.thankProposal(flowerServerId, proposal.id),
                    contentKey,
                )
                _state.update {
                    it.copy(
                        thankingId = null,
                        proposals = it.proposals.map { p ->
                            if (p.id == proposal.id) updated else p
                        },
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        thankingId = null,
                        error = e.message ?: "Échec de l'envoi du merci.",
                    )
                }
            }
        }
    }

    fun reject(flowerServerId: String, proposal: SpeciesProposalDto) {
        if (_state.value.rejectingId != null) return
        _state.update { it.copy(rejectingId = proposal.id, error = null) }
        viewModelScope.launch {
            try {
                api.rejectProposal(flowerServerId, proposal.id)
                _state.update {
                    it.copy(
                        rejectingId = null,
                        proposals = it.proposals.filterNot { p -> p.id == proposal.id },
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        rejectingId = null,
                        error = e.message ?: "Échec du refus.",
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
                    val appContext = context.applicationContext
                    val tokenStore = EncryptedTokenStore(appContext)
                    val apis = NetworkModule.createAuthenticated(tokenStore)
                    return ReceivedProposalsViewModel(
                        apis.identification,
                        FlowerRepository.from(appContext),
                    ) as T
                }
            }
    }
}

@Composable
fun ReceivedProposalsSection(
    viewModel: ReceivedProposalsViewModel,
    onAccept: (SpeciesProposalDto) -> Unit,
    onReject: (SpeciesProposalDto) -> Unit,
    onThank: (SpeciesProposalDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.proposals.isEmpty() && state.error == null) return

    val busy = state.acceptingId != null || state.rejectingId != null ||
        state.thankingId != null

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Propositions de vos amis",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            IdentificationStatusBadge(status = IdentificationStatus.PENDING)
        }
        state.proposals.forEach { proposal ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "🌿 ${proposal.species}",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "Proposé par ${
                            proposal.proposedByName.ifBlank { "un ami" }
                        }",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val thanked = proposal.thankedAt != null
                    TextButton(
                        onClick = { onThank(proposal) },
                        enabled = !busy && !thanked,
                    ) {
                        Text(
                            when {
                                thanked -> "Merci envoyé 🌸"
                                state.thankingId == proposal.id -> "…"
                                else -> "Merci 🌸"
                            },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onReject(proposal) },
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (state.rejectingId == proposal.id) "…" else "Refuser")
                        }
                        Button(
                            onClick = { onAccept(proposal) },
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (state.acceptingId == proposal.id) "…" else "Accepter")
                        }
                    }
                }
            }
        }
        state.error?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
