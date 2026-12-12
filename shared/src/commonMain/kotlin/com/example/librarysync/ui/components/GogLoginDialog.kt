package com.example.librarysync.ui.components

import androidx.compose.runtime.Composable

/**
 * Signs the user in to GOG in a browser view and hands back the gog.com session cookies.
 * GOG has no OAuth client for third-party apps, so the session itself is the credential.
 */
@Composable
expect fun GogLoginDialog(
    onDismiss: () -> Unit,
    onGogSignedIn: (cookies: String) -> Unit,
    onError: (String) -> Unit,
)
