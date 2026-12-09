package com.florapin.app.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
fun UpdatePrompt(
    update: AvailableUpdate,
    onDismiss: (doNotShowAgain: Boolean) -> Unit,
    onOpenUpdateLink: (doNotShowAgain: Boolean) -> Unit,
) {
    var doNotShowAgain by remember(update.versionCode) { mutableStateOf(false) }

    val title = if (update.versionName.isNotBlank()) {
        "Version ${update.versionName} disponible"
    } else {
        "Une nouvelle version est disponible"
    }

    AlertDialog(
        onDismissRequest = { onDismiss(doNotShowAgain && !update.isRequired) },
        title = { Text(title) },
        text = {
            Column {
                Text(
                    if (update.isRequired) {
                        "Cette mise à jour est importante pour assurer la compatibilité avec le serveur FloraPin."
                    } else {
                        "Mettez FloraPin à jour pour profiter des dernières améliorations et corrections."
                    },
                )
                if (update.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = update.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!update.isRequired) {
                    Row(
                        modifier = Modifier
                            .padding(top = 16.dp)
                            .toggleable(
                                value = doNotShowAgain,
                                role = Role.Checkbox,
                                onValueChange = { doNotShowAgain = it },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = doNotShowAgain,
                            onCheckedChange = null,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Ne plus afficher pour cette version")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onOpenUpdateLink(doNotShowAgain && !update.isRequired) }) {
                Text("Mettre à jour")
            }
        },
        dismissButton = {
            TextButton(onClick = { onDismiss(doNotShowAgain && !update.isRequired) }) {
                Text("Plus tard")
            }
        },
    )
}

/**
 * Ouvre la destination de mise à jour fournie par le serveur FloraPin. Si le
 * lien pointe vers Google Play, tente d'abord l'application Play Store
 * (`market://`) avant de basculer vers le navigateur web.
 */
fun openUpdateLink(context: Context, storeUrl: String) {
    val safeUrl = AppUpdateChecker.sanitizeStoreUrl(storeUrl)
    val playPackageId = extractPlayStorePackageId(safeUrl)
    if (playPackageId != null) {
        val marketIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=$playPackageId"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(marketIntent)
            return
        } catch (_: ActivityNotFoundException) {
            // Repli sur l'URL HTTPS dans le navigateur ci-dessous.
        }
    }

    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun extractPlayStorePackageId(url: String): String? {
    val uri = Uri.parse(url)
    if (uri.host != "play.google.com") return null
    val id = uri.getQueryParameter("id")?.trim()
    return id?.takeIf { it.isNotEmpty() }
}
