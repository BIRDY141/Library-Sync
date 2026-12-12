package com.example.librarysync.ui.components

/**
 * What a sign-in view is allowed to put on screen.
 *
 * Redirect URLs in these flows can carry secrets: GOG returns a one-time code, EA returns the
 * access token in the fragment, and either can carry a session ticket in a query parameter. The
 * log is meant to be screenshotted, so it shows where the view went, never what it carried:
 * scheme, host and path only, with the query and fragment dropped and noted as dropped.
 */
internal fun safeUrl(url: String?): String {
    if (url.isNullOrBlank()) return "-"
    val withoutFragment = url.substringBefore('#')
    val hadFragment = withoutFragment.length != url.length
    val withoutQuery = withoutFragment.substringBefore('?')
    val hadQuery = withoutQuery.length != withoutFragment.length
    val trimmed = if (withoutQuery.length > 90) withoutQuery.take(90) + "..." else withoutQuery
    val notes = buildList {
        if (hadQuery) add("query dropped")
        if (hadFragment) add("fragment dropped")
    }
    return if (notes.isEmpty()) trimmed else trimmed + " (" + notes.joinToString(", ") + ")"
}

/** Keeps a diagnostics line free of anything that looks like a secret value. */
internal fun redactSecrets(text: String): String =
    text.replace(Regex("(?i)(access_token|refresh_token|ticket|code|token|password|SAMLResponse)=[^&\\s]+"), "$1=REDACTED")
