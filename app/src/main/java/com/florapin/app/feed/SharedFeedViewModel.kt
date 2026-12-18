package com.florapin.app.feed

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.IdentityKeyPair
import com.florapin.app.data.SavedFlowerEntity
import com.florapin.app.data.SavedFlowerRepository
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.api.FeedApi
import com.florapin.app.network.api.FriendshipsApi
import com.florapin.app.network.api.LikesApi
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.identityKeyPair
import com.florapin.app.network.dto.FlowerDto
import com.florapin.app.network.dto.FriendUserDto
import com.florapin.app.network.dto.ReactionRequest
import com.florapin.app.network.dto.Reactions
import com.florapin.app.network.dto.fullPhotoUrls
import com.florapin.app.network.dto.previewPhotoUrls
import com.florapin.app.network.dto.withReaction
import com.florapin.app.sync.ImageCacher
import com.florapin.app.ui.components.NetworkErrorInfo
import com.florapin.app.ui.components.networkErrorInfo
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Une fleur partagée + le nom de l'ami qui la partage (si connu). */
data class SharedFlowerItem(
    val flower: FlowerDto,
    val ownerName: String?,
    val ownerAvatarUrl: String? = null,
)

sealed interface FeedRow {
    val key: String
    val items: List<SharedFlowerItem>

    data class Single(val item: SharedFlowerItem) : FeedRow {
        override val key: String get() = "flower:${item.flower.id}"
        override val items: List<SharedFlowerItem> get() = listOf(item)
    }

    data class Batch(
        override val key: String,
        val ownerName: String?,
        override val items: List<SharedFlowerItem>,
    ) : FeedRow
}

internal const val BATCH_MIN_SIZE = 3

internal fun SharedFlowerItem.batchKey(): String {
    flower.shareId?.let { return "share:$it" }
    val day = (flower.sharedAt ?: flower.createdAt).take(10)
    return "owner:${flower.ownerId}:day:$day"
}

internal fun groupFeed(items: List<SharedFlowerItem>): List<FeedRow> {
    val groups = LinkedHashMap<String, MutableList<SharedFlowerItem>>()
    for (item in items) {
        groups.getOrPut(item.batchKey()) { mutableListOf() }.add(item)
    }
    return groups.entries.flatMap { (key, group) ->
        if (group.size >= BATCH_MIN_SIZE) {
            listOf(FeedRow.Batch(key, group.first().ownerName, group.toList()))
        } else {
            group.map { FeedRow.Single(it) }
        }
    }
}

internal fun separatorRowIndex(
    items: List<SharedFlowerItem>,
    rows: List<FeedRow>,
    itemIndex: Int?,
): Int? {
    val idx = itemIndex ?: return null
    val boundary = items.getOrNull(idx) ?: return null
    return rows.indexOfFirst { row -> boundary in row.items }.takeIf { it >= 0 }
}

/** Ordre du feed (NODE-140). */
enum class FeedSort(val apiValue: String, val label: String) {
    DATE("date", "Récentes"),
    LIKES("likes", "Meilleures photos"),
}

data class SharedFeedUiState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val items: List<SharedFlowerItem> = emptyList(),
    val error: NetworkErrorInfo? = null,
    val sort: FeedSort = FeedSort.DATE,
    val endReached: Boolean = false,
    val newSeparatorIndex: Int? = null,
    val savedIds: Set<String> = emptySet(),
    val saved: List<SavedFlowerEntity> = emptyList(),
    val showSelectionOnly: Boolean = false,
)

class SharedFeedViewModel(
    private val feedApi: FeedApi,
    private val friendshipsApi: FriendshipsApi,
    private val likesApi: LikesApi,
    private val badgeStore: FeedBadgeStore? = null,
    private val savedRepo: SavedFlowerRepository? = null,
    private val imageCacher: ImageCacher? = null,
    private val keyPairProvider: () -> IdentityKeyPair? = { null },
) : ViewModel() {

    private val _state = MutableStateFlow(SharedFeedUiState(loading = true))
    val state: StateFlow<SharedFeedUiState> = _state.asStateFlow()

    private var authors: Map<String, FriendUserDto> = emptyMap()

    private fun sharedItem(flower: FlowerDto): SharedFlowerItem {
        val author = authors[flower.ownerId]
        return SharedFlowerItem(flower, author?.displayName, author?.avatarUrl)
    }
    private val lastVisitCutoff: String? = badgeStore?.lastVisit()

    init {
        load()
        observeSelection()
    }

    private fun observeSelection() {
        val repo = savedRepo ?: return
        viewModelScope.launch {
            repo.saved.collect { list ->
                _state.update {
                    it.copy(saved = list, savedIds = list.map { s -> s.serverId }.toSet())
                }
            }
        }
    }

    fun load() = fetchFirstPage(isRefresh = false)

    fun refresh() = fetchFirstPage(isRefresh = true)

    private fun fetchFirstPage(isRefresh: Boolean) {
        val sort = _state.value.sort
        _state.update {
            it.copy(
                loading = !isRefresh,
                refreshing = isRefresh,
                error = null,
                endReached = false,
            )
        }
        viewModelScope.launch {
            try {
                val kp = keyPairProvider()
                val flowers = feedApi.getFeed(sort = sort.apiValue, limit = PAGE_SIZE)
                    .map { FlowerCryptoMapper.decryptFlower(it, kp) }
                authors = friendshipsApi.list().associate { it.user.id to it.user }
                val items = flowers.map(::sharedItem)
                val localState = _state.value
                _state.value = SharedFeedUiState(
                    loading = false,
                    items = items,
                    sort = sort,
                    savedIds = localState.savedIds,
                    saved = localState.saved,
                    showSelectionOnly = localState.showSelectionOnly,
                    endReached = sort != FeedSort.DATE || flowers.size < PAGE_SIZE,
                    newSeparatorIndex = if (sort == FeedSort.DATE) {
                        feedNewSeparatorIndex(items, lastVisitCutoff)
                    } else {
                        null
                    },
                )
                badgeStore?.markSeen(flowers.map { it.id }.toSet())
                badgeStore?.markVisited(Instant.now().toString())
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        error = networkErrorInfo(e),
                    )
                }
            }
        }
    }

    fun loadMore() {
        val current = _state.value
        if (current.loading || current.loadingMore || current.endReached) return
        if (current.sort != FeedSort.DATE) return
        val last = current.items.lastOrNull() ?: return
        val cursor = "${last.flower.createdAt}_${last.flower.id}"
        _state.update { it.copy(loadingMore = true, error = null) }
        viewModelScope.launch {
            try {
                val kp = keyPairProvider()
                val flowers = feedApi.getFeed(
                    sort = FeedSort.DATE.apiValue,
                    limit = PAGE_SIZE,
                    before = cursor,
                ).map { FlowerCryptoMapper.decryptFlower(it, kp) }
                val knownIds = current.items.map { it.flower.id }.toSet()
                val newItems = flowers
                    .filter { it.id !in knownIds }
                    .map(::sharedItem)
                _state.update {
                    it.copy(
                        loadingMore = false,
                        items = it.items + newItems,
                        endReached = flowers.size < PAGE_SIZE,
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(loadingMore = false, error = networkErrorInfo(e))
                }
            }
        }
    }

    fun setSort(sort: FeedSort) {
        if (sort == _state.value.sort) return
        _state.update { it.copy(sort = sort) }
        load()
    }

    fun setShowSelectionOnly(enabled: Boolean) {
        _state.update { it.copy(showSelectionOnly = enabled) }
    }

    fun removeOwnerLocally(userId: String) {
        _state.update { state ->
            state.copy(items = state.items.filterNot { it.flower.ownerId == userId })
        }
    }

    fun removeFlowerLocally(flowerId: String) {
        _state.update { state ->
            state.copy(items = state.items.filterNot { it.flower.id == flowerId })
        }
    }

    fun blockUser(userId: String) {
        viewModelScope.launch {
            runCatching { friendshipsApi.block(userId) }.onSuccess {
                removeOwnerLocally(userId)
            }
        }
    }

    fun toggleSaved(item: SharedFlowerItem) {
        val repo = savedRepo ?: return
        val flower = item.flower
        val alreadySaved = flower.id in _state.value.savedIds
        viewModelScope.launch {
            if (alreadySaved) {
                repo.remove(flower.id)
            } else {
                val thumbUrl = flower.previewPhotoUrls().firstOrNull()
                val cachedPath = thumbUrl?.let { imageCacher?.cache(flower.id, it) }
                repo.save(
                    SavedFlowerEntity(
                        serverId = flower.id,
                        ownerId = flower.ownerId,
                        ownerName = item.ownerName,
                        species = flower.species,
                        imagePath = cachedPath ?: "",
                        remoteThumbnailUrl = thumbUrl,
                        remoteImageUrl = flower.fullPhotoUrls().firstOrNull(),
                        latitude = flower.latitude,
                        longitude = flower.longitude,
                        savedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    fun removeSaved(serverId: String) {
        val repo = savedRepo ?: return
        viewModelScope.launch { repo.remove(serverId) }
    }

    fun toggleLike(flowerId: String) {
        val current = _state.value.items.find { it.flower.id == flowerId } ?: return
        if (current.flower.myReaction != null) setReaction(flowerId, null)
        else setReaction(flowerId, Reactions.HEART)
    }

    fun react(flowerId: String, code: String) = setReaction(flowerId, code)

    private fun setReaction(flowerId: String, code: String?) {
        val item = _state.value.items.find { it.flower.id == flowerId } ?: return
        val previous = item.flower
        updateFlower(flowerId) { it.withReaction(code) }
        viewModelScope.launch {
            val ok = runCatching {
                if (code == null) likesApi.unlike(flowerId)
                else likesApi.react(flowerId, ReactionRequest(code))
            }.getOrNull()?.isSuccessful == true
            if (!ok) updateFlower(flowerId) { previous }
        }
    }

    private fun updateFlower(flowerId: String, transform: (FlowerDto) -> FlowerDto) {
        _state.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.flower.id != flowerId) item
                    else item.copy(flower = transform(item.flower))
                },
            )
        }
    }

    companion object {
        private const val PAGE_SIZE = 20

        fun factory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val app = context.applicationContext
                    val tokenStore = EncryptedTokenStore(app)
                    val apis = NetworkModule.createAuthenticated(tokenStore)
                    val imageCacher = ImageCacher(
                        client = OkHttpClient(),
                        targetDir = SavedFlowerRepository.imagesDir(app),
                    )
                    return SharedFeedViewModel(
                        apis.feed,
                        apis.friendships,
                        apis.likes,
                        FeedBadgeStore(app),
                        SavedFlowerRepository.from(app),
                        imageCacher,
                        keyPairProvider = { tokenStore.identityKeyPair() },
                    ) as T
                }
            }
    }
}

internal fun feedNewSeparatorIndex(items: List<SharedFlowerItem>, cutoff: String?): Int? {
    val cutoffInstant = cutoff?.let { runCatching { Instant.parse(it) }.getOrNull() }
        ?: return null
    val idx = items.indexOfFirst { item ->
        val created = runCatching { Instant.parse(item.flower.createdAt) }.getOrNull()
        created == null || !created.isAfter(cutoffInstant)
    }
    return idx.takeIf { it > 0 }
}
