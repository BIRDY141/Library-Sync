package com.example.librarysync.ui.components

import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * GOG sign-in: the user signs in on gog.com inside a real browser view, and we keep the session
 * cookies it leaves behind. GOG offers no OAuth client for third-party apps, so this is the only
 * route that needs nothing from GOG and no borrowed client credentials.
 *
 * The page has been rendering badly in the view, so the dialog also carries a small on-screen log
 * of load errors, HTTP errors and console messages. A screenshot of it says what the view is
 * failing on instead of leaving us to guess.
 */
@Composable
actual fun GogLoginDialog(
    onDismiss: () -> Unit,
    onGogSignedIn: (cookies: String) -> Unit,
    onError: (String) -> Unit,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    val logLines = remember { mutableStateListOf<String>() }
    val listState = rememberLazyListState()

    fun log(line: String) {
        if (logLines.size > 60) logLines.removeAt(0)
        logLines.add(line)
    }

    LaunchedEffect(logLines.size) {
        if (logLines.isNotEmpty()) listState.animateScrollToItem(logLines.size - 1)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(modifier = Modifier.padding(8.dp).weight(1f)) {
                        ConnectSheetHeader("GOG")
                    }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    // Sign in on the page, then tap Done: that is the completion path.
                    TextButton(
                        onClick = {
                            val cookies = collectGogCookies()
                            if (cookies.isBlank()) {
                                onError("No GOG session found yet. Finish signing in, then tap Done.")
                            } else {
                                onGogSignedIn(cookies)
                            }
                        },
                    ) {
                        Text("Done")
                    }
                }

                AndroidView(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    factory = { context ->
                        WebView(context).apply {
                            // GOG's login page is a normal web app that expects a real browser
                            // viewport. Without the wide-viewport pair it lays out at its own
                            // width and renders as one giant input and one giant button.
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.setSupportZoom(true)
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.setSupportMultipleWindows(false)
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            settings.cacheMode = WebSettings.LOAD_DEFAULT
                            settings.userAgentString = CHROME_MOBILE_USER_AGENT

                            // Third-party cookies first: the sign-in widget runs on its own host.
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            // 0: storefront, 1: the login form, 2: the storefront's own Sign in
                            // button. Cloudflare challenges a cold login.gog.com load, and the
                            // storefront load is the route that already worked on his phone.
                            var stage = 0
                            var signedIn = false

                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String?) {
                                    // Host and path only: a redirect here can carry a one-time code.
                                    log("loaded " + safeUrl(url))
                                    super.onPageFinished(view, url)
                                    val current = url.orEmpty()
                                    if (signedIn) return
                                    if (current.contains("on_login_success") ||
                                        current.contains("login_success")
                                    ) {
                                        signedIn = true
                                    }
                                    if (stage == 0 && current.contains("gog.com") &&
                                        !current.contains("login.gog.com")
                                    ) {
                                        stage = 1
                                        log("storefront loaded, opening the login form")
                                        view.loadUrl(GOG_AUTH_URL)
                                    } else if (stage == 2 && current.contains("gog.com") &&
                                        !current.contains("login.gog.com")
                                    ) {
                                        stage = 3
                                        log("clicking the storefront sign-in button")
                                        view.evaluateJavascript(GOG_CLICK_SIGN_IN_JS, null)
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError,
                                ) {
                                    log(
                                        "ERR " + error.errorCode + " " + safeUrl(request.url?.toString()) +
                                            " " + redactSecrets(error.description?.toString().orEmpty()),
                                    )
                                    super.onReceivedError(view, request, error)
                                }

                                override fun onReceivedHttpError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    errorResponse: WebResourceResponse,
                                ) {
                                    log(
                                        "HTTP " + errorResponse.statusCode + " " +
                                            safeUrl(request.url?.toString()),
                                    )
                                    val host = request.url?.host.orEmpty()
                                    if (errorResponse.statusCode in 400..499 &&
                                        host.contains("login.gog.com") && stage == 1
                                    ) {
                                        // Cloudflare shut the cold form out; go through the
                                        // storefront's own sign-in button instead.
                                        stage = 2
                                        log("login form was challenged, trying the storefront button")
                                        view.loadUrl(GOG_STOREFRONT_URL)
                                    }
                                    super.onReceivedHttpError(view, request, errorResponse)
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                                    log(
                                        "JS " + redactSecrets(message.message().orEmpty()).take(90) +
                                            " @" + message.lineNumber(),
                                    )
                                    return true
                                }
                            }

                            log("opening gog.com")
                            loadUrl(GOG_STOREFRONT_URL)
                            webView = this
                        }
                    },
                    onRelease = { it.destroy() },
                )

                LocalOnlyDisclaimer("GOG")

                if (logLines.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 150.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.padding(8.dp),
                        ) {
                            items(logLines) { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * GOG's login form, as a page the view can open directly.
 *
 * This is the exact URL gog.com itself puts in the login iframe of its storefront menu, with the
 * storefront's own public client id and its own return address. Loaded top level it renders the
 * form immediately (verified in Chrome: social buttons, Email, Password, "Log in now"), so the
 * user gets the form the moment they tap Connect, with no storefront to load first and no SIGN IN
 * button to find. The standalone login.gog.com/login page is a different shell that renders blank.
 *
 * After a successful sign-in GOG returns to www.gog.com/on_login_success, which sets the session
 * cookies on .gog.com - the cookies this dialog then hands to the app.
 */
private const val GOG_AUTH_URL =
    "https://login.gog.com/auth?client_id=46755278331571209&response_type=code" +
        "&redirect_uri=https%3A%2F%2Fwww.gog.com%2Fon_login_success%3FreturnTo%3D%2Fen%2F"

private const val GOG_STOREFRONT_URL = "https://www.gog.com/en/"

/**
 * Clicks the storefront's own sign-in control. The storefront opens its login with the referrer
 * and clearance cookies it already holds, which is the route that worked on his phone.
 */
private const val GOG_CLICK_SIGN_IN_JS =
    "(function(){var els=[].slice.call(document.querySelectorAll('a,button'));" +
        "var t=els.filter(function(e){var s=(e.innerText||e.textContent||'').trim().toLowerCase();" +
        "return s==='sign in'||s==='log in'||s==='login';});" +
        "if(t.length){t[0].click();return 'clicked';}return 'not found';})()"

private const val CHROME_MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0.0.0 Mobile Safari/537.36"


/**
 * The session cookie (gog-al) is set on the .gog.com domain, so reading it for either host returns
 * it. Both are merged and de-duplicated by name because the two hosts can disagree on order.
 */
private fun collectGogCookies(): String {
    val manager = CookieManager.getInstance()
    val seen = LinkedHashMap<String, String>()
    for (host in listOf("https://www.gog.com", "https://embed.gog.com", "https://login.gog.com")) {
        val raw = manager.getCookie(host) ?: continue
        for (pair in raw.split(";")) {
            val trimmed = pair.trim()
            val name = trimmed.substringBefore("=", "")
            if (name.isNotEmpty() && name !in seen) seen[name] = trimmed
        }
    }
    return seen.values.joinToString("; ")
}
