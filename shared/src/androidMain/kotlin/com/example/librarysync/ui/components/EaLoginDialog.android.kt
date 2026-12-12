package com.example.librarysync.ui.components

import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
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
import com.example.librarysync.data.EaRepository
import com.example.librarysync.data.EaTokenProbe

/**
 * EA's sign-in page, in a browser view set up to look like Chrome.
 *
 * This is the experiment, and it is built to answer rather than to please: it loads EA's own page,
 * lets their JavaScript run, and on Done it reads the address the page landed on, the page's own
 * storage and the cookies EA set. What comes back decides whether EA can be done without shipping
 * their client identity.
 */
@Composable
actual fun EaLoginDialog(
    diagnostic: String?,
    onDismiss: () -> Unit,
    onEvidence: (url: String, storageJson: String, cookies: String) -> Unit,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var currentUrl by remember { mutableStateOf("") }
    var captureMode by remember { mutableStateOf(false) }
    // Close from inside the view too, the way back does, so the tab cannot outlive the token.
    var closing by remember { mutableStateOf(false) }
    if (closing) return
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
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(modifier = Modifier.padding(8.dp).weight(1f)) {
                        ConnectSheetHeader("EA")
                    }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(
                        onClick = {
                            statusText = "Reading what EA's page left behind..."
                            CookieManager.getInstance().flush()
                            val cookies = readEaCookies()
                            val view = webView
                            if (view == null) {
                                statusText = "EA's page has not loaded yet."
                            } else {
                                view.evaluateJavascript(PROBE_JS) { raw ->
                                    val storage = unquoteJs(raw)
                                    val storageHasToken = storage.trim().let {
                                        it.length > 2 && it != "{}"
                                    }
                                    if (currentUrl.contains("access_token") || storageHasToken) {
                                        statusText = "Sent what the page left behind."
                                        onEvidence(currentUrl, storage, cookies)
                                    } else {
                                        // Nothing in the page. Ask EA for a token the same way
                                        // EA's own site does, and catch what comes back.
                                        captureMode = true
                                        statusText = "Asking EA for a token the way EA's own site does..."
                                        view.loadUrl(EaTokenProbe.AUTH_URL)
                                    }
                                }
                            }
                        },
                    ) { Text("Done") }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "Sign in on EA's own page above, then tap Done. This build is " +
                            "testing whether EA lets an outside app finish a sign-in at all.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                // The card is behind this sheet, so the outcome is shown here too: he should not
                // have to close anything to find out what EA said.
                (diagnostic ?: statusText)?.let { line ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                    ) {
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }

                AndroidView(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    factory = { context ->
                        WebView(context).apply {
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
                            settings.userAgentString = EaRepository.USER_AGENT
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            CookieManager.getInstance().flush()

                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String?) {
                                    val landed = url.orEmpty()
                                    currentUrl = landed
                                    if (captureMode) {
                                        view.evaluateJavascript("location.href") { raw ->
                                            val href = unquoteJs(raw)
                                            if (href.contains("access_token")) {
                                                log("EA handed a token back")
                                                statusText = "EA handed a token back."
                                                closing = true
                                                onDismiss()
                                                onEvidence(href, "", readEaCookies())
                                            } else {
                                                val fragment = href.substringAfter('#', "")
                                                statusText = if (fragment.isBlank()) {
                                                    "EA answered the token request without a token."
                                                } else {
                                                    "EA answered: " + fragment.take(120)
                                                }
                                            }
                                        }
                                    }
                                    // The fragment carries the token in EA's implicit flow, so the
                                    // address is logged without its fragment.
                                    log("loaded " + landed.substringBefore('#'))
                                    if (landed.contains("access_token")) {
                                        log("address carries an access_token")
                                    }
                                    super.onPageFinished(view, url)
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: android.webkit.WebResourceError,
                                ) {
                                    log(
                                        "ERR " + error.errorCode + " " +
                                            request.url?.toString()?.substringBefore('#').orEmpty(),
                                    )
                                    super.onReceivedError(view, request, error)
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                                    log("JS " + message.message().orEmpty().take(90))
                                    return true
                                }
                            }

                            log("opening EA's sign-in page")
                            // EA's real sign-in surface: HTTP 200, and the HTML carries the email
                            // and password inputs. www.ea.com/login is a dead address that answers
                            // a 404 page, which is what the first experiment build opened.
                            loadUrl(
                                "https://myaccount.ea.com/cp-ui/security/index",
                                mapOf(
                                    "Accept-Language" to "en-US,en;q=0.9",
                                    "Sec-CH-UA" to EA_CHROME_SEC_CH_UA,
                                    "Sec-CH-UA-Mobile" to "?1",
                                    "Sec-CH-UA-Platform" to "\"Android\"",
                                ),
                            )
                            webView = this
                        }
                    },
                    onRelease = { it.destroy() },
                )

                LocalOnlyDisclaimer("EA")

                if (logLines.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 130.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        LazyColumn(state = listState, modifier = Modifier.padding(8.dp)) {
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

/** Reads every cookie EA could have set, from each host the flow touches. */
private fun readEaCookies(): String {
    val manager = CookieManager.getInstance()
    val seen = LinkedHashMap<String, String>()
    for (host in listOf(
        "https://www.ea.com",
        "https://ea.com",
        "https://signin.ea.com",
        "https://accounts.ea.com",
    )) {
        val raw = manager.getCookie(host) ?: continue
        for (pair in raw.split(";")) {
            val trimmed = pair.trim()
            val name = trimmed.substringBefore("=", "")
            if (name.isNotEmpty() && name !in seen) seen[name] = trimmed
        }
    }
    return seen.values.joinToString("; ")
}

/** Reports storage keys and any value that looks like a token, as one JSON object. */
private const val PROBE_JS =
    "(function(){var o={};try{for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);" +
        "var v=localStorage.getItem(k)||'';if(/token/i.test(k)||v.indexOf('access_token')>=0)" +
        "o[k]=v.slice(0,600);}}catch(e){o['localStorageError']=String(e).slice(0,80);}" +
        "try{for(var i=0;i<sessionStorage.length;i++){var k=sessionStorage.key(i);" +
        "var v=sessionStorage.getItem(k)||'';if(/token/i.test(k)||v.indexOf('access_token')>=0)" +
        "o['session:'+k]=v.slice(0,600);}}catch(e){o['sessionStorageError']=String(e).slice(0,80);}" +
        "return JSON.stringify(o);})()"

private const val EA_CHROME_SEC_CH_UA =
    "\"Chromium\";v=\"131\", \"Google Chrome\";v=\"131\", \"Not_A Brand\";v=\"24\""

/** evaluateJavascript hands back a JSON string literal; unwrap it so the app sees the object. */
private fun unquoteJs(raw: String?): String {
    val value = raw.orEmpty().trim()
    if (value.length >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
        return value.substring(1, value.length - 1)
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }
    return value
}
