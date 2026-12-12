package com.example.librarysync.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.librarysync.data.SteamRepository
import com.example.librarysync.domain.model.SteamLoginResult
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private const val TAG = "SteamWebView"

/**
 * Installs a capture-phase submit guard so Steam's unhydrated SSR `<form>` can never
 * trigger a default HTML GET reload (which blanks username/password fields), and reports
 * `'ready'` once Steam's React bundle (`window.SSR.reactRoot`) has hydrated or on non-SSR pages.
 */
private val STEAM_HYDRATION_CHECK_JS = """
    (function() {
      try {
        if (!window.__librarySyncSubmitGuardInstalled) {
          window.__librarySyncSubmitGuardInstalled = true;
          window.addEventListener('submit', function(e) {
            var form = e.target;
            var actionAttr = (form && form.getAttribute) ? form.getAttribute('action') : null;
            if (window.SSR && window.SSR.clientAssets && !window.SSR.reactRoot && (!actionAttr || actionAttr === '')) {
              e.preventDefault();
              e.stopPropagation();
              return false;
            }
          }, true);
        }
        if (document.readyState === 'loading') {
          return 'loading';
        }
        if (window.SSR && window.SSR.clientAssets && !window.SSR.reactRoot) {
          return 'hydrating';
        }
        // On classic non-React OpenID confirmation pages (/openid/login), display "Library Sync"
        // in visible text nodes while leaving hidden OpenID form inputs untouched.
        if (!window.SSR && document.body && location.pathname.indexOf('/openid/') === 0) {
          var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null);
          var textNode;
          while ((textNode = walker.nextNode())) {
            var parentTag = textNode.parentNode && textNode.parentNode.nodeName;
            if (parentTag !== 'SCRIPT' && parentTag !== 'STYLE' && parentTag !== 'NOSCRIPT' &&
                textNode.nodeValue && textNode.nodeValue.indexOf('librarysync.local') !== -1) {
              textNode.nodeValue = textNode.nodeValue.replace(/librarysync\.local/gi, 'Library Sync');
            }
          }
        }
        return 'ready';
      } catch (err) {
        return 'ready';
      }
    })();
""".trimIndent()

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
actual fun SteamLoginDialog(
    onDismiss: () -> Unit,
    onSteamSignedIn: (SteamLoginResult) -> Unit,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentOnSignedIn by rememberUpdatedState(onSteamSignedIn)
    val currentOnError by rememberUpdatedState(onError)

    val openIdUrl = remember { SteamRepository.buildOpenIdLoginUrl() }
    val completedRef = remember { AtomicBoolean(false) }
    val redirectedAfterLoginRef = remember { AtomicBoolean(false) }

    var currentHost by remember { mutableStateOf("steamcommunity.com") }
    var loadProgress by remember { mutableIntStateOf(10) }
    var isPageFinished by remember { mutableStateOf(false) }
    var isHydrated by remember { mutableStateOf(false) }
    var hydrationCheckEpoch by remember { mutableIntStateOf(0) }

    fun collectSteamCookies(cookieManager: CookieManager): String? {
        runCatching { cookieManager.flush() }
        val urls = listOf(
            "https://steamcommunity.com",
            "https://steamcommunity.com/",
            "https://store.steampowered.com",
            "https://login.steampowered.com",
        )
        val merged = linkedMapOf<String, String>()
        urls.forEach { domainUrl ->
            val raw = runCatching { cookieManager.getCookie(domainUrl) }.getOrNull().orEmpty()
            raw.split(";").forEach { segment ->
                val trimmed = segment.trim()
                val eqIdx = trimmed.indexOf('=')
                if (eqIdx > 0) {
                    val name = trimmed.substring(0, eqIdx).trim()
                    val value = trimmed.substring(eqIdx + 1).trim()
                    if (value.isNotEmpty() && !value.equals("deleted", ignoreCase = true)) {
                        // Prefer steamcommunity.com cookies first
                        if (name !in merged) {
                            merged[name] = "$name=$value"
                        }
                    }
                }
            }
        }
        return merged.values.joinToString("; ").takeIf { it.isNotBlank() }
    }

    fun handlePotentialCallback(url: String, cookieManager: CookieManager): Boolean {
        if (!url.startsWith(SteamRepository.DEFAULT_OPENID_RETURN_TO, ignoreCase = true)) {
            return false
        }
        if (completedRef.get()) return true

        val parsedUri = runCatching { Uri.parse(url) }.getOrNull()
        val mode = parsedUri?.getQueryParameter("openid.mode")
        if (mode == "cancel") {
            if (completedRef.compareAndSet(false, true)) {
                currentOnDismiss()
            }
            return true
        }

        val mergedCookies = collectSteamCookies(cookieManager)
        val loginResult = SteamRepository.parseOpenIdCallbackUrl(
            callbackUrl = url,
            communityCookies = mergedCookies,
        )
        if (loginResult != null) {
            if (completedRef.compareAndSet(false, true)) {
                Log.d(
                    TAG,
                    "Steam OpenID callback captured for ${loginResult.steamId64} (hasToken=${!loginResult.accessToken.isNullOrBlank()})",
                )
                currentOnSignedIn(loginResult)
            }
        } else if (completedRef.compareAndSet(false, true)) {
            currentOnError("Steam did not return a valid OpenID login response. Please try again.")
        }
        return true
    }

    val webView = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            isFocusable = true
            isFocusableInTouchMode = true

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                @Suppress("DEPRECATION")
                databaseEnabled = true
                javaScriptCanOpenWindowsAutomatically = true
                loadsImagesAutomatically = true
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                setSupportMultipleWindows(false)
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT

                // Strip Android WebView "; wv" markers so Steam serves standard Chrome Mobile behavior
                val defaultUa = userAgentString.orEmpty()
                userAgentString = defaultUa
                    .replace("; wv)", ")")
                    .replace("; wv;", ";")
                    .replace(Regex("""Version/\d+\.\d+\s*"""), "")
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loadProgress = newProgress
                }

                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    if (consoleMessage != null) {
                        val msg = redactSecrets(consoleMessage.message().orEmpty()) +
                            " (" + safeUrl(consoleMessage.sourceId()) + ":" + consoleMessage.lineNumber() + ")"
                        if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                            Log.w(TAG, "JS Error: $msg")
                        } else {
                            Log.d(TAG, "JS: $msg")
                        }
                    }
                    return super.onConsoleMessage(consoleMessage)
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val targetUrl = request?.url?.toString() ?: return false
                    if (handlePotentialCallback(targetUrl, cookieManager)) {
                        return true
                    }
                    // Block non-http(s) external deep links like steam://openurl so login stays in WebView
                    val scheme = request.url?.scheme?.lowercase()
                    if (scheme != null && scheme != "https" && scheme != "http") {
                        return true
                    }
                    return false
                }

                @Deprecated("Deprecated in Android SDK")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    val targetUrl = url ?: return false
                    if (handlePotentialCallback(targetUrl, cookieManager)) {
                        return true
                    }
                    if (!targetUrl.startsWith("https://", ignoreCase = true) &&
                        !targetUrl.startsWith("http://", ignoreCase = true)
                    ) {
                        return true
                    }
                    return false
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    val activeUrl = url.orEmpty()
                    if (handlePotentialCallback(activeUrl, cookieManager)) {
                        view?.stopLoading()
                        return
                    }
                    runCatching { Uri.parse(activeUrl).host }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { currentHost = it }

                    isPageFinished = false
                    isHydrated = false
                    hydrationCheckEpoch++
                    view?.evaluateJavascript(STEAM_HYDRATION_CHECK_JS, null)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    val activeUrl = url.orEmpty()
                    if (handlePotentialCallback(activeUrl, cookieManager)) {
                        return
                    }
                    isPageFinished = true
                    hydrationCheckEpoch++

                    // If Steam signed the user in and redirected to Steam Community home/profile
                    // instead of returning to /openid/login, bounce back to OpenID confirmation automatically.
                    val cookies = collectSteamCookies(cookieManager)
                    val hasSteamToken = !SteamRepository.extractAccessTokenFromCookies(cookies).isNullOrBlank()
                    val isCommunityPage = activeUrl.contains("steamcommunity.com", ignoreCase = true)
                    val isOpenIdOrLogin = activeUrl.contains("/openid/", ignoreCase = true) ||
                        activeUrl.contains("/login", ignoreCase = true)
                    if (hasSteamToken && isCommunityPage && !isOpenIdOrLogin &&
                        redirectedAfterLoginRef.compareAndSet(false, true)
                    ) {
                        Log.d(TAG, "Authenticated cookie detected on " + safeUrl(activeUrl) + "; redirecting back to OpenID flow")
                        view?.loadUrl(openIdUrl)
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    if (request?.isForMainFrame == true) {
                        val failingUrl = request.url?.toString().orEmpty()
                        if (failingUrl.startsWith(SteamRepository.DEFAULT_OPENID_RETURN_TO, ignoreCase = true)) {
                            return
                        }
                        Log.w(TAG, "Main frame WebView error on $failingUrl: ${error?.description}")
                    }
                }
            }

            loadUrl(openIdUrl)
        }
    }

    // Poll Steam's React SSR hydration status so the login form becomes interactive only after React attaches
    LaunchedEffect(hydrationCheckEpoch, isPageFinished) {
        var elapsedMs = 0L
        while (isActive && !isHydrated) {
            webView.evaluateJavascript(STEAM_HYDRATION_CHECK_JS) { rawResult ->
                val normalized = rawResult?.trim()?.trim('"')
                if (normalized == "ready" && isPageFinished) {
                    if (!isHydrated) {
                        Log.d(TAG, "Steam webpage interactive & hydrated")
                        isHydrated = true
                    }
                }
            }
            if (isHydrated) break
            delay(220.milliseconds)
            elapsedMs += 220L
            // Safety fallback after 8 seconds on very slow networks
            if (isPageFinished && elapsedMs >= 8_000L) {
                Log.w(TAG, "Hydration wait timed out after 8s; revealing page with submit guard active")
                isHydrated = true
                break
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            runCatching {
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    BackHandler {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            currentOnDismiss()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = "Connect Steam",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = currentHost,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = currentOnDismiss) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close Steam sign-in",
                                )
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = {
                                    isPageFinished = false
                                    isHydrated = false
                                    redirectedAfterLoginRef.set(false)
                                    hydrationCheckEpoch++
                                    webView.loadUrl(openIdUrl)
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Reload Steam sign-in page",
                                )
                            }
                        },
                    )

                    if (loadProgress < 100 || !isHydrated) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                AndroidView(
                    factory = { webView },
                    modifier = Modifier.fillMaxSize(),
                )

                AnimatedVisibility(
                    visible = !isHydrated,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ContainedLoadingIndicator()
                            Text(
                                text = "Loading official Steam sign-in...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
