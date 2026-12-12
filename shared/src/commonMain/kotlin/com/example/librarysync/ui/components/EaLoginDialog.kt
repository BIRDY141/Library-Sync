package com.example.librarysync.ui.components

import androidx.compose.runtime.Composable

/**
 * EA's own sign-in page, in the app's browser view.
 *
 * This exists to answer one question, not to deliver a feature: EA has no endpoint that takes an
 * email and a password, and refuses every token request that does not carry their client identity,
 * which cannot ship inside an app. So the only route left is the one EA's page itself uses. The view
 * signs in on EA's own page and reports back what it found: the address the page landed on, and any
 * token in that address or in the page's own storage.
 */
@Composable
expect fun EaLoginDialog(
    diagnostic: String?,
    onDismiss: () -> Unit,
    onEvidence: (url: String, storageJson: String, cookies: String) -> Unit,
)
