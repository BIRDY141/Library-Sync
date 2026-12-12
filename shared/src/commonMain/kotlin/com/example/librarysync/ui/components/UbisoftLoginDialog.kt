package com.example.librarysync.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.librarysync.ui.canSubmitCredentials
import com.example.librarysync.ui.canSubmitTwoFactorCode

/**
 * Ubisoft Connect sign-in.
 *
 * Connect's web login does not hand a usable ticket back to anything but Ubisoft's own clients,
 * so the app asks for the account once and exchanges it for a session ticket. The password is sent
 * to Ubisoft over HTTPS and dropped; only the ticket is stored, and the sign-in is repeated when
 * that ticket expires.
 *
 * When the account has two-step verification on, the second stage asks for the code.
 */
@Composable
fun UbisoftLoginDialog(
    twoFactorPending: Boolean,
    twoFactorHint: String?,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (email: String, password: String) -> Unit,
    onSubmitCode: (code: String) -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    val passwordFocus = remember { FocusRequester() }

    val submit = {
        if (canSubmitCredentials(email, password) && !isSubmitting) {
            onSubmit(email.trim(), password)
        }
    }
    val submitCode = {
        if (canSubmitTwoFactorCode(code) && !isSubmitting) {
            onSubmitCode(code.trim())
        }
    }

    if (twoFactorPending) {
        AlertDialog(
            onDismissRequest = { if (!isSubmitting) onDismiss() },
            title = { ConnectSheetHeader("Ubisoft") },
            text = {
                Column {
                    Text(
                        text = twoFactorHint?.takeIf { it.isNotBlank() }?.let { hint ->
                            "Ubisoft sent a verification code to your " + hint +
                                ". Enter it to finish connecting."
                        } ?: "Ubisoft wants a verification code to finish connecting. Enter the code it sent you.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    TwoFactorCodeField(
                        value = code,
                        onValueChange = { code = it },
                        keyboardActions = KeyboardActions(onDone = { submitCode() }),
                    )
                    if (isSubmitting) {
                        Spacer(Modifier.height(10.dp))
                        BusyLine("Checking the code with Ubisoft")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { submitCode() },
                    enabled = canSubmitTwoFactorCode(code) && !isSubmitting,
                ) {
                    Text("Finish")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, enabled = !isSubmitting) { Text("Cancel") }
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = { ConnectSheetHeader("Ubisoft") },
        text = {
            Column {
                LocalOnlyDisclaimer("Ubisoft")
                Spacer(Modifier.height(8.dp))
                AccountEmailField(
                    value = email,
                    onValueChange = { email = it },
                    label = "Ubisoft email",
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
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.focusRequester(passwordFocus),
                )
                if (isSubmitting) {
                    Spacer(Modifier.height(10.dp))
                    BusyLine("Signing in with Ubisoft")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { submit() },
                enabled = canSubmitCredentials(email, password) && !isSubmitting,
            ) { Text("Sign in") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSubmitting) { Text("Cancel") }
        },
    )
}

/** One line that says the app is waiting on the service, so a slow sign-in never looks dead. */
@Composable
private fun BusyLine(message: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        Text(
            text = message,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
