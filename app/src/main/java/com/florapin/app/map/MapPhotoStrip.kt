package com.florapin.app.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material.icons.outlined.People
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.florapin.app.geo.PlaceNameResolver

internal data class MapGroup(
    val id: Long,
    val markers: List<FlowerMarker>,
    val latitude: Double,
    val longitude: Double,
    val startIndex: Int = 0,
)

@Composable
internal fun MapPhotoStrip(
    group: MapGroup,
    active: FlowerMarker,
    onSelect: (FlowerMarker) -> Unit,
    onOpen: (FlowerMarker) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var place by remember(group) { mutableStateOf<String?>(null) }
    LaunchedEffect(group) {
        place = PlaceNameResolver.resolve(context, group.latitude, group.longitude)
    }
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface, shadowElevation = 6.dp) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    place ?: "À proximité",
                    modifier = Modifier.weight(1f),
                    color = colors.primary,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("${group.markers.size} photos", color = colors.onSurfaceVariant)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, "Fermer les photos")
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val edge = minOf(maxWidth * 0.26f, maxHeight * 0.24f, 108.dp).coerceAtLeast(52.dp)
                LazyRow(
                    state = rememberLazyListState(initialFirstVisibleItemIndex = group.startIndex),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(group.markers, key = { _, item -> item.key }) { index, marker ->
                        val current = marker == active
                        val action = if (current) "Ouvrir" else "Sélectionner"
                        val origin = if (marker.navigable) "" else " d’un ami"
                        val outline = RoundedCornerShape(18.dp)
                        Box(
                            Modifier.size(edge)
                                .clip(outline)
                                .semantics { selected = current }
                                .clickable(onClickLabel = action) {
                                    if (current) onOpen(marker) else onSelect(marker)
                                }
                                .then(if (current) Modifier.border(2.dp, colors.primary, outline) else Modifier)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.LocalFlorist, null, tint = colors.onSurfaceVariant)
                            AsyncImage(
                                model = marker.thumbnailModel,
                                contentDescription = "Photo$origin ${index + 1}",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                            if (!marker.navigable) {
                                Icon(
                                    Icons.Outlined.People, null,
                                    Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                        .background(colors.tertiary, CircleShape).padding(4.dp).size(16.dp),
                                    tint = colors.onTertiary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
