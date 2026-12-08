package com.florapin.app.share

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.florapin.app.crypto.KeyDistributionEngine
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.api.FriendshipsApi
import com.florapin.app.network.api.SharesApi
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.dto.CreateShareRequest
import com.florapin.app.network.dto.FriendUserDto
import com.florapin.app.network.dto.ShareDto
import com.florapin.app.network.dto.ShareToAllFriendsRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

private const val SCOPE_FLOWER = "flower"

data class ShareUiState(
    val loading: Boolean = false,
    val creating: Boolean = false,
    val friends: List<FriendUserDto> = emptyList(),
    val shares: List<ShareDto> = emptyList(),
    val error: String? = null,
)

class ShareViewModel(
    private val friendshipsApi: FriendshipsApi,
    private val sharesApi: SharesApi,
    private val recents: RecentRecipientsStore,
    private val keyDistribution: KeyDistributionEngine? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(ShareUiState(loading = true))
    val state: StateFlow<ShareUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val friends = friendshipsApi.list()
                    .filter { it.status == "accepted" }
                    .map { it.user }
                val shares = sharesApi.listMine()
                _state.value = ShareUiState(
                    loading = false,
                    friends = sortByRecency(friends),
                    shares = shares.distinctBy { it.id },
                )
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = messageOf(e)) }
            }
        }
    }

    private fun sortByRecency(friends: List<FriendUserDto>): List<FriendUserDto> {
        val rank = recents.recentFriendIds().withIndex().associate { (i, id) -> id to i }
        val (recent, others) = friends.partition { it.id in rank }
        return recent.sortedBy { rank.getValue(it.id) } + others
    }

    fun createShare(friendId: String, includeGps: Boolean, flowerId: String) {
        val current = _state.value
        if (current.creating || current.shares.any {
                it.audience == "friend" &&
                    it.sharedWith == friendId &&
                    it.scope == SCOPE_FLOWER &&
                    it.flowerId == flowerId &&
                    it.includeGps == includeGps
            }
        ) {
            return
        }
        _state.update { it.copy(creating = true, error = null) }
        viewModelScope.launch {
            try {
                val share = sharesApi.create(
                    CreateShareRequest(
                        friendId = friendId,
                        scope = SCOPE_FLOWER,
                        flowerId = flowerId,
                        albumId = null,
                        includeGps = includeGps,
                    ),
                )
                runCatching { keyDistribution?.syncPendingGrants() }
                recents.rememberRecentFriend(friendId)
                _state.update {
                    it.copy(
                        shares = it.shares.filterNot { existing -> existing.id == share.id } + share,
                        error = null,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = messageOf(e)) }
            } finally {
                _state.update { it.copy(creating = false) }
            }
        }
    }

    fun createShareForAll(includeGps: Boolean, flowerId: String) {
        val current = _state.value
        if (current.creating || current.shares.any {
                it.audience == "all_friends" &&
                    it.scope == SCOPE_FLOWER &&
                    it.flowerId == flowerId &&
                    it.includeGps == includeGps
            }
        ) {
            return
        }
        _state.update { it.copy(creating = true, error = null) }
        viewModelScope.launch {
            try {
                val share = sharesApi.createForAllFriends(
                    ShareToAllFriendsRequest(
                        scope = SCOPE_FLOWER,
                        flowerId = flowerId,
                        albumId = null,
                        includeGps = includeGps,
                    ),
                )
                runCatching { keyDistribution?.syncPendingGrants() }
                _state.update {
                    it.copy(
                        shares = it.shares.filterNot { existing -> existing.id == share.id } + share,
                        error = null,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = messageOf(e)) }
            } finally {
                _state.update { it.copy(creating = false) }
            }
        }
    }

    fun revoke(id: String) {
        val previous = _state.value.shares
        if (previous.none { it.id == id }) return
        _state.update { it.copy(shares = it.shares.filterNot { s -> s.id == id }, error = null) }
        viewModelScope.launch {
            try {
                sharesApi.revoke(id)
            } catch (e: Exception) {
                _state.update { it.copy(shares = previous, error = messageOf(e)) }
            }
        }
    }

    private fun messageOf(e: Exception): String = when (e) {
        is HttpException -> apiMessage(e) ?: "Erreur réseau. Réessayez."
        else -> e.message ?: "Erreur réseau. Réessayez."
    }

    private fun apiMessage(e: HttpException): String? =
        runCatching {
            val body = e.response()?.errorBody()?.string() ?: return null
            MESSAGE_REGEX.find(body)?.groupValues?.get(1)
        }.getOrNull()

    companion object {
        private val MESSAGE_REGEX = Regex("\"message\"\\s*:\\s*\"([^\"]*)\"")

        fun factory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val appContext = context.applicationContext
                    val tokenStore = EncryptedTokenStore(appContext)
                    val apis = NetworkModule.createAuthenticated(tokenStore)
                    return ShareViewModel(
                        apis.friendships,
                        apis.shares,
                        SharePreferences(appContext),
                        KeyDistributionEngine(apis.crypto, tokenStore),
                    ) as T
                }
            }
    }
}
