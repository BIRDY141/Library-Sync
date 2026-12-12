package com.example.librarysync.ui.components

import androidx.compose.runtime.Composable

/**
 * GOG sign-in on GOG's own page, inside the app.
 *
 * The page works in his Chrome, so the view is set up to look like Chrome to Cloudflare: a real
 * Chrome user agent with no WebView marker, the client-hint headers Chrome sends, a persistent
 * cookie jar and third-party cookies so the clearance cookie survives the challenge.
 */
@Composable
expect fun GogWebLoginDialog(
    onDismiss: () -> Unit,
    onGogSignedIn: (cookies: String) -> Unit,
    onError: (String) -> Unit,
)
