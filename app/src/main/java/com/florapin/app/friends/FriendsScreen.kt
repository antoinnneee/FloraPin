package com.florapin.app.friends

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.florapin.app.network.dto.BlockedUserDto
import com.florapin.app.network.dto.FriendshipDto
import com.florapin.app.ui.components.EmojiIcon
import com.florapin.app.ui.components.FloraAvatar
import com.florapin.app.ui.components.rememberSingleLineKeyboardActions
import com.florapin.app.ui.components.singleLineKeyboardOptions

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenProfile: (String) -> Unit = {},
    viewModel: FriendsViewModel = viewModel(
        factory = FriendsViewModel.factory(androidx.compose.ui.platform.LocalContext.current),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var invitee by remember { mutableStateOf("") }
    var showQrSheet by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var friendToRemove by remember { mutableStateOf<FriendshipDto?>(null) }

    if (scanning) {
        QrScanScreen(
            onScanned = { payload ->
                viewModel.addByScan(payload)
                scanning = false
            },
            onBack = { scanning = false },
            modifier = modifier,
        )
        return
    }

    if (showQrSheet) {
        val selfId = viewModel.selfUserId
        if (selfId != null) {
            QrCodeSheet(
                userId = selfId,
                displayName = viewModel.selfDisplayName,
                onDismiss = { showQrSheet = false },
            )
        } else {
            showQrSheet = false
        }
    }

    friendToRemove?.let { friendship ->
        RemoveFriendDialog(
            friendship = friendship,
            onConfirm = {
                friendToRemove = null
                viewModel.remove(friendship.id)
            },
            onDismiss = { friendToRemove = null },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Amis") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        EmojiIcon("←", contentDescription = "Retour")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                InviteField(
                    value = invitee,
                    onValueChange = { invitee = it },
                    onInvite = {
                        viewModel.invite(invitee)
                        invitee = ""
                    },
                )
            }

            item {
                QrActions(
                    onShowMyQr = { showQrSheet = true },
                    onScan = { scanning = true },
                )
            }

            state.error?.let { error ->
                item {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            section("Demandes reçues", state.incoming) { friendship ->
                FriendRow(
                    friendship = friendship,
                    primaryLabel = "Accepter",
                    onPrimary = { viewModel.accept(friendship.id) },
                    secondaryLabel = "Refuser",
                    onSecondary = { viewModel.remove(friendship.id) },
                )
            }

            section("Demandes envoyées", state.outgoing) { friendship ->
                FriendRow(
                    friendship = friendship,
                    secondaryLabel = "Annuler",
                    onSecondary = { viewModel.remove(friendship.id) },
                )
            }

            section("Mes amis", state.friends) { friendship ->
                FriendRow(
                    friendship = friendship,
                    secondaryLabel = "Retirer",
                    onSecondary = { friendToRemove = friendship },
                    onClick = { onOpenProfile(friendship.user.id) },
                )
            }

            if (state.blocked.isNotEmpty()) {
                item {
                    Text(
                        "Utilisateurs bloqués",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                items(state.blocked, key = { "blocked:${it.userId}" }) { blocked ->
                    BlockedUserRow(
                        user = blocked,
                        onUnblock = { viewModel.unblock(blocked.userId) },
                    )
                }
            }

            if (!state.loading &&
                state.incoming.isEmpty() &&
                state.outgoing.isEmpty() &&
                state.friends.isEmpty()
            ) {
                item {
                    Text(
                        "Aucun ami pour l'instant. Invitez quelqu'un avec son email.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun BlockedUserRow(
    user: BlockedUserDto,
    onUnblock: () -> Unit,
) {
    val label = user.displayName.ifBlank { "Utilisateur FloraPin" }
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FloraAvatar(
                avatarUrl = user.avatarUrl,
                seed = user.userId,
                contentDescription = "Avatar de $label",
                modifier = Modifier.size(40.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = onUnblock) {
                Text("Débloquer")
            }
        }
    }
}

@Composable
private fun RemoveFriendDialog(
    friendship: FriendshipDto,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val friendName = friendship.user.displayName.ifBlank { "cet ami" }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Supprimer $friendName ?") },
        text = {
            Text(
                "Cette personne sera retirée de votre liste d’amis. " +
                    "Voulez-vous vraiment continuer ?",
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Supprimer", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annuler")
            }
        },
    )
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(
    title: String,
    items: List<FriendshipDto>,
    row: @Composable (FriendshipDto) -> Unit,
) {
    if (items.isEmpty()) return
    item {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
    items(items, key = { it.id }) { row(it) }
}

@Composable
private fun InviteField(
    value: String,
    onValueChange: (String) -> Unit,
    onInvite: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text("Email de l'utilisateur à inviter") },
            singleLine = true,
            keyboardOptions = singleLineKeyboardOptions(KeyboardType.Email),
            keyboardActions = rememberSingleLineKeyboardActions(),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = onInvite,
            enabled = value.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Inviter")
        }
    }
}

@Composable
private fun QrActions(
    onShowMyQr: () -> Unit,
    onScan: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = onShowMyQr,
            modifier = Modifier.weight(1f),
        ) {
            Text("Mon QR code")
        }
        OutlinedButton(
            onClick = onScan,
            modifier = Modifier.weight(1f),
        ) {
            Text("Scanner un QR")
        }
    }
}

@Composable
private fun FriendRow(
    friendship: FriendshipDto,
    secondaryLabel: String,
    onSecondary: () -> Unit,
    primaryLabel: String? = null,
    onPrimary: () -> Unit = {},
    onClick: (() -> Unit)? = null,
) {
    val cardModifier = if (onClick != null) {
        Modifier.fillMaxWidth().clickable(onClick = onClick)
    } else {
        Modifier.fillMaxWidth()
    }
    Card(modifier = cardModifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val friendName = friendship.user.displayName.ifBlank { "Utilisateur FloraPin" }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FloraAvatar(
                    avatarUrl = friendship.user.avatarUrl,
                    seed = friendship.user.id,
                    contentDescription = "Photo de profil de $friendName",
                    modifier = Modifier.size(48.dp),
                )
                Text(
                    text = friendName,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            if (primaryLabel != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onPrimary,
                        modifier = Modifier.weight(1f),
                    ) { Text(primaryLabel) }
                    OutlinedButton(
                        onClick = onSecondary,
                        modifier = Modifier.weight(1f),
                    ) { Text(secondaryLabel) }
                }
            } else {
                OutlinedButton(
                    onClick = onSecondary,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(secondaryLabel) }
            }
        }
    }
}
