package com.florapin.app.detail

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.florapin.app.R
import com.florapin.app.crypto.FlowerCryptoMapper
import com.florapin.app.crypto.IdentityKeyPair
import com.florapin.app.crypto.MediaKeyRegistry
import com.florapin.app.data.FlowerRepository
import com.florapin.app.data.registerLocalKeys
import com.florapin.app.friends.FriendshipEvents
import com.florapin.app.moderation.ReportDialog
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.api.CommentsApi
import com.florapin.app.network.api.FlowersApi
import com.florapin.app.network.api.FriendshipsApi
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.auth.identityKeyPair
import com.florapin.app.network.dto.CreateCommentRequest
import com.florapin.app.network.dto.FlowerCommentDto
import com.florapin.app.network.dto.FriendUserDto
import com.florapin.app.network.dto.UpdateCommentRequest
import com.florapin.app.ui.components.BotanicalIcon
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** État de la section « Commentaires » d'une fleur. */
data class CommentsUiState(
    val comments: List<FlowerCommentDto> = emptyList(),
    val draft: String = "",
    val loading: Boolean = false,
    val submitting: Boolean = false,
    val deletingId: String? = null,
    val editingId: String? = null,
    val editDraft: String = "",
    val editSubmitting: Boolean = false,
    val replyingTo: FlowerCommentDto? = null,
    val friends: List<FriendUserDto> = emptyList(),
    val friendsLoading: Boolean = false,
    val friendNamesById: Map<String, String> = emptyMap(),
    val mentionSuggestions: List<FriendUserDto> = emptyList(),
    val mentionQuery: String? = null,
    val mentionCursor: Int = 0,
    val error: String? = null,
)

class CommentsViewModel(
    private val api: CommentsApi,
    private val drafts: CommentDraftStore,
    private val friendships: FriendshipsApi? = null,
    private val selfUserId: String? = null,
    private val flowersRepo: FlowerRepository? = null,
    private val flowersApi: FlowersApi? = null,
    private val keyPairProvider: () -> IdentityKeyPair? = { null },
) : ViewModel() {

    private val _state = MutableStateFlow(CommentsUiState())
    val state: StateFlow<CommentsUiState> = _state.asStateFlow()

    private var serverId: String? = null
    private var friendsLoaded = false

    fun currentUserId(): String? = selfUserId

    fun bind(flowerServerId: String) {
        loadFriends()
        if (serverId != flowerServerId) {
            serverId = flowerServerId
            val restoredDraft = drafts.load(flowerServerId)
            val active = MentionText.activeQueryAt(restoredDraft, restoredDraft.length)
            _state.update {
                it.copy(
                    draft = restoredDraft,
                    mentionQuery = active?.query,
                    mentionCursor = restoredDraft.length,
                    mentionSuggestions = suggestionsFor(
                        restoredDraft,
                        restoredDraft.length,
                        it.friends,
                    ),
                )
            }
            load()
            return
        }
        if (!_state.value.loading && _state.value.comments.isNotEmpty()) return
        load()
    }

    private fun loadFriends() {
        val friendshipsApi = friendships ?: return
        if (friendsLoaded || _state.value.friendsLoading) return
        _state.update { it.copy(friendsLoading = true) }
        viewModelScope.launch {
            val accepted = runCatching { friendshipsApi.list() }.getOrNull()
                ?.filter { it.status == "accepted" }
                ?.map { it.user }
            if (accepted == null) {
                _state.update { it.copy(friendsLoading = false) }
                return@launch
            }
            friendsLoaded = true
            _state.update {
                it.copy(
                    friends = accepted,
                    friendsLoading = false,
                    friendNamesById = accepted.associate { u -> u.id to u.displayName },
                    mentionSuggestions = suggestionsFor(
                        it.draft,
                        it.mentionCursor,
                        accepted,
                    ),
                )
            }
        }
    }

    fun load() {
        val id = serverId ?: return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            _state.value = try {
                val contentKey = resolveContentKey(id)
                val decrypted = api.list(id).map {
                    FlowerCryptoMapper.decryptComment(it, contentKey)
                }
                _state.value.copy(loading = false, comments = decrypted, error = null)
            } catch (e: Exception) {
                _state.value.copy(loading = false, comments = emptyList(), error = null)
            }
        }
    }

    private suspend fun resolveContentKey(flowerServerId: String): ByteArray? {
        MediaKeyRegistry.contentKeyForFlower(flowerServerId)?.let { return it }
        flowersRepo?.findByServerId(flowerServerId)?.registerLocalKeys()
        MediaKeyRegistry.contentKeyForFlower(flowerServerId)?.let { return it }
        val apiFlowers = flowersApi ?: return null
        val dto = runCatching { apiFlowers.get(flowerServerId) }.getOrNull() ?: return null
        FlowerCryptoMapper.decryptFlower(dto, keyPairProvider())
        return MediaKeyRegistry.contentKeyForFlower(flowerServerId)
    }

    fun updateDraft(text: String, cursor: Int = text.length) {
        val safeCursor = cursor.coerceIn(0, text.length)
        val active = MentionText.activeQueryAt(text, safeCursor)
        _state.update {
            it.copy(
                draft = text,
                mentionQuery = active?.query,
                mentionCursor = safeCursor,
                mentionSuggestions = suggestionsFor(text, safeCursor),
            )
        }
        if (active != null && _state.value.friends.isEmpty()) loadFriends()
        serverId?.let { drafts.save(it, text) }
    }

    fun selectMention(friend: FriendUserDto): String =
        selectMentionAt(friend, _state.value.mentionCursor).text

    fun selectMentionAt(friend: FriendUserDto, cursor: Int): MentionText.Insertion {
        val insertion = MentionText.insertMentionAt(_state.value.draft, friend.id, cursor)
        _state.update {
            it.copy(
                draft = insertion.text,
                friendNamesById = it.friendNamesById + (friend.id to friend.displayName),
                mentionSuggestions = emptyList(),
                mentionQuery = null,
                mentionCursor = insertion.cursor,
            )
        }
        serverId?.let { drafts.save(it, insertion.text) }
        return insertion
    }

    fun dismissMentionSuggestions() {
        _state.update { it.copy(mentionSuggestions = emptyList(), mentionQuery = null) }
    }

    private fun suggestionsFor(
        text: String,
        cursor: Int = text.length,
        friends: List<FriendUserDto> = _state.value.friends,
    ): List<FriendUserDto> {
        val query = MentionText.activeQueryAt(text, cursor)?.query ?: return emptyList()
        return friends
            .filter { it.displayName.contains(query, ignoreCase = true) }
            .sortedBy { it.displayName.lowercase() }
            .take(6)
    }

    fun startReply(comment: FlowerCommentDto) {
        _state.update { it.copy(replyingTo = comment, error = null) }
    }

    fun cancelReply() {
        _state.update { it.copy(replyingTo = null) }
    }

    fun submit() {
        val id = serverId ?: return
        val body = _state.value.draft.trim()
        if (body.isEmpty() || _state.value.submitting) return
        val replyToId = _state.value.replyingTo?.id
        _state.update { it.copy(submitting = true, error = null) }
        viewModelScope.launch {
            try {
                val contentKey = resolveContentKey(id)
                val req = if (contentKey != null) {
                    CreateCommentRequest(
                        body = null,
                        replyToId = replyToId,
                        encryptionVersion = 1,
                        encryptedBody = FlowerCryptoMapper.encryptComment(body, contentKey),
                        mentionedUserIds = FlowerCryptoMapper.extractMentionUserIds(body),
                    )
                } else {
                    CreateCommentRequest(body, replyToId)
                }
                val created = FlowerCryptoMapper.decryptComment(api.post(id, req), contentKey)
                drafts.clear(id)
                _state.update {
                    it.copy(
                        submitting = false,
                        draft = "",
                        replyingTo = null,
                        mentionSuggestions = emptyList(),
                        mentionQuery = null,
                        comments = it.comments + created,
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        submitting = false,
                        error = e.message ?: "Échec de l'envoi.",
                    )
                }
            }
        }
    }

    fun startEdit(comment: FlowerCommentDto) {
        _state.update { it.copy(editingId = comment.id, editDraft = comment.body, error = null) }
    }

    fun updateEditDraft(text: String) {
        _state.update { it.copy(editDraft = text) }
    }

    fun cancelEdit() {
        _state.update { it.copy(editingId = null, editDraft = "") }
    }

    fun submitEdit() {
        val id = serverId ?: return
        val commentId = _state.value.editingId ?: return
        val body = _state.value.editDraft.trim()
        if (body.isEmpty() || _state.value.editSubmitting) return
        _state.update { it.copy(editSubmitting = true, error = null) }
        viewModelScope.launch {
            try {
                val contentKey = resolveContentKey(id)
                val req = if (contentKey != null) {
                    UpdateCommentRequest(
                        body = null,
                        encryptionVersion = 1,
                        encryptedBody = FlowerCryptoMapper.encryptComment(body, contentKey),
                        mentionedUserIds = FlowerCryptoMapper.extractMentionUserIds(body),
                    )
                } else {
                    UpdateCommentRequest(body)
                }
                val updated = FlowerCryptoMapper.decryptComment(
                    api.update(id, commentId, req),
                    contentKey,
                )
                _state.update {
                    it.copy(
                        editSubmitting = false,
                        editingId = null,
                        editDraft = "",
                        comments = it.comments.map { c -> if (c.id == updated.id) updated else c },
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        editSubmitting = false,
                        error = e.message ?: "Échec de la modification.",
                    )
                }
            }
        }
    }

    fun delete(comment: FlowerCommentDto) {
        val id = serverId ?: return
        if (_state.value.deletingId != null) return
        _state.update { it.copy(deletingId = comment.id, error = null) }
        viewModelScope.launch {
            val ok = runCatching { api.delete(id, comment.id) }
                .getOrNull()?.isSuccessful == true
            _state.update {
                if (ok) {
                    it.copy(
                        deletingId = null,
                        comments = it.comments.filterNot { c -> c.id == comment.id },
                    )
                } else {
                    it.copy(deletingId = null, error = "Échec de la suppression.")
                }
            }
        }
    }

    fun removeCommentsByAuthorLocally(userId: String) {
        _state.update {
            it.copy(comments = it.comments.filterNot { c -> c.authoredBy == userId })
        }
    }

    fun blockAuthor(userId: String) {
        val friendshipsApi = friendships ?: return
        viewModelScope.launch {
            runCatching { friendshipsApi.block(userId) }.onSuccess {
                FriendshipEvents.notifyChanged()
                removeCommentsByAuthorLocally(userId)
            }.onFailure {
                _state.update { s -> s.copy(error = "Impossible de bloquer cet utilisateur.") }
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
                    val drafts = PrefsCommentDraftStore(appContext)
                    return CommentsViewModel(
                        apis.comments,
                        drafts,
                        apis.friendships,
                        selfUserId = tokenStore.userId(),
                        flowersRepo = FlowerRepository.from(appContext),
                        flowersApi = apis.flowers,
                        keyPairProvider = { tokenStore.identityKeyPair() },
                    ) as T
                }
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSection(
    viewModel: CommentsViewModel,
    modifier: Modifier = Modifier,
    scrollComments: Boolean = false,
    onOpenProfile: (String) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = if (state.comments.isEmpty()) {
                "Commentaires"
            } else {
                "Commentaires (${state.comments.size})"
            },
            style = MaterialTheme.typography.titleMedium,
        )

        val commentsModifier = if (scrollComments) {
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
        } else {
            Modifier
        }
        CommentList(
            state = state,
            viewModel = viewModel,
            onOpenProfile = onOpenProfile,
            modifier = commentsModifier,
        )

        state.replyingTo?.let { target ->
            ReplyBanner(target = target, onCancel = { viewModel.cancelReply() })
        }

        var field by remember {
            mutableStateOf(TextFieldValue(state.draft, TextRange(state.draft.length)))
        }
        LaunchedEffect(state.draft) {
            if (field.text != state.draft) {
                field = TextFieldValue(state.draft, TextRange(state.draft.length))
            }
        }

        val mentionMenuExpanded = state.mentionQuery != null
        val onFieldChange: (TextFieldValue) -> Unit = { newValue ->
            field = newValue
            viewModel.updateDraft(newValue.text, newValue.selection.end)
        }
        val onSelectMention: (FriendUserDto) -> Unit = { friend ->
            val insertion = viewModel.selectMentionAt(friend, field.selection.end)
            field = TextFieldValue(insertion.text, TextRange(insertion.cursor))
        }

        if (scrollComments) {
            if (mentionMenuExpanded) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 216.dp),
                ) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        MentionSuggestionItems(state = state, onSelect = onSelectMention)
                    }
                }
            }
            CommentDraftField(
                field = field,
                state = state,
                onValueChange = onFieldChange,
                onSubmit = viewModel::submit,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            ExposedDropdownMenuBox(
                expanded = mentionMenuExpanded,
                onExpandedChange = { expanded ->
                    if (!expanded) viewModel.dismissMentionSuggestions()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                CommentDraftField(
                    field = field,
                    state = state,
                    onValueChange = onFieldChange,
                    onSubmit = viewModel::submit,
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, enabled = true)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(
                    expanded = mentionMenuExpanded,
                    onDismissRequest = viewModel::dismissMentionSuggestions,
                ) {
                    MentionSuggestionItems(state = state, onSelect = onSelectMention)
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

@Composable
private fun CommentDraftField(
    field: TextFieldValue,
    state: CommentsUiState,
    onValueChange: (TextFieldValue) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mentionColor = MaterialTheme.colorScheme.primary
    OutlinedTextField(
        value = field,
        onValueChange = onValueChange,
        modifier = modifier.heightIn(min = 56.dp),
        placeholder = {
            Text(
                if (state.replyingTo != null) "Écrire une réponse…"
                else "Ajouter un commentaire… (@ pour mentionner)",
            )
        },
        enabled = !state.submitting,
        maxLines = 4,
        visualTransformation = remember(state.friendNamesById, mentionColor) {
            MentionVisualTransformation(state.friendNamesById, mentionColor)
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onSubmit() }),
        trailingIcon = {
            TextButton(
                onClick = onSubmit,
                enabled = state.draft.isNotBlank() && !state.submitting,
            ) {
                Text("Envoyer")
            }
        },
    )
}

@Composable
private fun MentionSuggestionItems(
    state: CommentsUiState,
    onSelect: (FriendUserDto) -> Unit,
) {
    if (state.mentionSuggestions.isEmpty()) {
        DropdownMenuItem(
            text = {
                Text(
                    when {
                        state.friendsLoading -> "Chargement des amis…"
                        state.friends.isEmpty() -> "Aucun ami disponible"
                        else -> "Aucun ami correspondant"
                    },
                )
            },
            enabled = false,
            onClick = {},
        )
    } else {
        state.mentionSuggestions.forEach { friend ->
            DropdownMenuItem(
                text = {
                    Text("@${friend.displayName.ifBlank { "Sans nom" }}")
                },
                onClick = { onSelect(friend) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsBottomSheet(
    flowerServerId: String,
    onDismiss: () -> Unit,
    onOpenProfile: (String) -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        FlowerCommentsPanel(
            flowerServerId = flowerServerId,
            onOpenProfile = { userId ->
                onDismiss()
                onOpenProfile(userId)
            },
            modifier = Modifier
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        )
    }
}

/**
 * Panneau de commentaires réutilisable dans une feuille modale ou directement
 * dans le tiroir inférieur de la visionneuse plein écran.
 */
@Composable
fun FlowerCommentsPanel(
    flowerServerId: String,
    modifier: Modifier = Modifier,
    onOpenProfile: (String) -> Unit = {},
) {
    val commentsVm: CommentsViewModel = viewModel(
        key = "comments-$flowerServerId",
        factory = CommentsViewModel.factory(LocalContext.current),
    )
    LaunchedEffect(flowerServerId) {
        commentsVm.bind(flowerServerId)
    }
    CommentsSection(
        viewModel = commentsVm,
        scrollComments = true,
        onOpenProfile = onOpenProfile,
        modifier = modifier,
    )
}

@Composable
private fun CommentList(
    state: CommentsUiState,
    viewModel: CommentsViewModel,
    onOpenProfile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val friendIds = remember(state.friends) { state.friends.mapTo(mutableSetOf()) { it.id } }
    val commentsById = remember(state.comments) { state.comments.associateBy { it.id } }
    val selfId = viewModel.currentUserId()
    var reportTarget by remember { mutableStateOf<FlowerCommentDto?>(null) }
    var blockTarget by remember { mutableStateOf<FlowerCommentDto?>(null) }

    reportTarget?.let { target ->
        ReportDialog(
            targetType = "comment",
            targetLabel = "ce commentaire",
            targetUserId = target.authoredBy,
            flowerId = target.flowerId,
            commentId = target.id,
            onDismiss = { reportTarget = null },
            onReported = { alsoBlocked ->
                reportTarget = null
                if (alsoBlocked) {
                    viewModel.removeCommentsByAuthorLocally(target.authoredBy)
                }
            },
        )
    }

    blockTarget?.let { target ->
        val name = target.authorName.ifBlank { "cet utilisateur" }
        AlertDialog(
            onDismissRequest = { blockTarget = null },
            title = { Text("Bloquer $name ?") },
            text = {
                Text("Vous ne verrez plus ses publications ni ses commentaires.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        blockTarget = null
                        viewModel.blockAuthor(target.authoredBy)
                    },
                ) { Text("Bloquer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { blockTarget = null }) { Text("Annuler") }
            },
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (state.comments.isEmpty() && !state.loading) {
            Text(
                text = "Aucun commentaire. Lancez la discussion !",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.comments.forEach { comment ->
            val isOtherUser = comment.authoredBy != selfId
            CommentCard(
                comment = comment,
                deleting = state.deletingId == comment.id,
                editing = state.editingId == comment.id,
                editDraft = state.editDraft,
                editSubmitting = state.editSubmitting,
                canModerate = isOtherUser,
                onDelete = { viewModel.delete(comment) },
                onStartEdit = { viewModel.startEdit(comment) },
                onEditDraftChange = viewModel::updateEditDraft,
                onSubmitEdit = { viewModel.submitEdit() },
                onCancelEdit = { viewModel.cancelEdit() },
                onReply = { viewModel.startReply(comment) },
                onReport = { reportTarget = comment },
                onBlockAuthor = { blockTarget = comment },
                friendIds = friendIds,
                replyToAuthorId = comment.replyToId
                    ?.let(commentsById::get)
                    ?.authoredBy,
                onOpenProfile = onOpenProfile,
            )
        }
    }
}

@Composable
fun CommentsLockedNotice(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Commentaires",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = "Synchronisez cette fleur pour lancer la discussion : " +
                "connectez-vous et activez la synchronisation dans les réglages.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CommentCard(
    comment: FlowerCommentDto,
    deleting: Boolean,
    editing: Boolean,
    editDraft: String,
    editSubmitting: Boolean,
    canModerate: Boolean,
    onDelete: () -> Unit,
    onStartEdit: () -> Unit,
    onEditDraftChange: (String) -> Unit,
    onSubmitEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onReply: () -> Unit,
    onReport: () -> Unit,
    onBlockAuthor: () -> Unit,
    friendIds: Set<String>,
    replyToAuthorId: String?,
    onOpenProfile: (String) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            if (comment.replyToId != null) {
                CommentQuote(
                    authorName = comment.replyToAuthorName,
                    authorId = replyToAuthorId,
                    body = comment.replyToBody,
                    friendIds = friendIds,
                    onOpenProfile = onOpenProfile,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val authorProfileId = profileIdIfFriend(comment.authoredBy, friendIds)
                Text(
                    text = comment.authorName.ifBlank { "Quelqu'un" },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (authorProfileId != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                        .then(
                            if (authorProfileId != null) {
                                Modifier.clickable { onOpenProfile(authorProfileId) }
                            } else {
                                Modifier
                            },
                        ),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = relativeTime(comment.createdAt) +
                            if (comment.editedAt != null) " · modifié" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    if ((comment.canEdit || comment.canDelete || canModerate) && !editing) {
                        CommentActionsMenu(
                            canEdit = comment.canEdit,
                            canDelete = comment.canDelete,
                            canModerate = canModerate,
                            deleting = deleting,
                            onEdit = onStartEdit,
                            onDelete = onDelete,
                            onReport = onReport,
                            onBlockAuthor = onBlockAuthor,
                        )
                    }
                }
            }
            if (editing) {
                OutlinedTextField(
                    value = editDraft,
                    onValueChange = onEditDraftChange,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !editSubmitting,
                    maxLines = 4,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onCancelEdit, enabled = !editSubmitting) {
                        Text("Annuler")
                    }
                    TextButton(
                        onClick = onSubmitEdit,
                        enabled = editDraft.isNotBlank() && !editSubmitting,
                    ) {
                        Text("Enregistrer")
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    CommentBody(
                        comment = comment,
                        friendIds = friendIds,
                        onOpenProfile = onOpenProfile,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onReply,
                        modifier = Modifier.height(40.dp),
                    ) {
                        Text("Répondre")
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentQuote(
    authorName: String?,
    authorId: String?,
    body: String?,
    friendIds: Set<String>,
    onOpenProfile: (String) -> Unit,
) {
    val authorProfileId = profileIdIfFriend(authorId, friendIds)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "↩ ${authorName?.ifBlank { "Quelqu'un" } ?: "Quelqu'un"}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = if (authorProfileId != null) {
                Modifier.clickable { onOpenProfile(authorProfileId) }
            } else {
                Modifier
            },
        )
        if (!body.isNullOrBlank()) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ReplyBanner(target: FlowerCommentDto, onCancel: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "En réponse à ${target.authorName.ifBlank { "Quelqu'un" }}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onCancel) {
            Text("Annuler")
        }
    }
}

@Composable
private fun CommentActionsMenu(
    canEdit: Boolean,
    canDelete: Boolean,
    canModerate: Boolean,
    deleting: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit,
    onBlockAuthor: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(
        onClick = { expanded = true },
        enabled = !deleting,
        modifier = Modifier.size(40.dp),
    ) {
        BotanicalIcon(
            iconRes = R.drawable.ic_more_botanical,
            contentDescription = "Actions du commentaire",
            size = 22.dp,
        )
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        if (canEdit) {
            DropdownMenuItem(
                text = { Text("Éditer") },
                onClick = {
                    expanded = false
                    onEdit()
                },
            )
        }
        if (canDelete) {
            DropdownMenuItem(
                text = { Text("Supprimer") },
                onClick = {
                    expanded = false
                    onDelete()
                },
            )
        }
        if (canModerate) {
            DropdownMenuItem(
                text = { Text("Signaler ce commentaire") },
                onClick = {
                    expanded = false
                    onReport()
                },
            )
            DropdownMenuItem(
                text = { Text("Bloquer l'utilisateur", color = MaterialTheme.colorScheme.error) },
                onClick = {
                    expanded = false
                    onBlockAuthor()
                },
            )
        }
    }
}

@Composable
private fun CommentBody(
    comment: FlowerCommentDto,
    friendIds: Set<String>,
    onOpenProfile: (String) -> Unit,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val mentionColor = MaterialTheme.colorScheme.primary
    val body = remember(comment.body, comment.mentions, friendIds, mentionColor, onOpenProfile) {
        commentBodyAnnotated(
            comment = comment,
            friendIds = friendIds,
            mentionColor = mentionColor,
            onOpenProfile = onOpenProfile,
        )
    }
    Text(
        text = body,
        style = style.copy(color = MaterialTheme.colorScheme.onSurface),
        modifier = modifier,
    )
}

internal fun profileIdIfFriend(userId: String?, friendIds: Set<String>): String? =
    userId?.takeIf(friendIds::contains)

private const val MENTION_PROFILE_TAG = "friend-profile"

internal fun commentBodyAnnotated(
    comment: FlowerCommentDto,
    friendIds: Set<String>,
    mentionColor: Color,
    onOpenProfile: ((String) -> Unit)? = null,
): AnnotatedString {
    val nameById = comment.mentions.associate { it.userId to it.displayName }
    return buildAnnotatedString {
        for (segment in MentionText.segments(comment.body, nameById)) {
            when (segment) {
                is MentionText.Segment.Literal -> append(segment.text)
                is MentionText.Segment.Mention -> {
                    val start = length
                    val mentionStyle =
                        SpanStyle(color = mentionColor, fontWeight = FontWeight.Medium)
                    if (segment.userId in friendIds && onOpenProfile != null) {
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = MENTION_PROFILE_TAG,
                                styles = null,
                                linkInteractionListener = {
                                    onOpenProfile(segment.userId)
                                },
                            ),
                        ) {
                            withStyle(mentionStyle) {
                                append(segment.display)
                            }
                        }
                    } else {
                        withStyle(mentionStyle) {
                            append(segment.display)
                        }
                    }
                    if (segment.userId in friendIds) {
                        addStringAnnotation(
                            tag = MENTION_PROFILE_TAG,
                            annotation = segment.userId,
                            start = start,
                            end = length,
                        )
                    }
                }
            }
        }
    }
}

internal fun mentionedFriendAt(body: AnnotatedString, offset: Int): String? =
    body.getStringAnnotations(
        tag = MENTION_PROFILE_TAG,
        start = offset,
        end = offset,
    ).firstOrNull()?.item

private class MentionVisualTransformation(
    private val nameById: Map<String, String>,
    private val mentionColor: Color,
) : VisualTransformation {

    private data class Seg(
        val rawStart: Int,
        val rawEnd: Int,
        val transStart: Int,
        val transEnd: Int,
        val isMention: Boolean,
    )

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val segs = mutableListOf<Seg>()
        val annotated = buildAnnotatedString {
            var index = 0
            for (match in MentionText.MENTION_REGEX.findAll(raw)) {
                if (match.range.first > index) {
                    val start = length
                    append(raw.substring(index, match.range.first))
                    segs.add(Seg(index, match.range.first, start, length, false))
                }
                val name = nameById[match.groupValues[1]].orEmpty().ifBlank { "quelqu'un" }
                val start = length
                withStyle(SpanStyle(color = mentionColor, fontWeight = FontWeight.Medium)) {
                    append("@$name")
                }
                segs.add(Seg(match.range.first, match.range.last + 1, start, length, true))
                index = match.range.last + 1
            }
            if (index < raw.length) {
                val start = length
                append(raw.substring(index))
                segs.add(Seg(index, raw.length, start, length, false))
            }
        }

        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                for (seg in segs) {
                    if (offset in seg.rawStart..seg.rawEnd) {
                        return if (seg.isMention) {
                            if (offset <= seg.rawStart) seg.transStart else seg.transEnd
                        } else {
                            seg.transStart + (offset - seg.rawStart)
                        }
                    }
                }
                return annotated.length
            }

            override fun transformedToOriginal(offset: Int): Int {
                for (seg in segs) {
                    if (offset in seg.transStart..seg.transEnd) {
                        return if (seg.isMention) {
                            if (offset <= seg.transStart) seg.rawStart else seg.rawEnd
                        } else {
                            seg.rawStart + (offset - seg.transStart)
                        }
                    }
                }
                return raw.length
            }
        }
        return TransformedText(annotated, mapping)
    }
}

private fun relativeTime(iso: String): String {
    val instant = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
    val now = Instant.now()
    val minutes = ChronoUnit.MINUTES.between(instant, now)
    return when {
        minutes < 1 -> "à l'instant"
        minutes < 60 -> "il y a $minutes min"
        minutes < 60 * 24 -> "il y a ${minutes / 60} h"
        else -> "il y a ${minutes / (60 * 24)} j"
    }
}
