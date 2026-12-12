package com.example.librarysync.data

/**
 * GOG's session cookie is `gog-al`.
 *
 * The browser view leaves other cookies behind too (Cloudflare's clearance cookie, consent
 * preferences), so a cookie string that is merely non-empty is not the same as a signed-in
 * session. Handing those to the app made "Done" look like it did nothing: the sign-in then failed
 * further down with an unrelated error. Done now checks for the one cookie that means signed in.
 */
fun gogSessionCookiePresent(cookies: String): Boolean {
    if (cookies.isBlank()) return false
    return cookies.split(";").any { pair ->
        val trimmed = pair.trim()
        trimmed.substringBefore("=", "").trim() == "gog-al" &&
            trimmed.substringAfter("=", "").trim().isNotEmpty()
    }
}
