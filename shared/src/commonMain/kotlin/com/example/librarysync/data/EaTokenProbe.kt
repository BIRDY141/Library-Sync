package com.example.librarysync.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The EA experiment: can anything usable come out of EA's own sign-in page?
 *
 * EA publishes no endpoint that takes an email and a password (their login page is a JavaScript
 * app with no form), and every token request is refused without EA's own client identity. So the
 * only route left that ships no secret is the one their page itself uses: sign in inside a browser
 * view and see whether EA leaves a token behind, in the redirect it lands on or in page storage.
 *
 * These are the readers for what the view finds. They are pure so a test can hold them still.
 */
object EaTokenProbe {

    /**
     * The exact request EA's own web pages make for a token: their client, their registered
     * redirect, implicit flow, no secret. Unauthenticated it answers 302 to
     * .../auth.html#error=login_required&error_number=102100, which is how we know the pair is
     * registered and that a signed-in session should come back with the token in the same place.
     */
    const val AUTH_URL =
        "https://accounts.ea.com/connect/auth?client_id=DX_DROP_JS_WEB_APP&response_type=token" +
            "&prompt=none&redirect_uri=https%3A%2F%2Fwww.ea.com%2Fstatic-pages%2Fauth.html"

    /** True when EA answered the token request with a sign-in problem instead of a token. */
    fun loginRequired(url: String): Boolean =
        url.contains("login_required") || url.contains("error_number=102100")

    /** EA's implicit flow puts the token in the URL fragment: ...#access_token=XYZ&expires_in=... */
    fun tokenFromUrl(url: String): String? {
        if (url.isBlank()) return null
        val hash = url.substringAfter('#', "")
        val query = url.substringAfter('?', "").substringBefore('#')
        for (chunk in listOf(hash, query)) {
            if (chunk.isBlank()) continue
            for (pair in chunk.split('&')) {
                val name = pair.substringBefore('=', "")
                if (name != "access_token" && name != "token") continue
                val value = pair.substringAfter('=', "").trim()
                if (value.isNotEmpty()) return value
            }
        }
        return null
    }

    /**
     * The view hands back what it read from localStorage and sessionStorage as one JSON object of
     * key to value. A token is worth reporting only if the value looks like one, so a page that
     * stores its whole settings blob does not fill the diagnostics with noise.
     */
    fun tokensFromStorage(json: String): Map<String, String> {
        if (json.isBlank()) return emptyMap()
        val parsed = runCatching {
            Json { ignoreUnknownKeys = true; isLenient = true }
                .parseToJsonElement(json) as? JsonObject
        }.getOrNull() ?: return emptyMap()
        val found = LinkedHashMap<String, String>()
        for ((key, element) in parsed) {
            val value = (element as? JsonPrimitive)?.contentOrNull ?: continue
            val looksLikeToken = key.contains("token", ignoreCase = true) ||
                value.contains("access_token") ||
                value.startsWith("eyJ")
            if (looksLikeToken && value.isNotBlank()) found[key] = value.take(600)
        }
        return found
    }

    /** The cookie names the view came back with, so the card can say what EA set. */
    fun cookieNames(cookies: String): List<String> =
        cookies.split(";").mapNotNull { pair ->
            val name = pair.trim().substringBefore("=", "").trim()
            name.takeIf { it.isNotEmpty() }
        }.distinct()

    /** A short line for the card: what the view actually saw, without dumping secrets on screen. */
    fun describe(url: String, storageKeys: Int, tokenSource: String?): String = buildString {
        append("EA page landed on ")
        append(url.substringBefore('#').take(90).ifBlank { "an empty address" })
        append(", storage keys ")
        append(storageKeys)
        append(if (tokenSource == null) ", no token found" else ", token found in " + tokenSource)
    }
}
