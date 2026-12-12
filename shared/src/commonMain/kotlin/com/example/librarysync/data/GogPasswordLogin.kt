package com.example.librarysync.data

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.isSuccess

/**
 * Signs in to GOG from the app instead of a browser view.
 *
 * GOG's login page is an ordinary Symfony form: the auth page hands out a session cookie and a
 * CSRF token, and `login_check` takes the email, the password and that token. Sending those three
 * as a normal form post is the same request the page makes, and it is not met by Cloudflare the way
 * a WebView load of the page is (checked against the live site).
 *
 * On success GOG answers with a redirect chain that ends on www.gog.com/on_login_success, which
 * sets the `gog-al` session cookie. That cookie string is what the rest of the GOG code uses.
 */
class GogPasswordLogin(
    private val client: HttpClient = createPlatformHttpClient(),
) {
    suspend fun signIn(email: String, password: String): Result<String> = runCatching {
        val cookies = linkedMapOf<String, String>()
        val page = client.get(AUTH_URL) {
            header(HttpHeaders.UserAgent, USER_AGENT)
        }
        collectCookies(page.headers.getAll(HttpHeaders.SetCookie), cookies)
        val body = page.bodyAsText()
        val token = Regex("id=\"login__token\"[^>]*value=\"([^\"]+)\"")
            .find(body)?.groupValues?.get(1)
            ?: throw Exception("GOG's sign-in page did not come back as expected.")

        var location: String? = "https://login.gog.com/login_check"
        var response = client.submitForm(
            url = location!!,
            formParameters = Parameters.build {
                append("login[username]", email.trim())
                append("login[password]", password)
                append("login[_token]", token)
                append("login[login_flow]", "default")
            },
        ) {
            header(HttpHeaders.UserAgent, USER_AGENT)
            header(HttpHeaders.Referrer, AUTH_URL)
            header(HttpHeaders.Cookie, cookieHeader(cookies))
        }
        collectCookies(response.headers.getAll(HttpHeaders.SetCookie), cookies)

        // Follow the sign-in redirects by hand so every Set-Cookie on the way is kept.
        var hops = 0
        while (hops < 6) {
            val next = response.headers[HttpHeaders.Location] ?: break
            location = if (next.startsWith("http")) next else "https://login.gog.com" + next
            response = client.get(location) {
                header(HttpHeaders.UserAgent, USER_AGENT)
                header(HttpHeaders.Cookie, cookieHeader(cookies))
            }
            collectCookies(response.headers.getAll(HttpHeaders.SetCookie), cookies)
            hops++
        }

        if (cookies["gog-al"].isNullOrBlank()) {
            // The redirect chain can be followed by the HTTP client itself, which would hide the
            // cookies set on the way; asking the return page once more settles it.
            val landing = client.get("https://www.gog.com/on_login_success?returnTo=%2Fen%2F") {
                header(HttpHeaders.UserAgent, USER_AGENT)
                header(HttpHeaders.Cookie, cookieHeader(cookies))
            }
            collectCookies(landing.headers.getAll(HttpHeaders.SetCookie), cookies)
        }

        val session = cookies["gog-al"]
        if (session.isNullOrBlank()) {
            throw Exception(
                if (response.status.isSuccess() || hops > 0) {
                    "GOG did not accept that email and password."
                } else {
                    "GOG answered HTTP " + response.status.value + "."
                },
            )
        }
        cookieHeader(cookies)
    }

    private fun collectCookies(headers: List<String>?, into: MutableMap<String, String>) {
        headers.orEmpty().forEach { raw ->
            val pair = raw.substringBefore(';')
            val name = pair.substringBefore('=', "").trim()
            val value = pair.substringAfter('=', "").trim()
            if (name.isNotEmpty() && value.isNotEmpty()) into[name] = value
        }
    }

    private fun cookieHeader(cookies: Map<String, String>): String =
        cookies.entries.joinToString("; ") { it.key + "=" + it.value }

    companion object {
        private const val AUTH_URL =
            "https://login.gog.com/auth?client_id=46755278331571209&response_type=code" +
                "&redirect_uri=https%3A%2F%2Fwww.gog.com%2Fon_login_success%3FreturnTo%3D%2Fen%2F"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
