package com.example.librarysync.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.librarysync.ui.canSubmitCredentials

/**
 * GOG sign-in, with two ways in.
 *
 * The default is the app's own sheet: it makes the same form request GOG's login page makes, so the
 * browser view and the Cloudflare challenge it hit are out of the picture. The second is for anyone
 * who would rather sign in on GOG's site in their own browser and hand the session over once.
 */
@Composable
fun GogPasswordDialog(
    onDismiss: () -> Unit,
    onSubmit: (email: String, password: String) -> Unit,
    onSubmitCookie: (cookie: String) -> Unit,
    onOpenWebSignIn: () -> Unit = {},
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var cookie by remember { mutableStateOf("") }
    var useCookieInstead by remember { mutableStateOf(false) }
    val passwordFocus = remember { FocusRequester() }
    val canSubmit = canSubmitCredentials(email, password)
    val canSubmitCookie = cookie.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { ConnectSheetHeader("GOG") },
        text = {
            Column {
                LocalOnlyDisclaimer("GOG")
                Spacer(Modifier.height(10.dp))
                if (useCookieInstead) {
                    Text(
                        text = "In your phone browser sign in to gog.com, open the site's cookies, " +
                            "and paste the gog-al value here. It stays on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cookie,
                        onValueChange = { cookie = it },
                        label = { Text("gog-al cookie") },
                        singleLine = false,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    AccountEmailField(
                        value = email,
                        onValueChange = { email = it },
                        label = "GOG email",
                        imeAction = ImeAction.Next,
                        keyboardActions = KeyboardActions(
                            onNext = { passwordFocus.requestFocus() },
                        ),
                    )
                    Spacer(Modifier.height(8.dp))
                    AccountPasswordField(
                        value = password,
                        onValueChange = { password = it },
                        label = "Password",
                        visible = passwordVisible,
                        onToggleVisible = { passwordVisible = !passwordVisible },
                        imeAction = ImeAction.Done,
                        keyboardActions = KeyboardActions(
                            onDone = { if (canSubmit) onSubmit(email.trim(), password) },
                        ),
                        modifier = Modifier.focusRequester(passwordFocus),
                    )
                }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onOpenWebSignIn) {
                    Text("Or sign in on GOG's website in the app")
                }
                TextButton(
                    onClick = { useCookieInstead = !useCookieInstead },
                ) {
                    Text(
                        if (useCookieInstead) {
                            "Use my GOG email and password instead"
                        } else {
                            "Or paste a session cookie from your browser"
                        },
                    )
                }
            }
        },
        confirmButton = {
            if (useCookieInstead) {
                TextButton(onClick = { onSubmitCookie(cookie.trim()) }, enabled = canSubmitCookie) {
                    Text("Use this session")
                }
            } else {
                TextButton(onClick = { onSubmit(email.trim(), password) }, enabled = canSubmit) {
                    Text("Sign in")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
