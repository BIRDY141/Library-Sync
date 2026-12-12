package com.example.librarysync.ui.components

import androidx.compose.runtime.Composable

/**
 * Signs the user in to EA in a browser view and hands back the access token EA returns at the end
 * of its redirect (nucleus:rest#access_token=...). The app never sees the password.
 */
@Composable
expect fun EaLoginDialog(
    onDismiss: () -> Unit,
    onEaSignedIn: (accessToken: String) -> Unit,
    onError: (String) -> Unit,
)
