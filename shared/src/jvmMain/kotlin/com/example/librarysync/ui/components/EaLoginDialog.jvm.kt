package com.example.librarysync.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * EA's sign-in page needs a browser view, which only the Android build has. Everywhere else the
 * experiment says so plainly instead of showing a button that cannot work.
 */
@Composable
actual fun EaLoginDialog(
    diagnostic: String?,
    onDismiss: () -> Unit,
    onEvidence: (url: String, storageJson: String, cookies: String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("EA sign-in") },
        text = { Text("EA's sign-in page needs a browser view, which this build does not have.") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
