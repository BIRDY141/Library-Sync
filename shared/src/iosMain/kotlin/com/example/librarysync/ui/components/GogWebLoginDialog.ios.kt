package com.example.librarysync.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
actual fun GogWebLoginDialog(
    onDismiss: () -> Unit,
    onGogSignedIn: (cookies: String) -> Unit,
    onError: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect GOG") },
        text = { Text("Signing in to GOG's page needs the Android browser view. Use the email and password sheet instead.") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
