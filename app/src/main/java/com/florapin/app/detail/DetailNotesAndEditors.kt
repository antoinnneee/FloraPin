package com.florapin.app.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.florapin.app.R
import com.florapin.app.data.FlowerEntity
import com.florapin.app.geo.PlaceNameResolver
import com.florapin.app.location.GeoPoint
import com.florapin.app.location.LocationProvider
import com.florapin.app.species.LocalSpecies
import com.florapin.app.species.LocalSpeciesMatch
import com.florapin.app.ui.components.BotanicalIcon
import com.florapin.app.ui.components.rememberSingleLineKeyboardActions
import com.florapin.app.ui.components.singleLineKeyboardOptions
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun ObservationNotes(
    flowerId: Long,
    storedNotes: String,
    onSaveNotes: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val notes = remember(storedNotes) { decodeObservationNotes(storedNotes) }
    var noteEditorIndex by remember(flowerId) { mutableStateOf<Int?>(null) }
    var noteToDelete by remember(flowerId) { mutableStateOf<Int?>(null) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Notes",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { noteEditorIndex = notes.size }) {
                BotanicalIcon(R.drawable.ic_add_botanical, contentDescription = null, size = 20.dp)
                Text(text = "Nouvelle note", modifier = Modifier.padding(start = 8.dp))
            }
        }

        if (notes.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.46f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BotanicalIcon(R.drawable.ic_add_botanical, contentDescription = null, size = 28.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(text = "Aucune note pour le moment", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Ajoutez une observation sans modifier toute la fiche.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            notes.forEachIndexed { index, note ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Note ${index + 1}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { noteEditorIndex = index }, modifier = Modifier.size(44.dp)) {
                                BotanicalIcon(R.drawable.ic_edit_botanical, "Modifier la note ${index + 1}", size = 21.dp)
                            }
                            IconButton(onClick = { noteToDelete = index }, modifier = Modifier.size(44.dp)) {
                                BotanicalIcon(R.drawable.ic_delete_botanical, "Supprimer la note ${index + 1}", size = 21.dp)
                            }
                        }
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 16.dp),
                        )
                    }
                }
            }
        }
    }

    noteEditorIndex?.let { index ->
        NoteEditorDialog(
            noteNumber = index + 1,
            initialNote = notes.getOrNull(index).orEmpty(),
            isNew = index >= notes.size,
            onDismiss = { noteEditorIndex = null },
            onSave = { note ->
                val updated = notes.toMutableList()
                if (index < updated.size) updated[index] = note else updated += note
                onSaveNotes(encodeObservationNotes(updated))
                noteEditorIndex = null
            },
        )
    }

    noteToDelete?.let { index ->
        AlertDialog(
            onDismissRequest = { noteToDelete = null },
            title = { Text("Supprimer cette note ?") },
            text = { Text("Cette action retire uniquement la note ${index + 1}.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updated = notes.toMutableList().also { it.removeAt(index) }
                        onSaveNotes(encodeObservationNotes(updated))
                        noteToDelete = null
                    },
                ) {
                    Text(text = "Supprimer", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { noteToDelete = null }) { Text("Annuler") }
            },
        )
    }
}

@Composable
private fun NoteEditorDialog(
    noteNumber: Int,
    initialNote: String,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var note by remember(initialNote, isNew) { mutableStateOf(initialNote) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Nouvelle note" else "Modifier la note $noteNumber") },
        text = {
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Observation") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(note.trim()) },
                enabled = note.isNotBlank() && note.trim() != initialNote.trim(),
            ) {
                Text(if (isNew) "Ajouter" else "Enregistrer")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
internal fun SpeciesEditorDialog(
    flower: FlowerEntity,
    speciesPicker: SpeciesPickerViewModel,
    onSave: (String, LocalSpecies?) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialSpecies = flower.species.orEmpty()
    var species by remember(flower.id, initialSpecies) { mutableStateOf(initialSpecies) }
    var selected by remember(flower.id, initialSpecies) { mutableStateOf<LocalSpecies?>(null) }
    val suggestions by speciesPicker.suggestions.collectAsStateWithLifecycle()
    val changed = species != initialSpecies || selected != null

    fun dismiss() {
        speciesPicker.clear()
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = ::dismiss,
        title = { Text("Modifier le nom de l’espèce") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = species,
                    onValueChange = {
                        species = it
                        selected = null
                        speciesPicker.onQueryChange(it)
                    },
                    label = { Text("Nom de l’espèce") },
                    singleLine = true,
                    keyboardOptions = singleLineKeyboardOptions(),
                    keyboardActions = rememberSingleLineKeyboardActions(),
                    supportingText = { selected?.let { Text("Rattachée à « ${it.commonName} »") } },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (suggestions.isNotEmpty() && selected == null) {
                    SpeciesSuggestions(
                        suggestions = suggestions,
                        onPick = { picked ->
                            species = picked.scientificName
                            selected = picked
                            speciesPicker.clear()
                        },
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(species, selected); dismiss() },
                enabled = changed,
            ) {
                Text("Enregistrer")
            }
        },
        dismissButton = { TextButton(onClick = ::dismiss) { Text("Annuler") } },
    )
}

/** Liste déroulante des suggestions d'espèces (catalogue local TAXREF v18). */
@Composable
private fun SpeciesSuggestions(suggestions: List<LocalSpeciesMatch>, onPick: (LocalSpecies) -> Unit) {
    Surface(tonalElevation = 2.dp, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            suggestions.forEachIndexed { index, match ->
                val species = match.species
                val subtitle = listOfNotNull(
                    species.commonName.takeIf { it.isNotBlank() },
                    species.family.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (index > 0) HorizontalDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(species) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(text = "${species.emoji ?: "🌸"} ${species.scientificName}", style = MaterialTheme.typography.bodyLarge)
                    if (subtitle.isNotBlank()) {
                        Text(text = subtitle, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!match.matchedAlias.isNullOrBlank()) {
                        Text(
                            text = "Aussi appelé : ${match.matchedAlias}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Convertit une saisie manuelle de coordonnées décimales (virgule ou point) en [GeoPoint].
 * Si le champ latitude contient une paire `"lat, lon"`, il est découpé automatiquement.
 */
internal fun parseManualCoordinates(latitudeInput: String, longitudeInput: String): GeoPoint? {
    val latTrim = latitudeInput.trim()
    val lonTrim = longitudeInput.trim()
    val latStr: String
    val lonStr: String
    if (lonTrim.isEmpty() && latTrim.contains(',')) {
        val parts = latTrim.split(',', limit = 2)
        if (parts.size != 2) return null
        latStr = parts[0].trim()
        lonStr = parts[1].trim()
    } else {
        latStr = latTrim.replace(',', '.')
        lonStr = lonTrim.replace(',', '.')
    }
    val lat = latStr.toDoubleOrNull() ?: return null
    val lon = lonStr.toDoubleOrNull() ?: return null
    if (!LocationProvider.isValidCoordinate(lat, lon)) return null
    return GeoPoint(latitude = lat, longitude = lon, accuracyMeters = 0f)
}

@Composable
internal fun LocationEditorDialog(
    flower: FlowerEntity,
    onSave: (GeoPoint?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locationProvider = remember(context) { LocationProvider(context) }
    val initialLat = flower.latitude?.let { "%.6f".format(Locale.US, it) }.orEmpty()
    val initialLon = flower.longitude?.let { "%.6f".format(Locale.US, it) }.orEmpty()
    var latitudeText by remember(flower.id, initialLat) { mutableStateOf(initialLat) }
    var longitudeText by remember(flower.id, initialLon) { mutableStateOf(initialLon) }
    var locating by remember { mutableStateOf(false) }
    var locationError by remember { mutableStateOf<String?>(null) }

    val parsed = remember(latitudeText, longitudeText) {
        parseManualCoordinates(latitudeText, longitudeText)
    }
    var resolvedPlace by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(parsed?.latitude, parsed?.longitude) {
        resolvedPlace = if (parsed != null) {
            PlaceNameResolver.resolve(context, parsed.latitude, parsed.longitude)
        } else {
            null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifier la localisation") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Saisis ou colle des coordonnées décimales (ex. 43.6047, 1.4442).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = latitudeText,
                    onValueChange = { input ->
                        locationError = null
                        val parts = input.split(',', limit = 2)
                        if (parts.size == 2 && parts[0].trim().toDoubleOrNull() != null &&
                            parts[1].trim().toDoubleOrNull() != null
                        ) {
                            latitudeText = parts[0].trim()
                            longitudeText = parts[1].trim()
                        } else {
                            latitudeText = input
                        }
                    },
                    label = { Text("Latitude") },
                    singleLine = true,
                    keyboardOptions = singleLineKeyboardOptions(),
                    keyboardActions = rememberSingleLineKeyboardActions(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = longitudeText,
                    onValueChange = {
                        locationError = null
                        longitudeText = it
                    },
                    label = { Text("Longitude") },
                    singleLine = true,
                    keyboardOptions = singleLineKeyboardOptions(),
                    keyboardActions = rememberSingleLineKeyboardActions(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (parsed != null) {
                    Text(
                        text = resolvedPlace?.let { "Lieu : $it" } ?: "Coordonnées valides",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (latitudeText.isNotBlank() || longitudeText.isNotBlank()) {
                    Text(
                        text = "Coordonnées invalides (latitude -90 à 90, longitude -180 à 180).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                locationError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                OutlinedButton(
                    onClick = {
                        locating = true
                        locationError = null
                        scope.launch {
                            val current = runCatching { locationProvider.currentLocation() }.getOrNull()
                            locating = false
                            if (current != null) {
                                latitudeText = "%.6f".format(Locale.US, current.latitude)
                                longitudeText = "%.6f".format(Locale.US, current.longitude)
                            } else {
                                locationError = "Position actuelle indisponible."
                            }
                        }
                    },
                    enabled = !locating,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (locating) "Localisation…" else "Utiliser ma position actuelle")
                }
                if (flower.latitude != null && flower.longitude != null) {
                    TextButton(
                        onClick = { onSave(null); onDismiss() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Retirer la localisation",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { parsed?.let { onSave(it); onDismiss() } },
                enabled = parsed != null,
            ) {
                Text("Enregistrer")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
