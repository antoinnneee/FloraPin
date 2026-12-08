package com.florapin.app.friends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.florapin.app.moderation.ReportDialog
import com.florapin.app.network.dto.FlowerDto
import com.florapin.app.network.dto.FriendProfileDto
import com.florapin.app.network.dto.previewPhotoUrls
import com.florapin.app.ui.components.EmojiIcon
import com.florapin.app.ui.components.EmptyState
import com.florapin.app.ui.components.FloraAvatar
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendProfileScreen(
    userId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FriendProfileViewModel = viewModel(
        factory = FriendProfileViewModel.factory(
            androidx.compose.ui.platform.LocalContext.current,
            userId,
        ),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val profile = state.profile
    var menuExpanded by remember { mutableStateOf(false) }
    var showBlockConfirm by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }

    if (showReportDialog) {
        ReportDialog(
            targetType = "user",
            targetLabel = profile?.displayName?.ifBlank { "cet utilisateur" } ?: "cet utilisateur",
            targetUserId = userId,
            onDismiss = { showReportDialog = false },
            onReported = { alsoBlocked ->
                showReportDialog = false
                if (alsoBlocked) {
                    FriendshipEvents.notifyChanged()
                    onBack()
                }
            },
        )
    }

    if (showBlockConfirm) {
        val name = profile?.displayName?.ifBlank { "cet utilisateur" } ?: "cet utilisateur"
        AlertDialog(
            onDismissRequest = { if (!state.blocking) showBlockConfirm = false },
            title = { Text("Bloquer $name ?") },
            text = {
                Text("Vous ne verrez plus ses publications ni ses commentaires, et vos partages mutuels seront révoqués.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBlockConfirm = false
                        viewModel.blockUser(onBack)
                    },
                    enabled = !state.blocking,
                ) {
                    Text("Bloquer", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showBlockConfirm = false },
                    enabled = !state.blocking,
                ) { Text("Annuler") }
            },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(profile?.displayName?.ifBlank { "Profil" } ?: "Profil") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        EmojiIcon("←", contentDescription = "Retour")
                    }
                },
                actions = {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Modération")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Signaler") },
                            onClick = {
                                menuExpanded = false
                                showReportDialog = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Bloquer", color = MaterialTheme.colorScheme.error) },
                            onClick = {
                                menuExpanded = false
                                showBlockConfirm = true
                            },
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        when {
            state.loading -> Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            profile == null -> Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                EmptyState(
                    title = "Profil indisponible",
                    message = state.error ?: "Impossible de charger ce profil pour l'instant.",
                )
            }

            else -> FriendProfileContent(
                profile = profile,
                modifier = Modifier.fillMaxSize().padding(innerPadding),
            )
        }
    }
}

@Composable
private fun FriendProfileContent(
    profile: FriendProfileDto,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            ProfileHeader(profile)
        }
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            StatsRow(profile)
        }
        if (profile.commonSpecies.isNotEmpty()) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                CommonSpeciesSection(profile.commonSpecies)
            }
        }
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Text(
                text = if (profile.sharedFlowers.isEmpty()) {
                    "Fleurs partagées avec moi"
                } else {
                    "Fleurs partagées avec moi (${profile.sharedFlowers.size})"
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (profile.sharedFlowers.isEmpty()) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "${profile.displayName} n'a encore rien partagé avec vous.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(profile.sharedFlowers, key = { it.id }) { flower ->
                FlowerThumbnail(flower)
            }
        }
    }
}

@Composable
private fun ProfileHeader(profile: FriendProfileDto) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FloraAvatar(
                avatarUrl = profile.avatarUrl,
                seed = profile.id,
                contentDescription = "Photo de profil de ${profile.displayName}",
                modifier = Modifier.size(88.dp),
            )
            Text(
                text = profile.displayName.ifBlank { "—" },
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "Amis depuis ${formatMonthYear(profile.friendsSince)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatsRow(profile: FriendProfileDto) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatCard("👥", profile.mutualFriendsCount, "amis en commun", Modifier.weight(1f))
        StatCard("🌸", profile.visibleFlowerCount, "fleurs visibles", Modifier.weight(1f))
        StatCard("🌿", profile.commonSpecies.size, "espèces communes", Modifier.weight(1f))
    }
}

@Composable
private fun StatCard(emoji: String, value: Int, label: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = emoji, style = MaterialTheme.typography.titleLarge)
            Text(text = value.toString(), style = MaterialTheme.typography.titleMedium)
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CommonSpeciesSection(species: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Espèces communes",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            species.forEach { name ->
                AssistChip(onClick = {}, label = { Text("🌿 $name") })
            }
        }
    }
}

@Composable
private fun FlowerThumbnail(flower: FlowerDto) {
    AsyncImage(
        model = flower.previewPhotoUrls().firstOrNull(),
        contentDescription = flower.species ?: "Fleur partagée",
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp)),
    )
}

private fun formatMonthYear(iso: String): String {
    val parsed = runCatching { OffsetDateTime.parse(iso) }.getOrNull()
        ?: return "récemment"
    return parsed.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH))
}
