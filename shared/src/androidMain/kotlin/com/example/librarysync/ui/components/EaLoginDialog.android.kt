package com.example.librarysync.ui.components

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * EA sign-in.
 *
 * EA's own login page is opened in the view, and when it finishes EA redirects to
 * nucleus:rest#access_token=... - a custom scheme, so the token arrives in the URL and the app
 * never handles the password. Verified against the flow the open source EA integrations use:
 * accounts.ea.com/connect/auth with client_id ORIGIN_JS_SDK, response_type=token,
 * redirect_uri=nucleus:rest.
 */
@Composable
actual fun EaLoginDialog(
    onDismiss: () -> Unit,
    onEaSignedIn: (accessToken: String) -> Unit,
    onError: (String) -> Unit,
) {
    var finished by remember { mutableStateOf(false) }
    val logLines = remember { mutableStateListOf<String>() }
    val listState = rememberLazyListState()

    fun log(line: String) {
        if (logLines.size > 40) logLines.removeAt(0)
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
                    Text(
                        text = "Sign in to EA",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(8.dp).weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(
                        onClick = {
                            if (!finished) onError("Not signed in yet. Finish signing in to EA first.")
                        },
                    ) {
                        Text("Done")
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
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            settings.userAgentString = EA_CHROME_USER_AGENT
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): Boolean {
                                    val url = request.url?.toString().orEmpty()
                                    if (url.startsWith("nucleus:rest", ignoreCase = true)) {
                                        val token = tokenFromRedirect(url)
                                        if (token != null) {
                                            // Say that a token arrived, never what it is.
                                            log("token received (" + token.length + " chars)")
                                            finished = true
                                            onEaSignedIn(token)
                                        } else {
                                            log("redirect arrived without a token")
                                            onError("EA returned without a token. Try signing in again.")
                                        }
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    log("loaded " + safeUrl(url))
                                    super.onPageFinished(view, url)
                                }
                            }

                            log("opening accounts.ea.com")
                            loadUrl(EA_AUTH_URL)
                        }
                    },
                    onRelease = { it.destroy() },
                )

                if (logLines.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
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

private const val EA_AUTH_URL =
    "https://accounts.ea.com/connect/auth?client_id=ORIGIN_JS_SDK&response_type=token" +
        "&redirect_uri=nucleus:rest&prompt=login&locale=en_US"

private const val EA_CHROME_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0.0.0 Mobile Safari/537.36"

/** nucleus:rest#access_token=...&token_type=Bearer&expires_in=... */
internal fun tokenFromRedirect(url: String): String? {
    val fragment = url.substringAfter('#', "")
    if (fragment.isBlank()) return null
    return fragment.split("&")
        .map { it.split("=", limit = 2) }
        .firstOrNull { it.size == 2 && it[0] == "access_token" }
        ?.get(1)
        ?.takeIf { it.isNotBlank() }
}
