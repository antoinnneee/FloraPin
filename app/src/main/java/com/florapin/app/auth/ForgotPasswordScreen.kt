package com.florapin.app.auth

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.florapin.app.BuildConfig
import com.florapin.app.ui.components.rememberSingleLineKeyboardActions
import com.florapin.app.ui.components.singleLineKeyboardOptions
import java.net.URLEncoder

/**
 * Construit un lien `mailto:` prérempli pour demander une réinitialisation
 * manuelle de mot de passe par email.
 */
internal fun buildPasswordResetMailtoUri(
    supportEmail: String,
    accountEmail: String,
): String {
    val trimmed = accountEmail.trim()
    val subject = "[FloraPin] Réinitialisation de mot de passe"
    val body = buildString {
        appendLine("Bonjour,")
        appendLine()
        appendLine("Je souhaite réinitialiser le mot de passe de mon compte FloraPin.")
        if (trimmed.isNotEmpty()) {
            appendLine("Adresse du compte : $trimmed")
        } else {
            appendLine("Adresse du compte : ")
        }
        appendLine()
        append("Merci !")
    }
    val encodedSubject = URLEncoder.encode(subject, "UTF-8").replace("+", "%20")
    val encodedBody = URLEncoder.encode(body, "UTF-8").replace("+", "%20")
    return "mailto:$supportEmail?subject=$encodedSubject&body=$encodedBody"
}

/**
 * Écran « mot de passe oublié » : en attendant l'envoi automatique d'emails,
 * l'utilisateur envoie sa demande par email au support puis saisit le code
 * à usage unique reçu dans [ResetPasswordScreen].
 */
@Composable
fun ForgotPasswordScreen(
    onEnterCode: () -> Unit,
    onBackToLogin: () -> Unit,
    modifier: Modifier = Modifier,
    supportEmail: String = BuildConfig.SUPPORT_EMAIL,
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var email by rememberSaveable { mutableStateOf("") }
    var feedback by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("Mot de passe oublié", style = MaterialTheme.typography.headlineMedium)

        Text(
            "Pour réinitialiser votre mot de passe, envoyez-nous un email en " +
                "précisant l'adresse de votre compte. Nous vous répondrons avec " +
                "un code à usage unique.",
            style = MaterialTheme.typography.bodyMedium,
        )

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email de votre compte (facultatif)") },
            singleLine = true,
            keyboardOptions = singleLineKeyboardOptions(KeyboardType.Email),
            keyboardActions = rememberSingleLineKeyboardActions(),
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = {
                val uri = buildPasswordResetMailtoUri(supportEmail, email).toUri()
                val intent = Intent(Intent.ACTION_SENDTO, uri)
                val opened = runCatching { context.startActivity(intent) }.isSuccess
                feedback = if (opened) {
                    "Votre application mail s'ouvre. Une fois le code reçu, appuyez ci-dessous."
                } else {
                    "Aucune application mail trouvée. Écrivez-nous directement à $supportEmail."
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Demander par email")
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Adresse de contact",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = supportEmail,
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(supportEmail))
                        feedback = "Adresse copiée dans le presse-papiers."
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("Copier l'adresse")
                }
            }
        }

        feedback?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        OutlinedButton(
            onClick = onEnterCode,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("J'ai reçu un code de réinitialisation")
        }

        TextButton(
            onClick = onBackToLogin,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Retour à la connexion")
        }
    }
}
