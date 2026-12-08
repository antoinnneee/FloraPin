package com.florapin.app.moderation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.florapin.app.crypto.MediaKeyRegistry
import com.florapin.app.network.NetworkModule
import com.florapin.app.network.auth.EncryptedTokenStore
import com.florapin.app.network.dto.CreateReportRequest
import kotlinx.coroutines.launch

private data class ReportReasonOption(
    val code: String,
    val label: String,
)

private val REPORT_REASONS = listOf(
    ReportReasonOption("inappropriate", "Image inappropriée ou choquante"),
    ReportReasonOption("harassment", "Harcèlement ou propos injurieux"),
    ReportReasonOption("spam", "Spam ou contenu indésirable"),
    ReportReasonOption("illegal", "Contenu illégal"),
    ReportReasonOption("other", "Autre"),
)

/**
 * Boîte de dialogue de signalement conforme Google Play UGC + E2EE :
 * lorsque [flowerId] est renseigné et que sa clé AES-256 est déverrouillée dans
 * [MediaKeyRegistry], l'utilisateur est informé de manière transparente que la clé
 * unique de cet élément sera jointe afin de permettre la vérification humaine.
 */
@Composable
fun ReportDialog(
    targetType: String,
    targetLabel: String,
    targetUserId: String? = null,
    flowerId: String? = null,
    commentId: String? = null,
    onDismiss: () -> Unit,
    onReported: (alsoBlocked: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf(REPORT_REASONS.first().code) }
    var details by remember { mutableStateOf("") }
    var alsoBlock by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val disclosedKey = remember(flowerId) {
        flowerId?.let { MediaKeyRegistry.contentKeyB64ForFlower(it) }
    }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("Signaler $targetLabel") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                REPORT_REASONS.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !submitting) { reason = option.code },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = reason == option.code,
                            onClick = { if (!submitting) reason = option.code },
                            enabled = !submitting,
                        )
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                OutlinedTextField(
                    value = details,
                    onValueChange = { if (it.length <= 500) details = it },
                    label = { Text("Précisions (facultatif)") },
                    maxLines = 3,
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (targetUserId != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !submitting) { alsoBlock = !alsoBlock },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = alsoBlock,
                            onCheckedChange = { alsoBlock = it },
                            enabled = !submitting,
                        )
                        Text(
                            text = "Bloquer également cet utilisateur",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }

                if (disclosedKey != null) {
                    Text(
                        text = "Pour vérifier ce signalement, la clé unique de cette publication chiffrée sera transmise à l'équipe de modération FloraPin et supprimée dès la décision.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (submitting) return@Button
                    submitting = true
                    error = null
                    scope.launch {
                        try {
                            val apis = NetworkModule.createAuthenticated(
                                EncryptedTokenStore(context.applicationContext),
                            )
                            apis.reports.create(
                                CreateReportRequest(
                                    targetType = targetType,
                                    targetUserId = targetUserId,
                                    flowerId = flowerId,
                                    commentId = commentId,
                                    reason = reason,
                                    details = details.trim().ifBlank { null },
                                    disclosedContentKey = disclosedKey,
                                    alsoBlock = targetUserId != null && alsoBlock,
                                ),
                            )
                            onReported(targetUserId != null && alsoBlock)
                        } catch (e: Exception) {
                            error = e.message ?: "Impossible d'envoyer le signalement."
                        } finally {
                            submitting = false
                        }
                    }
                },
                enabled = !submitting,
            ) {
                if (submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text("Envoyer")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !submitting) {
                Text("Annuler")
            }
        },
    )
}
