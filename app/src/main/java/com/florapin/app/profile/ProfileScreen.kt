package com.florapin.app.profile

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.florapin.app.BuildConfig
import com.florapin.app.R
import com.florapin.app.capture.ExperimentalFeaturesPreferences
import com.florapin.app.feed.SocialOverview
import com.florapin.app.share.SharingDefaultsForm
import com.florapin.app.sync.PrefsLastSyncStore
import com.florapin.app.sync.SyncOutcome
import com.florapin.app.sync.SyncPreferences
import com.florapin.app.sync.SyncScheduler
import com.florapin.app.sync.SyncStatus
import com.florapin.app.sync.SyncStatusStore
import com.florapin.app.sync.resolveLastSuccessMillis
import com.florapin.app.ui.components.DefaultAvatars
import com.florapin.app.ui.components.FloraAvatar
import com.florapin.app.ui.components.rememberSingleLineKeyboardActions
import com.florapin.app.ui.components.singleLineKeyboardOptions
import com.florapin.app.ui.layout.bottomBarScrollClearance
import com.florapin.app.ui.layout.topBarHeight
import com.florapin.app.util.formatCaptureDate

private enum class ProfileSection { ACCOUNT, BADGES, SETTINGS }

/**
 * Écran Profil (NODE-97) : nom + email de l'utilisateur courant et bouton de
 * déconnexion (déplacé depuis l'écran Amis). Le nom s'affiche immédiatement
 * depuis le stockage local, l'email est complété via le réseau.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    onLogout: () -> Unit,
    onAccountDeleted: () -> Unit,
    onOpenFlower: (Long) -> Unit = {},
    social: SocialOverview,
    onOpenFriends: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ProfileViewModel = viewModel(
        factory = ProfileViewModel.factory(androidx.compose.ui.platform.LocalContext.current),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var showNameDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }

    if (showLogoutDialog) {
        LogoutConfirmationDialog(
            onConfirm = {
                showLogoutDialog = false
                onLogout()
            },
            onDismiss = { showLogoutDialog = false },
        )
    }

    if (showNameDialog) {
        EditDisplayNameDialog(
            currentName = state.displayName,
            saving = state.nameSaving,
            error = state.nameError,
            onConfirm = { newName ->
                viewModel.updateDisplayName(newName) {
                    showNameDialog = false
                }
            },
            onDismiss = {
                showNameDialog = false
                viewModel.clearNameFeedback()
            },
        )
    }

    if (showPasswordDialog) {
        ChangePasswordDialog(
            saving = state.passwordSaving,
            error = state.passwordError,
            onConfirm = { oldPassword, newPassword ->
                viewModel.changePassword(oldPassword, newPassword) {
                    showPasswordDialog = false
                }
            },
            onDismiss = {
                showPasswordDialog = false
                viewModel.clearPasswordFeedback()
            },
        )
    }

    if (showDeleteDialog) {
        DeleteAccountDialog(
            deleting = state.deleting,
            error = state.deleteError,
            onConfirm = { password ->
                viewModel.deleteAccount(password) {
                    showDeleteDialog = false
                    onAccountDeleted()
                }
            },
            onDismiss = { showDeleteDialog = false },
        )
    }

    var section by rememberSaveable { mutableStateOf(ProfileSection.ACCOUNT) }
    val back = { section = ProfileSection.ACCOUNT }
    BackHandler(enabled = section != ProfileSection.ACCOUNT, onBack = back)
    Scaffold(
        modifier = modifier,
        topBar = {
            if (section == ProfileSection.ACCOUNT) {
                ProfileTopBar(onSettings = { section = ProfileSection.SETTINGS })
            } else {
                TopAppBar(
                    expandedHeight = topBarHeight,
                    title = { Text(if (section == ProfileSection.BADGES) "Mes badges" else "Configuration") },
                    navigationIcon = {
                        IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") }
                    },
                )
            }
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (section) {
                ProfileSection.ACCOUNT -> ProfileTab(
                    social = social,
                    onOpenFriends = onOpenFriends,
                    state = state,
                    onPickAvatar = viewModel::uploadAvatar,
                    onPickDefaultAvatar = viewModel::uploadDefaultAvatar,
                    onEditName = { showNameDialog = true },
                    onVerify = viewModel::requestEmailVerification,
                    onChangeEmail = viewModel::changeEmail,
                    onOpenBadges = { section = ProfileSection.BADGES },
                    onOpenFlower = onOpenFlower,
                )

                ProfileSection.BADGES -> BadgesTab()

                ProfileSection.SETTINGS -> ConfigurationTab(
                    state = state,
                    onExport = viewModel::exportBackup,
                    onImport = viewModel::importBackup,
                    onSendDiagnostics = viewModel::sendDiagnostics,
                    onChangePassword = { showPasswordDialog = true },
                    onLogout = { showLogoutDialog = true },
                    onDeleteAccount = { showDeleteDialog = true },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileTopBar(onSettings: () -> Unit = {}) {
    val context = LocalContext.current
    val subject = stringResource(R.string.feedback_subject, BuildConfig.VERSION_NAME)
    var showContact by rememberSaveable { mutableStateOf(false) }

    TopAppBar(
        expandedHeight = topBarHeight,
        title = { Text("Profil", color = MaterialTheme.colorScheme.primary) },
        actions = {
            TextButton(
                onClick = {
                    val uri = "mailto:${BuildConfig.SUPPORT_EMAIL}?subject=${Uri.encode(subject)}".toUri()
                    try {
                        context.startActivity(Intent(Intent.ACTION_SENDTO, uri))
                    } catch (_: ActivityNotFoundException) {
                        showContact = true
                    }
                },
            ) {
                Text(stringResource(R.string.feedback_action))
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Outlined.Settings, "Configuration")
            }
        },
    )

    if (showContact) {
        AlertDialog(
            onDismissRequest = { showContact = false },
            title = { Text(stringResource(R.string.feedback_action)) },
            text = { Text(stringResource(R.string.feedback_no_mail, BuildConfig.SUPPORT_EMAIL)) },
            confirmButton = {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText("FloraPin", BuildConfig.SUPPORT_EMAIL))
                    showContact = false
                }) {
                    Text(stringResource(R.string.feedback_copy_address))
                }
            },
            dismissButton = {
                TextButton(onClick = { showContact = false }) {
                    Text(stringResource(R.string.feedback_cancel))
                }
            },
        )
    }
}

/**
 * Onglet ① Profil : avatar, identité, statistiques d'entraide et emplacements
 * et aperçu des dernières fleurs.
 */
@Composable
internal fun ProfileTab(
    social: SocialOverview,
    onOpenFriends: () -> Unit,
    state: ProfileUiState,
    onPickAvatar: (Uri) -> Unit,
    onPickDefaultAvatar: (Int) -> Unit,
    onEditName: () -> Unit,
    onVerify: () -> Unit,
    onChangeEmail: (String) -> Unit,
    onOpenBadges: () -> Unit,
    onOpenFlower: (Long) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = bottomBarScrollClearance + 16.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AvatarPicker(
                avatarUrl = state.avatarUrl,
                seed = state.userId.ifBlank { state.email.ifBlank { state.displayName } },
                uploading = state.avatarUploading,
                onPick = onPickAvatar,
                onPickDefault = onPickDefaultAvatar,
            )
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        state.displayName.ifBlank { "—" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = onEditName) {
                        Icon(Icons.Outlined.Edit, "Modifier le nom", tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        state.email.ifBlank { "Email indisponible" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (state.emailVerified) {
                        Icon(Icons.Outlined.Verified, "Email vérifié", Modifier.size(16.dp), MaterialTheme.colorScheme.primary)
                    }
                }
                state.nameMessage?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            }
        }
        state.avatarError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        FriendsShortcut(social, onOpenFriends)

        Text("Mon activité", style = MaterialTheme.typography.titleLarge)
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpenBadges).heightIn(min = 60.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.WorkspacePremium, null, tint = MaterialTheme.colorScheme.primary)
                Text("Mes badges", Modifier.weight(1f))
                state.badgeCount?.let { count ->
                    Text(
                        if (count == 1) "1 débloqué" else "$count débloqués",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
            }
            state.acceptedProposals?.let { count ->
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Eco, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Identifications acceptées", Modifier.weight(1f))
                    Text(count.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (state.recentFlowers.isNotEmpty()) {
            RecentFlowersSection(
                flowers = state.recentFlowers,
                onOpenFlower = onOpenFlower,
            )
        }

        if (!state.emailVerified && state.email.isNotBlank()) {
            EmailVerificationSection(
                currentEmail = state.email,
                sending = state.verificationSending,
                verificationMessage = state.verificationMessage,
                emailSaving = state.emailSaving,
                emailError = state.emailError,
                onVerify = onVerify,
                onChangeEmail = onChangeEmail,
            )
        }

        if (state.loading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        state.error?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Seule l'ouverture de la liste marque les invitations vues. */
@Composable
internal fun FriendsShortcut(social: SocialOverview, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val avatars = social.friends.orEmpty().take(3)
            if (avatars.isEmpty()) {
                Icon(Icons.Outlined.People, null, Modifier.size(36.dp))
            } else {
                Row(
                    Modifier.clearAndSetSemantics {},
                    horizontalArrangement = Arrangement.spacedBy((-10).dp),
                ) {
                    avatars.forEach { friend ->
                        FloraAvatar(friend.avatarUrl, friend.id, null, Modifier.size(36.dp))
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Mes amis", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    social.friends?.let { Text(it.size.toString(), style = MaterialTheme.typography.bodyMedium) }
                }
                val count = social.invitations
                Text(
                    when (count) {
                        0 -> "Voir et inviter"
                        1 -> "1 invitation en attente"
                        else -> "$count invitations en attente"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun RecentFlowersSection(
    flowers: List<RecentFlower>,
    onOpenFlower: (Long) -> Unit,
) {
    Text("Dernières fleurs", style = MaterialTheme.typography.titleLarge)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val size = ((maxWidth - 16.dp) / 3).coerceAtMost(144.dp)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(flowers, key = { it.id }) { flower ->
                AsyncImage(
                    model = flower.thumbnailModel,
                    contentDescription = flower.label ?: "Fleur",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(size)
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onOpenFlower(flower.id) },
                )
            }
        }
    }
}

/** Avatar courant et choix entre compagnons FloraPin ou galerie du téléphone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AvatarPicker(
    avatarUrl: String?,
    seed: String,
    uploading: Boolean,
    onPick: (Uri) -> Unit,
    onPickDefault: (Int) -> Unit,
) {
    var showChoices by remember { mutableStateOf(false) }
    val choicesSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(onPick) }

    Box(
        modifier = Modifier
            .size(84.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = !uploading, onClickLabel = "Modifier la photo") {
                showChoices = true
            },
        contentAlignment = Alignment.Center,
    ) {
        FloraAvatar(
            avatarUrl = avatarUrl,
            seed = seed,
            contentDescription = "Photo de profil",
            modifier = Modifier.fillMaxSize(),
        )
        if (uploading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }

    if (showChoices) {
        ModalBottomSheet(
            onDismissRequest = { showChoices = false },
            sheetState = choicesSheetState,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Choisir une image de profil",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = "Compagnons FloraPin",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.fillMaxWidth().height(208.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    gridItems(DefaultAvatars.all, key = { it.id }) { avatar ->
                        Image(
                            painter = painterResource(avatar.resourceId),
                            contentDescription = avatar.label,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .clickable {
                                    showChoices = false
                                    onPickDefault(avatar.resourceId)
                                },
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        showChoices = false
                        launcher.launch(
                            PickVisualMediaRequest(
                                ActivityResultContracts.PickVisualMedia.ImageOnly,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Choisir une photo du téléphone")
                }
                Text(
                    text = "Sans choix, un compagnon vous est attribué automatiquement.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }
    }
}

/**
 * Onglet ③ Configuration (TÂCHE 5.1) : regroupe les réglages du compte
 * préexistants — synchronisation, sauvegarde locale, sécurité, déconnexion,
 * confidentialité et zone de danger.
 */
@Composable
private fun ConfigurationTab(
    state: ProfileUiState,
    onExport: (Uri) -> Unit,
    onImport: (Uri) -> Unit,
    onSendDiagnostics: (String) -> Unit,
    onChangePassword: () -> Unit,
    onLogout: () -> Unit,
    onDeleteAccount: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = bottomBarScrollClearance + 16.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SyncSettingsSection()

        DefaultSharingSection()

        ExperimentalFeaturesSection()

        LocalBackupSection(
            running = state.backupRunning,
            message = state.backupMessage,
            onExport = onExport,
            onImport = onImport,
        )

        DiagnosticsSection(
            sending = state.diagnosticsSending,
            message = state.diagnosticsMessage,
            failed = state.diagnosticsFailed,
            onSend = onSendDiagnostics,
        )

        SecuritySection(
            successMessage = state.passwordMessage,
            onChangePassword = onChangePassword,
        )

        Button(
            onClick = onLogout,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) {
            Text("Se déconnecter")
        }

        PrivacyPolicyLink()

        DangerZone(onDeleteAccount = onDeleteAccount)
    }
}

/** Demande confirmation avant de fermer la session courante. */
@Composable
private fun LogoutConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Se déconnecter ?") },
        text = {
            Text(
                "Vous devrez vous reconnecter pour accéder à vos données synchronisées.",
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text("Se déconnecter")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annuler")
            }
        },
    )
}

/** Envoi volontaire d'un rapport borné pour faciliter le diagnostic à distance. */
@Composable
private fun DiagnosticsSection(
    sending: Boolean,
    message: String?,
    failed: Boolean,
    onSend: (String) -> Unit,
) {
    var userMessage by rememberSaveable { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Assistance", style = MaterialTheme.typography.titleSmall)
            Text(
                "Envoyez la version de l'app, l'état de synchronisation et les " +
                    "avertissements récents de FloraPin pour nous aider à diagnostiquer un problème.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = userMessage,
                onValueChange = { if (it.length <= MAX_DIAGNOSTICS_MESSAGE_CHARS) userMessage = it },
                label = { Text("Votre message (facultatif)") },
                placeholder = { Text("Décrivez le problème rencontré…") },
                supportingText = {
                    Text("${userMessage.length} / $MAX_DIAGNOSTICS_MESSAGE_CHARS")
                },
                minLines = 3,
                maxLines = 5,
                enabled = !sending,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { onSend(userMessage) },
                enabled = !sending,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (sending) "Envoi en cours…" else "Envoyer les journaux")
            }
            message?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        }
    }
}

private const val MAX_DIAGNOSTICS_MESSAGE_CHARS = 2_000

/**
 * Section de vérification d'email (NODE-117), affichée tant que l'adresse n'est
 * pas vérifiée : bouton d'envoi du lien + champ pour corriger/changer l'adresse
 * avant de la vérifier.
 */
@Composable
private fun EmailVerificationSection(
    currentEmail: String,
    @Suppress("UNUSED_PARAMETER") sending: Boolean,
    verificationMessage: String?,
    emailSaving: Boolean,
    emailError: String?,
    @Suppress("UNUSED_PARAMETER") onVerify: () -> Unit,
    onChangeEmail: (String) -> Unit,
) {
    var email by remember(currentEmail) { mutableStateOf(currentEmail) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Adresse email", style = MaterialTheme.typography.titleSmall)
            Text(
                "Modifiez votre adresse email si besoin (elle sert pour la connexion et la récupération du compte).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                keyboardOptions = singleLineKeyboardOptions(KeyboardType.Email),
                keyboardActions = rememberSingleLineKeyboardActions(),
                enabled = !emailSaving,
                modifier = Modifier.fillMaxWidth(),
            )
            emailError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(
                onClick = { onChangeEmail(email.trim()) },
                enabled = email.trim() != currentEmail && email.isNotBlank() && !emailSaving,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Enregistrer la nouvelle adresse")
            }

            verificationMessage?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/**
 * Réglages de partage par défaut (par appareil) : ils préremplissent la feuille
 * de partage d'une fleur. Renseignés à la première ouverture de l'app, modifiables
 * ici à tout moment.
 */
@Composable
private fun DefaultSharingSection() {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Partage par défaut",
                style = MaterialTheme.typography.titleSmall,
            )
            SharingDefaultsForm()
        }
    }
}

/**
 * Réglages locaux des fonctionnalités expérimentales (par appareil).
 */
@Composable
internal fun ExperimentalFeaturesSection() {
    val context = LocalContext.current
    val prefs = remember(context) { ExperimentalFeaturesPreferences(context) }
    val enabled by prefs.photoEnhancementFlow()
        .collectAsStateWithLifecycle(initialValue = prefs.isPhotoEnhancementEnabled())

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.experimental_features_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = enabled,
                        role = Role.Checkbox,
                        onValueChange = { prefs.setPhotoEnhancementEnabled(it) },
                    ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = enabled,
                    onCheckedChange = null,
                )
                Text(
                    text = stringResource(R.string.experimental_photo_enhance_label),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                text = stringResource(R.string.experimental_photo_enhance_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Réglage « Synchronisation cloud » (par appareil). Un bouton « Tout
 * synchroniser » force une passe immédiate (même si l'automatique est
 * désactivée) ; une case « Synchroniser automatiquement » planifie la sync en
 * arrière-plan (périodique + au retour réseau + après chaque modification) et,
 * une fois décochée, l'annule (les photos restent alors sur l'appareil).
 */
@Composable
private fun SyncSettingsSection() {
    val context = LocalContext.current
    val prefs = remember(context) { SyncPreferences(context) }
    var autoEnabled by remember { mutableStateOf(prefs.isEnabled()) }
    var syncRequested by remember { mutableStateOf(false) }

    // État de la dernière passe de synchro (TÂCHE 6.14) : en cours / réussie /
    // échouée, réémis en direct par le worker. L'horodatage de la dernière synchro
    // réussie vient de SyncStatusStore (écrit uniquement après succès complet),
    // avec repli compat sur le curseur `last_sync_at` hors échec/en cours.
    val statusStore = remember(context) { SyncStatusStore(context) }
    val statusFlow = remember(statusStore) { statusStore.flow() }
    val status by statusFlow.collectAsStateWithLifecycle(initialValue = statusStore.read())
    val lastSyncStore = remember(context) { PrefsLastSyncStore(context) }
    val lastSyncLabel = remember(status) {
        resolveLastSuccessMillis(status, lastSyncStore.get())?.let(::formatCaptureDate)
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Synchronisation cloud",
                style = MaterialTheme.typography.titleSmall,
            )

            SyncStatusRow(status = status, lastSyncLabel = lastSyncLabel)

            Button(
                onClick = {
                    SyncScheduler.syncNow(context, force = true)
                    syncRequested = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Tout synchroniser")
            }
            if (syncRequested) {
                Text(
                    text = "Synchronisation lancée.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = autoEnabled,
                    onCheckedChange = { value ->
                        autoEnabled = value
                        prefs.setEnabled(value)
                        if (value) {
                            SyncScheduler.schedulePeriodic(context)
                            SyncScheduler.syncNow(context)
                        } else {
                            SyncScheduler.cancelAll(context)
                        }
                    },
                )
                Text(
                    text = "Synchroniser automatiquement",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                text = "Sans synchronisation automatique, vos photos restent sur cet " +
                    "appareil jusqu'à ce que vous lanciez « Tout synchroniser ». " +
                    "Activez-la pour tout sauvegarder en continu et retrouver votre " +
                    "bibliothèque sur vos autres appareils.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Ligne d'état de la synchronisation (TÂCHE 6.14) : pastille + libellé du dernier
 * résultat du worker (en cours / réussie / échec + message), et horodatage de la
 * dernière synchro réussie ([SyncStatus.lastSuccessAt]). Device-first : à l'état
 * initial (aucune passe encore observée), on n'affiche rien d'alarmant.
 */
@Composable
private fun SyncStatusRow(status: SyncStatus, lastSyncLabel: String?) {
    val (dot, label, color) = when (status.outcome) {
        SyncOutcome.RUNNING -> Triple(
            "🔄",
            "Synchronisation en cours…",
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SyncOutcome.SUCCESS -> Triple(
            "✅",
            lastSyncLabel?.let { "Synchronisé le $it" } ?: "Synchronisé",
            MaterialTheme.colorScheme.primary,
        )
        SyncOutcome.ERROR -> Triple(
            "⚠️",
            "Échec de la synchronisation",
            MaterialTheme.colorScheme.error,
        )
        SyncOutcome.IDLE -> Triple(
            "☁️",
            lastSyncLabel?.let { "Dernière synchro le $it" } ?: "Jamais synchronisé",
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = dot, style = MaterialTheme.typography.bodyMedium)
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = color)
        }
        // Détail de l'erreur (message du worker), quand disponible.
        if (status.outcome == SyncOutcome.ERROR) {
            status.errorMessage?.takeIf { it.isNotBlank() }?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Sur échec, on rappelle la dernière synchro réussie si connue.
            lastSyncLabel?.let {
                Text(
                    text = "Dernière synchro réussie le $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Section « Sauvegarde locale » (TÂCHE 1.5) : filet de sécurité du mode 100 %
 * local. « Exporter » écrit un ZIP (données + photos) via le sélecteur de
 * documents ; « Importer » restaure une archive (fusion sans écrasement). Aucun
 * réseau requis — device-first.
 */
@Composable
private fun LocalBackupSection(
    running: Boolean,
    message: String?,
    onExport: (Uri) -> Unit,
    onImport: (Uri) -> Unit,
) {
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> uri?.let(onExport) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(onImport) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Sauvegarde locale",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = "Exportez toutes vos fleurs et photos dans un fichier ZIP que " +
                    "vous gardez où vous voulez, puis réimportez-le pour les " +
                    "retrouver. Fonctionne entièrement hors ligne.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { exportLauncher.launch(defaultBackupFileName()) },
                    enabled = !running,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Exporter")
                }
                OutlinedButton(
                    onClick = {
                        importLauncher.launch(
                            arrayOf("application/zip", "application/octet-stream"),
                        )
                    },
                    enabled = !running,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Importer")
                }
            }

            if (running) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
            message?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** Nom de fichier suggéré pour l'export : `florapin-sauvegarde-AAAAMMJJ.zip`. */
private fun defaultBackupFileName(): String {
    val date = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
        .format(java.util.Date())
    return "florapin-sauvegarde-$date.zip"
}

/**
 * Lien vers la politique de confidentialité (exigence Play Store, NODE-119).
 * Ouvre l'URL configurée ([BuildConfig.PRIVACY_POLICY_URL]) dans le navigateur.
 */
@Composable
private fun PrivacyPolicyLink() {
    val context = LocalContext.current
    Column {
        TextButton(
            onClick = {
                val intent = Intent(Intent.ACTION_VIEW, BuildConfig.TERMS_URL.toUri())
                try {
                    context.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "Aucun navigateur disponible.", Toast.LENGTH_SHORT).show()
                }
            },
        ) {
            Text("Conditions d'utilisation")
        }
        TextButton(
            onClick = {
                val intent = Intent(Intent.ACTION_VIEW, BuildConfig.PRIVACY_POLICY_URL.toUri())
                try {
                    context.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "Aucun navigateur disponible.", Toast.LENGTH_SHORT).show()
                }
            },
        ) {
            Text("Politique de confidentialité")
        }
    }
}

/**
 * Section « Sécurité » (TÂCHE 1.6) : accès au changement de mot de passe. Le
 * message de succès s'affiche brièvement sous le bouton après une modification.
 */
@Composable
private fun SecuritySection(
    successMessage: String?,
    onChangePassword: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Sécurité",
                style = MaterialTheme.typography.titleSmall,
            )
            OutlinedButton(
                onClick = onChangePassword,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Changer le mot de passe")
            }
            successMessage?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/**
 * Dialogue de changement de mot de passe (TÂCHE 1.6) : re-saisie de l'ancien mot
 * de passe (vérifié côté serveur) + nouveau mot de passe confirmé localement.
 * [error] affiche un échec (ex. ancien mot de passe incorrect) sans fermer le
 * dialogue.
 */
@Composable
private fun ChangePasswordDialog(
    saving: Boolean,
    error: String?,
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var oldPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }

    val tooShort = newPassword.isNotEmpty() && newPassword.length < 8
    val mismatch = confirmPassword.isNotEmpty() && confirmPassword != newPassword
    val canSubmit = oldPassword.isNotBlank() &&
        newPassword.length >= 8 &&
        confirmPassword == newPassword &&
        !saving

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Changer le mot de passe") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Vos autres appareils seront déconnectés ; celui-ci reste connecté.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = oldPassword,
                    onValueChange = { oldPassword = it },
                    label = { Text("Mot de passe actuel") },
                    singleLine = true,
                    enabled = !saving,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = singleLineKeyboardOptions(KeyboardType.Password),
                    keyboardActions = rememberSingleLineKeyboardActions(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = { Text("Nouveau mot de passe") },
                    singleLine = true,
                    enabled = !saving,
                    isError = tooShort,
                    supportingText = if (tooShort) {
                        { Text("Au moins 8 caractères.") }
                    } else {
                        null
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = singleLineKeyboardOptions(KeyboardType.Password),
                    keyboardActions = rememberSingleLineKeyboardActions(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = { Text("Confirmer le nouveau mot de passe") },
                    singleLine = true,
                    enabled = !saving,
                    isError = mismatch,
                    supportingText = if (mismatch) {
                        { Text("Les mots de passe ne correspondent pas.") }
                    } else {
                        null
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = singleLineKeyboardOptions(KeyboardType.Password),
                    keyboardActions = rememberSingleLineKeyboardActions(),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(oldPassword, newPassword) },
                enabled = canSubmit,
            ) {
                Text("Enregistrer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text("Annuler")
            }
        },
    )
}

/**
 * Dialogue de modification du nom d'affichage (TÂCHE 1.7) : champ pré-rempli
 * avec le nom courant. Mêmes règles qu'à l'inscription (trim + 1..80 caractères,
 * validés côté serveur). [error] affiche un échec sans fermer le dialogue.
 */
@Composable
private fun EditDisplayNameDialog(
    currentName: String,
    saving: Boolean,
    error: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    val trimmed = name.trim()
    val tooLong = trimmed.length > 80
    val canSubmit = trimmed.isNotEmpty() && !tooLong && trimmed != currentName && !saving

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Modifier le nom") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nom affiché") },
                    singleLine = true,
                    keyboardOptions = singleLineKeyboardOptions(),
                    keyboardActions = rememberSingleLineKeyboardActions(),
                    enabled = !saving,
                    isError = tooLong,
                    supportingText = if (tooLong) {
                        { Text("80 caractères maximum.") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed) },
                enabled = canSubmit,
            ) {
                Text("Enregistrer")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text("Annuler")
            }
        },
    )
}

/** Section « zone de danger » regroupant l'effacement définitif du compte. */
@Composable
private fun DangerZone(onDeleteAccount: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Zone de danger",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.error,
        )
        OutlinedButton(
            onClick = onDeleteAccount,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            ),
        ) {
            Text("Supprimer mon compte")
        }
    }
}

/**
 * Dialogue de confirmation d'effacement du compte (NODE-118) : rappel RGPD,
 * re-saisie du mot de passe et bouton destructif. [error] affiche un échec
 * (ex. mot de passe incorrect) sans fermer le dialogue.
 */
@Composable
private fun DeleteAccountDialog(
    deleting: Boolean,
    error: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text("Supprimer mon compte") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Cette action est définitive et efface toutes vos fleurs, " +
                        "photos et partages.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Mot de passe") },
                    singleLine = true,
                    enabled = !deleting,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = singleLineKeyboardOptions(KeyboardType.Password),
                    keyboardActions = rememberSingleLineKeyboardActions(),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(password) },
                enabled = password.isNotBlank() && !deleting,
            ) {
                Text(
                    "Supprimer définitivement",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !deleting) {
                Text("Annuler")
            }
        },
    )
}
