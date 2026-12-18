package com.florapin.app.feed

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.florapin.app.friends.FriendsBadgeStore
import com.florapin.app.friends.FriendsViewModel
import com.florapin.app.identify.IdentifyBadgeStore
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.dto.FriendUserDto
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Aperçu partagé par l'accueil, la navigation et le profil, sans marquer les demandes vues. */
data class SocialOverview(
    val friends: List<FriendUserDto>? = null,
    val invitations: Int = 0,
    val newInvitations: Int = 0,
    val newIdentifications: Int = 0,
)

/**
 * Compte les fleurs du feed « Partagées » non encore vues, pour le badge de
 * nouveautés sur l'onglet 🖼️ de la bottom bar (visible depuis tous les onglets).
 *
 * Le badge se calcule à partir des fleurs courantes du feed comparées à
 * l'ensemble « vu » de [FeedBadgeStore] (marqué par [SharedFeedViewModel] à
 * l'ouverture de l'onglet). [AndroidViewModel] pour le contexte applicatif : la
 * factory par défaut suffit (pas d'injection).
 */
class FeedBadgeViewModel(application: Application) : AndroidViewModel(application) {

    private val apis by lazy {
        NetworkModule.createAuthenticated(EncryptedTokenStore(application))
    }
    private val tokenStore = EncryptedTokenStore(application)

    private val _badge = MutableStateFlow(0)
    /** Nombre de fleurs du feed non encore vues (0 = pas de badge). */
    val badge: StateFlow<Int> = _badge.asStateFlow()

    private val _overview = MutableStateFlow(SocialOverview())
    val overview = _overview.asStateFlow()
    private var overviewJob: Job? = null

    fun refreshOverview() {
        val owner = tokenStore.userId() ?: return reset()
        overviewJob?.cancel()
        overviewJob = viewModelScope.launch overview@{
            launch {
                val list = runCatching { apis.friendships.list() }.getOrNull() ?: return@launch
                ensureActive()
                if (tokenStore.userId() != owner) return@launch
                val groups = FriendsViewModel.categorize(list)
                val incoming = groups.incoming.map { it.id }
                val unseen = FriendsBadgeStore(getApplication()).unseenCount(incoming)
                _overview.update {
                    it.copy(
                        friends = groups.friends.map { friend -> friend.user },
                        invitations = incoming.size,
                        newInvitations = unseen,
                    )
                }
            }
            launch {
                val requests = runCatching { apis.identification.listToIdentify() }
                    .getOrNull() ?: return@launch
                ensureActive()
                if (tokenStore.userId() != owner) return@launch
                val unseen = IdentifyBadgeStore(getApplication()).unseenCount(requests.map { it.id })
                _overview.update { it.copy(newIdentifications = unseen) }
            }
        }
    }

    fun reset() {
        overviewJob?.cancel()
        _overview.value = SocialOverview()
        _badge.value = 0
    }

    /**
     * Recalcule le badge : récupère la première page du feed et compte les fleurs
     * non encore vues. Appelé à chaque changement d'onglet (l'ouverture de l'onglet
     * Partagées aura marqué ses fleurs comme vues → 0). Silencieux hors-ligne / non
     * connecté (on conserve la dernière valeur connue).
     */
    fun refresh() {
        val owner = tokenStore.userId()
        if (owner == null) {
            reset()
            return
        }
        val store = FeedBadgeStore(getApplication())
        viewModelScope.launch {
            try {
                val ids = apis.feed.getFeed(sort = "date", limit = PAGE_SIZE).map { it.id }
                if (tokenStore.userId() == owner) _badge.value = store.unseenCount(ids)
            } catch (_: Exception) {
                // hors-ligne / non connecté : on garde la valeur actuelle
            }
        }
    }

    private companion object {
        /** Fenêtre de fleurs prise en compte pour le badge (aligne sur la 1re page du feed). */
        const val PAGE_SIZE = 20
    }
}
