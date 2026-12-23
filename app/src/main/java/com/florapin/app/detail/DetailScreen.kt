package com.florapin.app.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.florapin.app.R
import com.florapin.app.albums.AddToAlbumSheet
import com.florapin.app.capture.CameraScreen
import com.florapin.app.capture.ExperimentalFeaturesPreferences
import com.florapin.app.data.FlowerEntity
import com.florapin.app.data.PhotoEntity
import com.florapin.app.data.imageModel
import com.florapin.app.data.thumbnailModel
import com.florapin.app.identify.IdentificationRequestViewModel
import com.florapin.app.likes.LikeState
import com.florapin.app.likes.LikeViewModel
import com.florapin.app.likes.LikersBottomSheet
import com.florapin.app.species.LocalSpecies
import com.florapin.app.permission.AppPermission
import com.florapin.app.permission.PermissionsScreen
import com.florapin.app.permission.rememberMultiplePermissionsState
import com.florapin.app.share.ShareFlowerSheet
import com.florapin.app.ui.components.BotanicalIcon
import com.florapin.app.ui.components.FullscreenPhotoViewer
import com.florapin.app.ui.layout.topBarHeight
import com.florapin.app.ui.transition.FloraSharedScope
import com.florapin.app.ui.transition.sharedFlowerImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Détail d'une fleur avec navigation par balayage (TÂCHE 6.10) : un
 * [HorizontalPager] permet de passer d'une fleur à l'autre dans l'ordre de la
 * galerie. Tant que la liste n'est pas chargée (ou si la fleur n'y figure pas),
 * affiche directement la page seule.
 */
@Composable
fun DetailScreen(
    flowerId: Long,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSpecies: (String) -> Unit = {},
    onOpenFlower: (Long) -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
    onDeleted: (Long) -> Unit = { onBack() },
    sharedScope: FloraSharedScope? = null,
    pagerViewModel: DetailPagerViewModel = viewModel(),
) {
    val allFlowers by pagerViewModel.flowers.collectAsStateWithLifecycle()
    val orderedIds by pagerViewModel.orderedIds.collectAsStateWithLifecycle()
    val startIndex = orderedIds.indexOf(flowerId)

    if (startIndex < 0) {
        FlowerDetailPage(
            flowerId = flowerId,
            onBack = onBack,
            onDeleted = onDeleted,
            onOpenSpecies = onOpenSpecies,
            allFlowers = allFlowers,
            onOpenFlower = onOpenFlower,
            onOpenProfile = onOpenProfile,
            sharedScope = sharedScope,
            modifier = modifier,
        )
        return
    }

    val pagerState = rememberPagerState(initialPage = startIndex) { orderedIds.size }
    val coroutineScope = rememberCoroutineScope()
    HorizontalPager(
        state = pagerState,
        modifier = modifier.fillMaxSize(),
        key = { page -> orderedIds[page] },
    ) { page ->
        val id = orderedIds[page]
        FlowerDetailPage(
            flowerId = id,
            onBack = onBack,
            onDeleted = onDeleted,
            onOpenSpecies = onOpenSpecies,
            allFlowers = allFlowers,
            onOpenProfile = onOpenProfile,
            onOpenFlower = { nearbyFlowerId ->
                val targetPage = orderedIds.indexOf(nearbyFlowerId)
                if (targetPage >= 0) {
                    coroutineScope.launch { pagerState.animateScrollToPage(targetPage) }
                } else {
                    onOpenFlower(nearbyFlowerId)
                }
            },
            sharedScope = sharedScope.takeIf { page == startIndex },
        )
    }
}

/**
 * Détail d'une fleur (NODE-10) : photo, coordonnées, mini-carte, notes éditables
 * et suppression. Les ViewModels par fleur sont keyés sur [flowerId] afin que
 * chaque page du pager conserve son état.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlowerDetailPage(
    flowerId: Long,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSpecies: (String) -> Unit = {},
    allFlowers: List<FlowerEntity> = emptyList(),
    onOpenFlower: (Long) -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
    onDeleted: (Long) -> Unit = { onBack() },
    sharedScope: FloraSharedScope? = null,
    viewModel: DetailViewModel = viewModel(key = "detail-$flowerId"),
    photosViewModel: PhotosViewModel = viewModel(key = "photos-$flowerId"),
    speciesPicker: SpeciesPickerViewModel = viewModel(
        key = "species-$flowerId",
        factory = SpeciesPickerViewModel.factory(LocalContext.current),
    ),
    identificationVm: IdentificationRequestViewModel = viewModel(
        key = "identify-$flowerId",
        factory = IdentificationRequestViewModel.factory(LocalContext.current),
    ),
    proposalsVm: ReceivedProposalsViewModel = viewModel(
        key = "proposals-$flowerId",
        factory = ReceivedProposalsViewModel.factory(LocalContext.current),
    ),
    likeVm: LikeViewModel = viewModel(
        key = "like-$flowerId",
        factory = LikeViewModel.factory(LocalContext.current),
    ),
    commentsVm: CommentsViewModel = viewModel(
        key = "comments-$flowerId",
        factory = CommentsViewModel.factory(LocalContext.current),
    ),
) {
    viewModel.setFlowerId(flowerId)
    photosViewModel.setFlowerId(flowerId)
    val flower by viewModel.flower.collectAsStateWithLifecycle()
    val photos by photosViewModel.photos.collectAsStateWithLifecycle()
    val likeState by likeVm.state.collectAsStateWithLifecycle()
    val serverId = flower?.serverId
    LaunchedEffect(serverId) {
        serverId?.let(likeVm::bind)
        serverId?.let(proposalsVm::load)
        serverId?.let(commentsVm::bind)
    }
    var showShare by remember { mutableStateOf(false) }
    var showAddToAlbum by remember { mutableStateOf(false) }
    var showCamera by rememberSaveable(flowerId) { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showLikers by remember { mutableStateOf(false) }

    if (showCamera) {
        val (permissions, requestPermissions) = rememberMultiplePermissionsState(
            permissions = listOf(AppPermission.CAMERA),
        )
        if (permissions.allGranted) {
            CameraScreen(
                onPhotoSaved = { uri ->
                    uri.path?.let(photosViewModel::addPhoto)
                    showCamera = false
                },
                modifier = modifier,
            )
        } else {
            PermissionsScreen(state = permissions, onRequest = requestPermissions, modifier = modifier)
        }
        return
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            DetailTopBar(
                flower = flower,
                onBack = onBack,
                onAddToAlbum = { showAddToAlbum = true },
                onShare = { showShare = true },
                onDelete = { showDeleteConfirm = true },
            )
        },
    ) { innerPadding ->
        val current = flower
        if (current == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text("Chargement…")
            }
        } else {
            DetailContent(
                flower = current,
                photos = photos,
                sharedScope = sharedScope,
                speciesPicker = speciesPicker,
                identificationVm = identificationVm,
                proposalsVm = proposalsVm,
                onSaveNotes = viewModel::saveNotes,
                onSaveLocation = viewModel::saveLocation,
                onSaveClassification = viewModel::saveClassification,
                likeState = likeState,
                onToggleLike = likeVm::toggle,
                onReact = likeVm::react,
                onOpenLikers = { showLikers = true },
                commentsVm = commentsVm,
                onOpenSpecies = onOpenSpecies,
                onOpenProfile = onOpenProfile,
                allFlowers = allFlowers,
                onOpenFlower = onOpenFlower,
                onAddPhoto = { showCamera = true },
                onDeletePhoto = photosViewModel::deletePhoto,
                onDeletePhotoAt = { index, onDone ->
                    photosViewModel.deletePhotoAt(index) { snapshot -> onDone(snapshot) }
                },
                onRestoreDeletedPhoto = photosViewModel::restoreDeleted,
                onMakeCover = photosViewModel::makeCover,
                onMakeCoverAt = photosViewModel::makeCoverAt,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }

    if (showShare && flower != null) {
        ShareFlowerSheet(flowerServerId = flower?.serverId, onDismiss = { showShare = false })
    }
    if (showAddToAlbum && flower != null) {
        AddToAlbumSheet(flowerLocalId = flowerId, onDismiss = { showAddToAlbum = false })
    }
    val likersServerId = flower?.serverId
    if (showLikers && likersServerId != null) {
        LikersBottomSheet(flowerServerId = likersServerId, onDismiss = { showLikers = false })
    }
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.delete_flower_title)) },
            text = { Text(stringResource(R.string.delete_flower_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.delete(onDeleted = onDeleted)
                    },
                ) { Text(stringResource(R.string.delete_flower_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.delete_flower_cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTopBar(
    flower: FlowerEntity?,
    onBack: () -> Unit,
    onAddToAlbum: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    TopAppBar(
        expandedHeight = topBarHeight,
        title = { Text("Détail") },
        navigationIcon = {
            IconButton(onClick = onBack) {
                BotanicalIcon(R.drawable.ic_back_botanical, "Retour")
            }
        },
        actions = {
            if (flower != null) {
                val context = LocalContext.current
                IconButton(onClick = onAddToAlbum) {
                    BotanicalIcon(R.drawable.ic_album_add_botanical, "Ajouter à un album")
                }
                IconButton(onClick = onShare) {
                    BotanicalIcon(R.drawable.ic_share_botanical, "Partager")
                }
                var menuOpen by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        BotanicalIcon(R.drawable.ic_more_botanical, "Plus d'options")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Partager la photo") },
                            leadingIcon = { BotanicalIcon(R.drawable.ic_photo_botanical, null, size = 24.dp) },
                            onClick = { menuOpen = false; shareFlowerPhoto(context, flower) },
                        )
                        DropdownMenuItem(
                            text = { Text("Supprimer") },
                            leadingIcon = { BotanicalIcon(R.drawable.ic_delete_botanical, null, size = 24.dp) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }
        },
    )
}

internal enum class DetailSection {
    OVERVIEW,
    NOTES,
    DISCUSSION,
}

@Composable
private fun DetailContent(
    flower: FlowerEntity,
    photos: List<PhotoEntity>,
    sharedScope: FloraSharedScope? = null,
    speciesPicker: SpeciesPickerViewModel,
    identificationVm: IdentificationRequestViewModel,
    proposalsVm: ReceivedProposalsViewModel,
    onSaveNotes: (String) -> Unit,
    onSaveLocation: (com.florapin.app.location.GeoPoint?) -> Unit,
    onSaveClassification: (String, List<String>, LocalSpecies?) -> Unit,
    likeState: LikeState,
    onToggleLike: () -> Unit,
    onReact: (String) -> Unit,
    onOpenLikers: () -> Unit,
    commentsVm: CommentsViewModel,
    onOpenSpecies: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    allFlowers: List<FlowerEntity>,
    onOpenFlower: (Long) -> Unit,
    onAddPhoto: () -> Unit,
    onDeletePhoto: (PhotoEntity) -> Unit,
    onDeletePhotoAt: (Int, (DeletedPhotoSnapshot) -> Unit) -> Unit,
    onRestoreDeletedPhoto: (DeletedPhotoSnapshot) -> Unit,
    onMakeCover: (PhotoEntity) -> Unit,
    onMakeCoverAt: (Int) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val viewerModels = remember(flower.imagePath, flower.remoteImageUrl, photos) {
        listOf(flower.imageModel()) + photos.map { it.imageModel() }
    }
    val viewerThumbModels = remember(flower.imagePath, flower.remoteThumbnailUrl, flower.remoteImageUrl, photos) {
        listOf(flower.thumbnailModel()) + photos.map { it.thumbnailModel() }
    }
    var lastDeletedPhoto by remember(flower.id) { mutableStateOf<DeletedPhotoSnapshot?>(null) }
    val app = LocalContext.current.applicationContext
    val experimentalPrefs = remember(app) { ExperimentalFeaturesPreferences(app) }
    val photoEnhancementEnabled by experimentalPrefs.photoEnhancementFlow()
        .collectAsStateWithLifecycle(initialValue = experimentalPrefs.isPhotoEnhancementEnabled())
    val photoEditor = viewModel<PhotoEditorViewModel>(key = "enhance-${flower.id}") {
        PhotoEditorViewModel(GalleryPhotoEnhancement(app))
    }
    var selectedSection by remember(flower.id) { mutableStateOf(DetailSection.OVERVIEW) }
    var showSpeciesEditor by remember(flower.id) { mutableStateOf(false) }
    var showLocationEditor by remember(flower.id) { mutableStateOf(false) }
    var showPhotoManager by remember(flower.id) { mutableStateOf(false) }
    val commentsState by commentsVm.state.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        DetailPhotoMosaic(
            models = viewerModels,
            onOpen = { index -> photoEditor.viewerStart = index },
            onAddPhoto = onAddPhoto,
            mainModifier = Modifier.sharedFlowerImage(sharedScope, flower.id),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )

        DetailIdentity(
            flower = flower,
            identificationVm = identificationVm,
            likeState = likeState,
            onToggleLike = onToggleLike,
            onReact = onReact,
            onOpenLikers = onOpenLikers,
            onEditSpecies = { showSpeciesEditor = true },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )

        DetailSectionTabs(
            selected = selectedSection,
            commentCount = commentsState.comments.size,
            onSelect = { selectedSection = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )

        when (selectedSection) {
            DetailSection.OVERVIEW -> ObservationOverview(
                flower = flower,
                photoCount = viewerModels.size,
                allFlowers = allFlowers,
                onOpenFlower = onOpenFlower,
                onOpenSpecies = onOpenSpecies,
                onManagePhotos = { showPhotoManager = true },
                proposalsVm = proposalsVm,
                onSaveClassification = onSaveClassification,
                onEditLocation = if (flower.sharedAlbumCopy) null else ({ showLocationEditor = true }),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
            DetailSection.NOTES -> ObservationNotes(
                flowerId = flower.id,
                storedNotes = flower.notes,
                onSaveNotes = onSaveNotes,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
            DetailSection.DISCUSSION -> {
                if (flower.serverId != null) {
                    CommentsSection(
                        viewModel = commentsVm,
                        onOpenProfile = onOpenProfile,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                } else {
                    CommentsLockedNotice(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                }
            }
        }
    }

    if (showSpeciesEditor) {
        SpeciesEditorDialog(
            flower = flower,
            speciesPicker = speciesPicker,
            onSave = { species, selected -> onSaveClassification(species, flower.tags, selected) },
            onDismiss = { showSpeciesEditor = false },
        )
    }

    if (showLocationEditor) {
        LocationEditorDialog(
            flower = flower,
            onSave = onSaveLocation,
            onDismiss = { showLocationEditor = false },
        )
    }

    if (showPhotoManager) {
        PhotoManagementDialog(
            photos = photos,
            onAddPhoto = { showPhotoManager = false; onAddPhoto() },
            onDeletePhoto = onDeletePhoto,
            onMakeCover = onMakeCover,
            onOpenPhoto = { index -> showPhotoManager = false; photoEditor.viewerStart = index + 1 },
            onDismiss = { showPhotoManager = false },
        )
    }

    if (photoEditor.target != null) {
        PhotoEnhancementDialog(photoEditor)
    } else photoEditor.viewerStart?.let { start ->
        val editableOwner = !flower.sharedAlbumCopy
        FullscreenPhotoViewer(
            models = viewerModels,
            thumbnailModels = viewerThumbModels,
            startIndex = start,
            title = flower.species?.takeIf { it.isNotBlank() } ?: "Observation",
            subtitle = formatDetailCaptureDate(flower.createdAt),
            showCoverBadge = true,
            commentCount = if (flower.serverId != null) commentsState.comments.size else null,
            commentsContent = {
                if (flower.serverId != null) {
                    CommentsSection(
                        viewModel = commentsVm,
                        scrollComments = true,
                        onOpenProfile = { userId ->
                            photoEditor.viewerStart = null
                            onOpenProfile(userId)
                        },
                    )
                } else {
                    CommentsLockedNotice()
                }
            },
            detailsContent = {
                ViewerFlowerDetails(
                    species = flower.species,
                    notes = flower.notes,
                    date = formatDetailCaptureDate(flower.createdAt),
                    tags = flower.tags,
                    latitude = flower.latitude,
                    longitude = flower.longitude,
                )
            },
            onDismiss = { photoEditor.viewerStart = null },
            onEnhancePhoto = if (!editableOwner || !photoEnhancementEnabled) null else { index ->
                val target = if (index == 0) EditablePhoto(flower.id)
                else photos.getOrNull(index - 1)?.let { EditablePhoto(flower.id, it.id) }
                if (target != null) {
                    photoEditor.viewerStart = index
                    photoEditor.open(target)
                }
            },
            onDeletePhoto = if (!editableOwner) null else { index, onUndoAvailable ->
                onDeletePhotoAt(index) { snapshot ->
                    lastDeletedPhoto = snapshot
                    onUndoAvailable?.invoke()
                }
            },
            canUndoDelete = lastDeletedPhoto != null,
            onUndoDelete = if (!editableOwner) null else {
                {
                    lastDeletedPhoto?.let { snapshot ->
                        onRestoreDeletedPhoto(snapshot)
                        lastDeletedPhoto = null
                    }
                }
            },
            onMakeCoverPhoto = if (!editableOwner) null else onMakeCoverAt,
            canMakeCoverAt = { index ->
                index > 0 && photos.getOrNull(index - 1)?.imagePath?.isNotEmpty() == true
            },
        )
    }
}

internal fun formatDetailCaptureDate(epochMillis: Long): String =
    SimpleDateFormat("d MMM yyyy 'à' HH:mm", Locale.getDefault()).format(Date(epochMillis))

/**
 * Partage externe de la photo de couverture (TÂCHE 6.12) via [FileProvider].
 * Device-first : prévient si le fichier local n'est pas disponible hors ligne.
 */
private fun shareFlowerPhoto(context: Context, flower: FlowerEntity) {
    val path = flower.imagePath
    if (path.isEmpty()) {
        Toast.makeText(context, "Photo non disponible hors-ligne", Toast.LENGTH_SHORT).show()
        return
    }
    val file = File(path)
    if (!file.exists()) {
        Toast.makeText(context, "Photo introuvable", Toast.LENGTH_SHORT).show()
        return
    }
    val uri: Uri = try {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    } catch (_: IllegalArgumentException) {
        Toast.makeText(context, "Partage impossible", Toast.LENGTH_SHORT).show()
        return
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "Partager la photo"))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Aucune application de partage", Toast.LENGTH_SHORT).show()
    }
}
