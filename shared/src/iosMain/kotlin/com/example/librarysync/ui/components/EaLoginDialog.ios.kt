package com.example.librarysync.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
actual fun EaLoginDialog(
    onDismiss: () -> Unit,
    onEaSignedIn: (accessToken: String) -> Unit,
    onError: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("EA sign-in") },
        text = { Text("Signing in to EA needs the Android browser view. Use the Android build to connect EA.") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
