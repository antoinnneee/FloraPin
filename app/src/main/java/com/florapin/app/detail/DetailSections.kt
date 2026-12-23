package com.florapin.app.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.florapin.app.R
import com.florapin.app.data.FlowerEntity
import com.florapin.app.geo.PlaceNameResolver
import com.florapin.app.identify.IdentificationRequestSection
import com.florapin.app.identify.IdentificationRequestViewModel
import com.florapin.app.likes.LikeButton
import com.florapin.app.likes.LikeState
import com.florapin.app.location.GeoPoint
import com.florapin.app.species.LocalSpecies
import com.florapin.app.ui.components.BotanicalIcon
import java.util.Locale

@Composable
internal fun DetailIdentity(
    flower: FlowerEntity,
    identificationVm: IdentificationRequestViewModel,
    likeState: LikeState,
    onToggleLike: () -> Unit,
    onReact: (String) -> Unit,
    onOpenLikers: () -> Unit,
    onEditSpecies: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = flower.speciesCommonName
        ?.takeIf { it.isNotBlank() }
        ?: flower.species?.takeIf { it.isNotBlank() }
    val scientificName = flower.speciesScientificName
        ?.takeIf { title != null && it.isNotBlank() && !it.equals(title, ignoreCase = true) }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                scientificName?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodyLarge,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                IdentificationRequestSection(
                    flowerServerId = flower.serverId,
                    viewModel = identificationVm,
                )
            }
        }
        IconButton(onClick = onEditSpecies) {
            BotanicalIcon(R.drawable.ic_edit_botanical, "Modifier le nom de l’espèce", size = 24.dp)
        }
        if (flower.serverId != null && likeState.loaded) {
            LikeButton(
                myReaction = likeState.myReaction,
                count = likeState.count,
                onToggle = onToggleLike,
                onReact = onReact,
                onCountClick = onOpenLikers.takeIf { likeState.count > 0 },
            )
        }
    }
}

@Composable
internal fun DetailSectionTabs(
    selected: DetailSection,
    commentCount: Int,
    onSelect: (DetailSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            DetailSection.entries.forEach { section ->
                val isSelected = selected == section
                val label = when (section) {
                    DetailSection.OVERVIEW -> "Aperçu"
                    DetailSection.NOTES -> "Notes"
                    DetailSection.DISCUSSION -> if (commentCount > 0) "Discussion $commentCount" else "Discussion"
                }
                Surface(
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                    } else {
                        Color.Transparent
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f).clickable { onSelect(section) },
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun ObservationOverview(
    flower: FlowerEntity,
    photoCount: Int,
    allFlowers: List<FlowerEntity>,
    onOpenFlower: (Long) -> Unit,
    onOpenSpecies: (String) -> Unit,
    onManagePhotos: () -> Unit,
    proposalsVm: ReceivedProposalsViewModel,
    onSaveClassification: (String, List<String>, LocalSpecies?) -> Unit,
    onEditLocation: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val point = flower.toGeoPoint()
    val speciesName = flower.speciesCommonName
        ?.takeIf { it.isNotBlank() }
        ?: flower.species?.takeIf { it.isNotBlank() }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Lieu d’observation",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            if (onEditLocation != null) {
                IconButton(onClick = onEditLocation) {
                    BotanicalIcon(R.drawable.ic_edit_botanical, "Modifier la localisation", size = 24.dp)
                }
            }
        }
        if (point != null) {
            val nearbyFlowers = remember(flower.id, point, allFlowers) {
                findNearbyFlowers(flower, allFlowers)
            }
            CompactLocationOverview(
                point = point,
                flowerId = flower.id,
                nearbyFlowers = nearbyFlowers,
                onOpenFlower = onOpenFlower,
            )
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.46f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    BotanicalIcon(R.drawable.ic_nav_map, contentDescription = null, size = 24.dp)
                    Text(
                        text = "Position non enregistrée",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f))
        if (speciesName != null) {
            DetailInfoRow(
                label = "Espèce",
                value = speciesName,
                valueMaxLines = 4,
                icon = { BotanicalIcon(R.drawable.ic_flower_botanical, contentDescription = null, size = 21.dp) },
                onClick = flower.speciesId?.let { speciesId -> { onOpenSpecies(speciesId) } },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.52f))
        }
        DetailInfoRow(
            label = "Ajoutée le",
            value = formatDetailCaptureDate(flower.createdAt),
            icon = {
                Icon(
                    imageVector = Icons.Outlined.CalendarMonth,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(21.dp),
                )
            },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.52f))
        DetailInfoRow(
            label = "Photos",
            value = photoCount.toString(),
            icon = {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(21.dp),
                )
            },
            onClick = onManagePhotos,
        )
        if (flower.species.isNullOrBlank()) {
            ReceivedProposalsSection(
                viewModel = proposalsVm,
                onAccept = { proposal ->
                    flower.serverId?.let { serverId ->
                        proposalsVm.accept(serverId, proposal) { species ->
                            onSaveClassification(species, flower.tags, null)
                        }
                    }
                },
                onReject = { proposal -> flower.serverId?.let { proposalsVm.reject(it, proposal) } },
                onThank = { proposal -> flower.serverId?.let { proposalsVm.thank(it, proposal) } },
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
internal fun ViewerFlowerDetails(
    species: String?,
    notes: String,
    date: String,
    tags: List<String>,
    latitude: Double?,
    longitude: Double?,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = species?.takeIf { it.isNotBlank() } ?: "Espèce non identifiée",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(text = date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (notes.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = notes, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
            }
        }
        if (latitude != null && longitude != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Localisation",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "%.4f, %.4f".format(Locale.US, latitude, longitude),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        if (tags.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                tags.take(6).forEach { tag ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactLocationOverview(
    point: GeoPoint,
    flowerId: Long,
    nearbyFlowers: List<FlowerEntity>,
    onOpenFlower: (Long) -> Unit,
) {
    val context = LocalContext.current
    val placeName = rememberDetailPlaceName(point)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 126.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1.15f)) {
            MiniMap(
                point = point,
                flowerId = flowerId,
                nearbyFlowers = nearbyFlowers,
                onFlowerClick = onOpenFlower,
                height = 126.dp,
                showMenu = false,
            )
        }
        Column(modifier = Modifier.weight(0.9f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text = placeName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                text = "${"%.4f".format(point.latitude)}, ${"%.4f".format(point.longitude)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { openPointInMaps(context, point) }.padding(vertical = 6.dp),
            ) {
                Text("Ouvrir la carte", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun rememberDetailPlaceName(point: GeoPoint): String {
    val context = LocalContext.current
    var placeName by remember(context, point.latitude, point.longitude) { mutableStateOf("Localisation…") }
    LaunchedEffect(context, point.latitude, point.longitude) {
        placeName = PlaceNameResolver.resolve(context, point.latitude, point.longitude) ?: "Lieu non identifié"
    }
    return placeName
}

@Composable
private fun DetailInfoRow(
    label: String,
    value: String,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    valueMaxLines: Int = 2,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f),
            modifier = Modifier.size(36.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { icon() }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(min = 88.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            softWrap = true,
            maxLines = valueMaxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onClick != null) {
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private fun FlowerEntity.toGeoPoint(): GeoPoint? {
    val lat = latitude ?: return null
    val lng = longitude ?: return null
    return GeoPoint(lat, lng, accuracyMeters ?: 0f)
}
