package com.florapin.desktop.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.florapin.desktop.app.AppModel
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

@Composable
fun LoginScreen(model: AppModel) {
    val recoveryCodeToShow = model.pendingRecoveryCodeToShow
    if (recoveryCodeToShow != null) {
        DesktopRecoverySetupCard(
            recoveryCode = recoveryCodeToShow,
            onConfirmed = model::confirmRecoveryCodeShown,
        )
        return
    }

    if (model.pendingRecoveryVault != null) {
        DesktopRecoveryUnlockCard(
            busy = model.recoveryBusy,
            error = model.recoveryError,
            onSubmitCode = model::submitRecoveryCode,
            onResetVault = model::resetVaultForced,
        )
        return
    }

    var email by remember { mutableStateOf(model.tokenStore.lastEmail().orEmpty()) }
    var password by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }
    val passwordFocus = remember { FocusRequester() }
    val emailFocus = remember { FocusRequester() }

    val submit = {
        if (email.isNotBlank() && password.isNotBlank() && !model.signingIn) {
            model.signIn(email, password)
        }
    }

    LaunchedEffect(Unit) {
        if (email.isBlank()) emailFocus.requestFocus() else passwordFocus.requestFocus()
    }

    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Card(Modifier.width(420.dp)) {
            Column(
                Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("FloraPin", style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Compagnon Windows — vos photos, vos albums, votre carte.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(28.dp))

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Adresse email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { passwordFocus.requestFocus() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(emailFocus),
                )
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Mot de passe") },
                    singleLine = true,
                    visualTransformation = if (revealed) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    trailingIcon = {
                        IconButton(onClick = { revealed = !revealed }) {
                            Icon(
                                imageVector = if (revealed) {
                                    Icons.Filled.VisibilityOff
                                } else {
                                    Icons.Filled.Visibility
                                },
                                contentDescription = if (revealed) {
                                    "Masquer le mot de passe"
                                } else {
                                    "Afficher le mot de passe"
                                },
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(passwordFocus),
                )

                model.signInError?.let { error ->
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = submit,
                    enabled = !model.signingIn && email.isNotBlank() && password.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                ) {
                    if (model.signingIn) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Connexion…")
                        }
                    } else {
                        Text("Se connecter")
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Pas encore de compte ? Créez-le depuis l'application mobile, " +
                        "puis retrouvez ici toutes vos photos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun DesktopRecoverySetupCard(
    recoveryCode: String,
    onConfirmed: () -> Unit,
) {
    var copied by remember { mutableStateOf(false) }
    var acknowledged by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Card(Modifier.width(460.dp)) {
            Column(
                Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "Votre clé de récupération",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Vos photos et notes sont chiffrées de bout en bout. Conservez ce code en lieu sûr pour déverrouiller vos données sur un nouvel appareil ou après une réinitialisation de mot de passe.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = recoveryCode,
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        )
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    Toolkit.getDefaultToolkit().systemClipboard
                                        .setContents(StringSelection(recoveryCode), null)
                                }
                                copied = true
                            },
                        ) {
                            Text(if (copied) "Copiée dans le presse-papiers" else "Copier la clé")
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = acknowledged,
                        onCheckedChange = { acknowledged = it },
                    )
                    Text(
                        "J'ai noté ma clé de récupération en lieu sûr.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(
                    onClick = onConfirmed,
                    enabled = acknowledged,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                ) {
                    Text("Continuer")
                }
            }
        }
    }
}

@Composable
private fun DesktopRecoveryUnlockCard(
    busy: Boolean,
    error: String?,
    onSubmitCode: (String) -> Unit,
    onResetVault: () -> Unit,
) {
    var code by remember { mutableStateOf("") }
    var showResetConfirm by remember { mutableStateOf(false) }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { if (!busy) showResetConfirm = false },
            title = { Text("Réinitialiser votre coffre ?") },
            text = {
                Text(
                    "Sans votre ancienne clé de récupération, vos anciennes photos et notes chiffrées resteront définitivement illisibles.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onResetVault()
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Réinitialiser") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }, enabled = !busy) {
                    Text("Annuler")
                }
            },
        )
    }

    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Card(Modifier.width(440.dp)) {
            Column(
                Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "Déverrouiller vos données chiffrées",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Votre mot de passe ne déverrouille pas votre coffre (par exemple après une réinitialisation). Saisissez votre clé de récupération FP-XXXXX-…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Clé de récupération (FP-…)") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Button(
                    onClick = { onSubmitCode(code) },
                    enabled = code.isNotBlank() && !busy,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Déverrouiller le coffre")
                    }
                }
                TextButton(onClick = { showResetConfirm = true }, enabled = !busy) {
                    Text("Clé perdue ? Réinitialiser mon coffre", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
