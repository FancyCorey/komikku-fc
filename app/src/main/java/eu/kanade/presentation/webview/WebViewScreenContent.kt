package eu.kanade.presentation.webview

import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.stack.mutableStateStackOf
import com.kevinnzou.web.AccompanistWebChromeClient
import com.kevinnzou.web.AccompanistWebViewClient
import com.kevinnzou.web.LoadingState
import com.kevinnzou.web.WebContent
import com.kevinnzou.web.WebView
import com.kevinnzou.web.WebViewNavigator
import com.kevinnzou.web.WebViewState
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.ClearDataConfirmationDialog
import eu.kanade.presentation.components.WarningBanner
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.util.system.getHtml
import eu.kanade.tachiyomi.util.system.isDebugBuildType
import eu.kanade.tachiyomi.util.system.setDefaultSettings
import eu.kanade.tachiyomi.util.system.setUserAgent
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import logcat.LogPriority
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import java.net.URI

// KMK -->
/** Returns true only for ordinary HTTP(S) web URLs accepted by the embedded WebView. */
internal fun isAllowedWebUrl(url: String): Boolean =
    runCatching {
        URI(url).let { uri ->
            uri.scheme?.lowercase() in setOf("http", "https") &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null
        }
    }.getOrDefault(false)
// KMK <--

internal class WebViewWindow(
    webContent: WebContent,
    val navigator: WebViewNavigator,
    initialUrl: String,
    private var popupMessage: Message? = null,
) {
    val state = WebViewState(webContent)
    var url by mutableStateOf(initialUrl)
    private var webView: WebView? = null
    private var mounted = false
    private var retired = false

    fun owns(view: WebView): Boolean = webView === view

    fun mount(create: () -> WebView): WebView {
        check(!retired)
        mounted = true
        webView?.let { return it }
        return create().also { view ->
            webView = view
            val message = popupMessage
            popupMessage = null
            if (message != null) {
                val transport = message.obj as WebView.WebViewTransport
                transport.webView = view
                message.sendToTarget()
            }
        }
    }

    fun release(view: WebView, destroy: (WebView) -> Unit) {
        if (!owns(view)) return
        mounted = false
        if (retired) {
            destroyOwnedView(destroy)
        } else {
            // Switching windows must not load the original URL again on reattachment.
            state.content = WebContent.NavigatorOnly
        }
    }

    fun retire(destroy: (WebView) -> Unit) {
        retired = true
        popupMessage = null
        if (!mounted) destroyOwnedView(destroy)
    }

    private fun destroyOwnedView(destroy: (WebView) -> Unit) {
        val view = webView ?: return
        webView = null
        destroy(view)
    }
}

/** The screen owns retained windows, while AndroidView owns the current mount. */
internal class WebViewWindows(
    root: WebViewWindow,
    private val destroy: (WebView) -> Unit = { view ->
        // AndroidView's release callback can run before the holder finishes detaching.
        Handler(Looper.getMainLooper()).post { view.destroy() }
    },
) {
    private val stack = mutableStateStackOf(root)
    val current: WebViewWindow get() = checkNotNull(stack.lastItemOrNull)
    val hasPopup: Boolean get() = stack.size > 1
    var isActive by mutableStateOf(true)
        private set

    fun push(window: WebViewWindow) {
        if (isActive) stack.push(window)
    }

    fun pop(onVisibleUrlChange: (String) -> Unit): Boolean {
        if (!isActive || !hasPopup) return false
        val popup = current
        stack.pop()
        popup.retire(destroy)
        onVisibleUrlChange(current.url)
        return true
    }

    fun updateUrl(view: WebView, url: String, onVisibleUrlChange: (String) -> Unit) {
        if (!isActive) return
        val window = stack.items.firstOrNull { it.owns(view) } ?: return
        window.url = url
        if (window === current) onVisibleUrlChange(url)
    }

    fun withVisibleUrl(action: (String) -> Unit) {
        if (isActive) action(current.url)
    }

    fun release(window: WebViewWindow, view: WebView) = window.release(view, destroy)

    fun onRendererGone(view: WebView, onExit: () -> Unit) {
        if (isActive && stack.items.any { it.owns(view) }) {
            close()
            onExit()
        }
    }

    fun close() {
        if (!isActive) return
        isActive = false
        stack.items.forEach { it.retire(destroy) }
    }
}

@Composable
fun WebViewScreenContent(
    onNavigateUp: () -> Unit,
    initialTitle: String?,
    url: String,
    defaultUserAgentProvider: () -> String,
    onShare: (String) -> Unit,
    onOpenInBrowser: (String) -> Unit,
    onClearCookies: (String) -> Unit,
    headers: Map<String, String> = emptyMap(),
    onUrlChange: (String) -> Unit = {},
) {
    if (!isAllowedWebUrl(url)) {
        LaunchedEffect(url) { onNavigateUp() }
        return
    }

    val coroutineScope = rememberCoroutineScope()

    val windows = remember {
        WebViewWindows(
            WebViewWindow(
                webContent = WebContent.Url(url = url, additionalHttpHeaders = headers),
                navigator = WebViewNavigator(coroutineScope),
                initialUrl = url,
            ),
        )
    }
    DisposableEffect(windows) {
        onDispose { windows.close() }
    }
    if (!windows.isActive) return

    val currentWindow = windows.current
    val navigator = currentWindow.navigator

    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var showCloudflareHelp by remember { mutableStateOf(false) }

    val headerOrigin = remember(url) { url.toHttpUrlOrNull() }

    val webClient = remember {
        object : AccompanistWebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                url?.let { windows.updateUrl(view, it, onUrlChange) }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (!windows.isActive) return
                super.onPageFinished(view, url)
                if (!windows.current.owns(view)) return
                scope.launch {
                    val html = view.getHtml()
                    if (windows.isActive && windows.current.owns(view)) {
                        showCloudflareHelp = "window._cf_chl_opt" in html || "Ray ID is" in html
                    }
                }
            }

            override fun doUpdateVisitedHistory(
                view: WebView,
                url: String?,
                isReload: Boolean,
            ) {
                super.doUpdateVisitedHistory(view, url, isReload)
                url?.let { windows.updateUrl(view, it, onUrlChange) }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean {
                request ?: return false
                val url = request.url.toString()

                // Reject every non-HTTP(S) scheme, including intent://, file://, javascript:, and
                // scheme-prefix lookalikes such as httpx://. The embedded view must never navigate
                // to an arbitrary Android or local-resource handler.
                if (!isAllowedWebUrl(url)) return true

                // Apply source headers only to a top-level GET at the original origin.
                val target = url.toHttpUrlOrNull()
                if (headers.isEmpty() || view == null || !request.isForMainFrame || request.method != "GET" ||
                    target == null || headerOrigin == null || target.scheme != headerOrigin.scheme ||
                    target.host != headerOrigin.host || target.port != headerOrigin.port
                ) {
                    return false
                }

                if (url != view.url) {
                    view.loadUrl(url, headers)
                    return true
                }

                return false
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                windows.onRendererGone(view) {
                    logcat(LogPriority.ERROR) {
                        "WebView renderer gone: crashed=${detail.didCrash()}, " +
                            "priority=${detail.rendererPriorityAtExit()}"
                    }
                    view.context.toast(MR.strings.information_webview_crashed, Toast.LENGTH_LONG)
                    onNavigateUp()
                }
                return true
            }
        }
    }

    val webChromeClient = remember {
        object : AccompanistWebChromeClient() {
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message,
            ): Boolean {
                // if it wasn't initiated by a user gesture, we should ignore it like a normal browser would
                if (isUserGesture && windows.isActive && windows.current.owns(view)) {
                    windows.push(
                        WebViewWindow(
                            webContent = WebContent.NavigatorOnly,
                            navigator = WebViewNavigator(coroutineScope),
                            initialUrl = windows.current.url,
                            popupMessage = resultMsg,
                        ),
                    )
                    return true
                }
                return false
            }

            override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                if (!windows.isActive) {
                    result.confirm()
                    return true
                }
                return super.onJsAlert(view, url, message, result)
            }

            override fun onJsConfirm(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
                if (!windows.isActive) {
                    result.cancel()
                    return true
                }
                return super.onJsConfirm(view, url, message, result)
            }

            override fun onJsPrompt(
                view: WebView,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult,
            ): Boolean {
                if (!windows.isActive) {
                    result.cancel()
                    return true
                }
                return super.onJsPrompt(view, url, message, defaultValue, result)
            }
        }
    }

    val popState = remember<() -> Unit> {
        {
            if (!windows.pop(onUrlChange) && windows.isActive) {
                onNavigateUp()
            }
        }
    }

    BackHandler(windows.hasPopup, popState)

    // KMK -->
    var cookiesUrl by remember { mutableStateOf<HttpUrl?>(null) }
    cookiesUrl?.let { target ->
        ClearDataConfirmationDialog(
            title = stringResource(MR.strings.pref_clear_cookies),
            message = stringResource(KMR.strings.clear_site_cookies_message, target.host),
            onDismissRequest = { cookiesUrl = null },
            onClear = { onClearCookies(target.toString()) },
        )
    }
    // KMK <--

    Scaffold(
        topBar = {
            Box {
                Column {
                    AppBar(
                        title = currentWindow.state.pageTitle ?: initialTitle,
                        subtitle = currentWindow.url,
                        navigateUp = onNavigateUp,
                        navigationIcon = Icons.Outlined.Close,
                        actions = {
                            AppBarActions(
                                persistentListOf(
                                    AppBar.Action(
                                        title = stringResource(MR.strings.action_webview_back),
                                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                        onClick = {
                                            if (navigator.canGoBack) {
                                                navigator.navigateBack()
                                            }
                                        },
                                        enabled = navigator.canGoBack,
                                    ),
                                    AppBar.Action(
                                        title = stringResource(MR.strings.action_webview_forward),
                                        icon = Icons.AutoMirrored.Outlined.ArrowForward,
                                        onClick = {
                                            if (navigator.canGoForward) {
                                                navigator.navigateForward()
                                            }
                                        },
                                        enabled = navigator.canGoForward,
                                    ),
                                    AppBar.OverflowAction(
                                        title = stringResource(MR.strings.action_webview_refresh),
                                        onClick = { navigator.reload() },
                                    ),
                                    AppBar.OverflowAction(
                                        title = stringResource(MR.strings.action_share),
                                        onClick = { windows.withVisibleUrl(onShare) },
                                    ),
                                    AppBar.OverflowAction(
                                        title = stringResource(MR.strings.action_open_in_browser),
                                        onClick = { windows.withVisibleUrl(onOpenInBrowser) },
                                    ),
                                    AppBar.OverflowAction(
                                        title = stringResource(MR.strings.pref_clear_cookies),
                                        onClick = { windows.withVisibleUrl { cookiesUrl = it.toHttpUrlOrNull() } },
                                    ),
                                ).builder().apply {
                                    if (windows.hasPopup) {
                                        add(
                                            0,
                                            AppBar.Action(
                                                title = stringResource(MR.strings.action_webview_close_tab),
                                                icon = ImageVector.vectorResource(R.drawable.ic_tab_close_24px),
                                                onClick = popState,
                                            ),
                                        )
                                    }
                                }.build(),
                            )
                        },
                    )

                    if (showCloudflareHelp) {
                        Surface(
                            modifier = Modifier.padding(8.dp),
                        ) {
                            WarningBanner(
                                textRes = MR.strings.information_cloudflare_help,
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable {
                                        uriHandler.openUri(
                                            "https://komikku-app.github.io/docs/guides/troubleshooting/#cloudflare",
                                        )
                                    },
                            )
                        }
                    }
                }
                when (val loadingState = currentWindow.state.loadingState) {
                    is LoadingState.Initializing -> LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter),
                    )
                    is LoadingState.Loading -> LinearProgressIndicator(
                        progress = { loadingState.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter),
                    )
                    else -> {}
                }
            }
        },
    ) { contentPadding ->
        // We need to key the WebView composable to the window object since simply updating the WebView composable will
        // not cause it to re-invoke the WebView factory and render the new current window's WebView. This lets us
        // completely reset the WebView composable when the current window switches.
        key(currentWindow) {
            WebView(
                state = currentWindow.state,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
                navigator = navigator,
                onCreated = { webView ->
                    webView.setDefaultSettings()

                    // Debug mode (chrome://inspect/#devices)
                    if (isDebugBuildType &&
                        0 != webView.context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE
                    ) {
                        WebView.setWebContentsDebuggingEnabled(true)
                    }

                    // KMK -->
                    // Some callers provide headers directly, so match the user-agent name case-insensitively.
                    val userAgent = headers.entries.firstOrNull { it.key.equals("user-agent", ignoreCase = true) }?.value
                    webView.setUserAgent(userAgent ?: defaultUserAgentProvider())
                    // KMK <--
                },
                onDispose = { webView -> windows.release(currentWindow, webView) },
                client = webClient,
                chromeClient = webChromeClient,
                factory = { context -> currentWindow.mount { WebView(context) } },
            )
        }
    }
}
