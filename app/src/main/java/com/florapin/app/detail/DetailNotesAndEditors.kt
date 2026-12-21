package com.florapin.app.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.florapin.app.R
import com.florapin.app.data.FlowerEntity
import com.florapin.app.network.dto.SpeciesDto
import com.florapin.app.ui.components.BotanicalIcon
import com.florapin.app.ui.components.rememberSingleLineKeyboardActions
import com.florapin.app.ui.components.singleLineKeyboardOptions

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
    onSave: (String, SpeciesDto?) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialSpecies = flower.species.orEmpty()
    var species by remember(flower.id, initialSpecies) { mutableStateOf(initialSpecies) }
    var selected by remember(flower.id, initialSpecies) { mutableStateOf<SpeciesDto?>(null) }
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

/** Liste déroulante des suggestions d'espèces (référentiel). */
@Composable
private fun SpeciesSuggestions(suggestions: List<SpeciesDto>, onPick: (SpeciesDto) -> Unit) {
    Surface(tonalElevation = 2.dp, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Column {
            suggestions.forEachIndexed { index, species ->
                if (index > 0) HorizontalDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(species) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(text = "${species.emoji ?: "🌸"} ${species.scientificName}", style = MaterialTheme.typography.bodyLarge)
                    Text(text = "${species.commonName} · ${species.family}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
