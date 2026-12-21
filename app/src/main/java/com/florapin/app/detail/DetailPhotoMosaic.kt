package com.florapin.app.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.florapin.app.R
import com.florapin.app.data.PhotoEntity
import com.florapin.app.data.thumbnailModel
import com.florapin.app.ui.components.BotanicalIcon

/**
 * Mosaïque des photos d'une fleur (NODE-108) : photo principale + aperçus,
 * tuile d'ajout et compteur de photos masquées.
 */
@Composable
internal fun DetailPhotoMosaic(
    models: List<Any?>,
    onOpen: (Int) -> Unit,
    onAddPhoto: () -> Unit,
    mainModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val hiddenCount = (models.size - 3).coerceAtLeast(0)
    Row(
        modifier = modifier.fillMaxWidth().height(238.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MosaicPhoto(
            model = models.firstOrNull(),
            contentDescription = "Photo principale de la fleur",
            onClick = { onOpen(0) },
            modifier = Modifier.weight(2f).fillMaxHeight().then(mainModifier),
        )
        Column(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val second = models.getOrNull(1)
            if (second != null) {
                MosaicPhoto(
                    model = second,
                    contentDescription = "Deuxième photo de la fleur",
                    onClick = { onOpen(1) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            } else {
                AddPhotoTile(onClick = onAddPhoto, modifier = Modifier.weight(1f).fillMaxWidth())
            }

            val third = models.getOrNull(2)
            when {
                third != null -> MosaicPhoto(
                    model = third,
                    contentDescription = "Troisième photo de la fleur",
                    onClick = { onOpen(2) },
                    overlayLabel = hiddenCount.takeIf { it > 0 }?.let { "+$it" },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                models.size == 2 -> AddPhotoTile(onClick = onAddPhoto, modifier = Modifier.weight(1f).fillMaxWidth())
                else -> PhotoCountTile(
                    count = models.size,
                    onClick = { onOpen(0) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun MosaicPhoto(
    model: Any?,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    overlayLabel: String? = null,
) {
    Box(modifier = modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick)) {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        overlayLabel?.let { label ->
            Box(
                modifier = Modifier.matchParentSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.38f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = label, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

@Composable
private fun AddPhotoTile(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f),
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize().padding(8.dp),
        ) {
            BotanicalIcon(R.drawable.ic_add_botanical, contentDescription = null, size = 28.dp)
            Text(
                text = "Ajouter",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PhotoCountTile(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize().padding(8.dp),
        ) {
            BotanicalIcon(R.drawable.ic_photo_botanical, contentDescription = null, size = 28.dp)
            Text(
                text = if (count > 1) "$count photos" else "1 photo",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun PhotoManagementDialog(
    photos: List<PhotoEntity>,
    onAddPhoto: () -> Unit,
    onDeletePhoto: (PhotoEntity) -> Unit,
    onMakeCover: (PhotoEntity) -> Unit,
    onOpenPhoto: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gérer les photos") },
        text = {
            PhotoGallery(
                photos = photos,
                onAddPhoto = onAddPhoto,
                onDeletePhoto = onDeletePhoto,
                onMakeCover = onMakeCover,
                onOpenPhoto = onOpenPhoto,
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Terminer") } },
    )
}

@Composable
private fun PhotoGallery(
    photos: List<PhotoEntity>,
    onAddPhoto: () -> Unit,
    onDeletePhoto: (PhotoEntity) -> Unit,
    onMakeCover: (PhotoEntity) -> Unit,
    onOpenPhoto: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "Photos (${photos.size + 1})", style = MaterialTheme.typography.titleMedium)
            Button(onClick = onAddPhoto) {
                BotanicalIcon(R.drawable.ic_add_botanical, contentDescription = null, size = 22.dp)
                Text("Ajouter une photo", modifier = Modifier.padding(start = 8.dp))
            }
        }
        if (photos.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(photos, key = { _, p -> p.id }) { index, photo ->
                    PhotoThumbnail(
                        photo = photo,
                        onOpen = { onOpenPhoto(index) },
                        onDelete = { onDeletePhoto(photo) },
                        onMakeCover = { onMakeCover(photo) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoThumbnail(
    photo: PhotoEntity,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onMakeCover: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AsyncImage(
            model = photo.thumbnailModel(),
            contentDescription = "Photo supplémentaire (toucher pour agrandir)",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(100.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpen),
        )
        Row {
            if (photo.imagePath.isNotEmpty()) {
                IconButton(onClick = onMakeCover, modifier = Modifier.size(48.dp)) {
                    BotanicalIcon(R.drawable.ic_cover_botanical, "Définir comme couverture")
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                BotanicalIcon(R.drawable.ic_delete_botanical, "Supprimer cette photo")
            }
        }
    }
}
