package app.dualdeck.hanjm.ui

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.webkit.SafeBrowsingResponse
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import java.net.URI
import java.util.concurrent.atomic.AtomicLong

internal const val HANIME_HOME_URL = "https://hanime1.me/"
private const val HANIME_HOST = "hanime1.me"
private const val HANIME_WWW_HOST = "www.hanime1.me"
internal const val HANIME_RESUME_TITLE_MAX_CODE_POINTS = 120

internal object HanimeWebViewDebugFixtures {
    @Volatile
    var interceptRequest: ((WebResourceRequest) -> WebResourceResponse)? = null
}

internal class HanimeWebViewEvents {
    private val navigationVersion = AtomicLong()

    var onProgress: (Int) -> Unit = {}
    var onUrlChanged: (String) -> Unit = {}
    var onTitleChanged: (WebView, String, String?) -> Unit = { _, _, _ -> }
    var onNavigationBlocked: (String) -> Unit = {}
    var onLoadError: () -> Unit = {}
    var onFullscreenChanged: (Boolean) -> Unit = {}
    var onRenderProcessGone: (WebView) -> Unit = {}
    var exitFullscreen: (() -> Unit)? = null

    fun markNavigationIntent() {
        navigationVersion.incrementAndGet()
    }

    fun navigationVersion(): Long = navigationVersion.get()
}

private class ManagedHanimeWebView(context: Context) : WebView(context) {
    private val destroyGate = OneShotGate()

    override fun destroy() {
        if (!destroyGate.claim()) return
        runCatching { stopLoading() }
        runCatching { (parent as? ViewGroup)?.removeView(this) }
        super.destroy()
    }
}

internal class OneShotGate {
    private var claimed = false

    fun claim(): Boolean {
        if (claimed) return false
        claimed = true
        return true
    }
}

internal fun destroyHanimeWebView(webView: WebView) {
    runCatching { webView.destroy() }
}

internal fun isAllowedHanimeNavigation(rawUrl: String): Boolean {
    return try {
        val uri = URI(rawUrl)
        val host = uri.host?.lowercase() ?: return false
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.userInfo == null &&
            (host == HANIME_HOST || host == "www.$HANIME_HOST")
    } catch (_: Exception) {
        false
    }
}

internal fun isSafeExternalBrowserUrl(rawUrl: String): Boolean {
    return try {
        val uri = URI(rawUrl)
        val host = uri.host?.lowercase() ?: return false
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.userInfo == null &&
            host != HANIME_HOST &&
            host != HANIME_WWW_HOST
    } catch (_: Exception) {
        false
    }
}

internal fun hanimeResumeUrl(rawUrl: String?): String {
    return rawUrl
        ?.takeIf(::isAllowedHanimeNavigation)
        ?: HANIME_HOME_URL
}

internal fun sanitizeHanimeResumeTitle(title: String?): String? {
    if (title == null) return null
    val normalized = StringBuilder(minOf(title.length, HANIME_RESUME_TITLE_MAX_CODE_POINTS))
    var pendingSpace = false
    var offset = 0
    var inspectedCodePointCount = 0
    var codePointCount = 0
    while (
        offset < title.length &&
        inspectedCodePointCount < HANIME_RESUME_TITLE_MAX_CODE_POINTS &&
        codePointCount < HANIME_RESUME_TITLE_MAX_CODE_POINTS
    ) {
        val codePoint = title.codePointAt(offset)
        offset += Character.charCount(codePoint)
        inspectedCodePointCount++
        val type = Character.getType(codePoint)
        when {
            Character.isWhitespace(codePoint) ||
                Character.isSpaceChar(codePoint) ||
                Character.isISOControl(codePoint) -> {
                pendingSpace = normalized.isNotEmpty()
            }
            type == Character.FORMAT.toInt() ||
                type == Character.SURROGATE.toInt() -> Unit
            else -> {
                if (
                    pendingSpace &&
                    codePointCount < HANIME_RESUME_TITLE_MAX_CODE_POINTS - 1
                ) {
                    normalized.append(' ')
                    codePointCount++
                }
                pendingSpace = false
                normalized.appendCodePoint(codePoint)
                codePointCount++
            }
        }
    }
    return normalized.takeIf { it.isNotEmpty() }?.toString()
}

internal fun hanimeResumeTitleForUrl(
    title: String?,
    titleUrl: String?,
    resumeUrl: String?
): String? {
    if (
        titleUrl == null ||
        resumeUrl == null ||
        titleUrl != resumeUrl ||
        !isAllowedHanimeNavigation(titleUrl)
    ) {
        return null
    }
    return sanitizeHanimeResumeTitle(title)
}

internal fun hanimeRendererRecoveryUrl(
    rendererUrl: String?,
    lastKnownUrl: String?
): String {
    return rendererUrl
        ?.takeIf(::isAllowedHanimeNavigation)
        ?: hanimeResumeUrl(lastKnownUrl)
}

internal fun shouldReloadHanimeHomeAfterDataClear(
    isCurrentWebView: Boolean,
    navigationVersionAtClear: Long,
    currentNavigationVersion: Long,
    urlAtClear: String?,
    currentUrl: String?
): Boolean =
    isCurrentWebView &&
        navigationVersionAtClear == currentNavigationVersion &&
        urlAtClear == currentUrl

@Composable
internal fun HanimeScreen(
    modifier: Modifier = Modifier,
    existingWebView: WebView?,
    onWebViewCreated: (WebView) -> Unit,
    events: HanimeWebViewEvents,
    initialUrl: String,
    rendererRecoveryPending: Boolean,
    onRendererRecoveryNoticeShown: () -> Unit,
    onExitWebsite: () -> Unit,
    onCurrentUrlChanged: (String) -> Unit,
    onTitleChanged: (WebView, String, String?) -> Unit,
    onFullscreenChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var progress by remember(existingWebView) {
        mutableFloatStateOf((existingWebView?.progress ?: 0) / 100f)
    }
    var currentUrl by remember(existingWebView) {
        mutableStateOf(
            existingWebView?.url
                ?.takeUnless { it.isBlank() || it == "about:blank" }
                ?: hanimeResumeUrl(initialUrl)
        )
    }
    val webView = remember(existingWebView) {
        existingWebView ?: createHanimeWebView(context, events)
    }
    val currentOnTitleChanged by rememberUpdatedState(onTitleChanged)
    SideEffect {
        if (existingWebView !== webView) onWebViewCreated(webView)
    }

    DisposableEffect(webView, events) {
        events.onProgress = { progress = it / 100f }
        events.onUrlChanged = {
            currentUrl = it
            onCurrentUrlChanged(it)
        }
        events.onTitleChanged = { source, url, title ->
            currentOnTitleChanged(source, url, title)
        }
        events.onNavigationBlocked = { rawUrl ->
            val externalUrl = rawUrl.takeIf(::isSafeExternalBrowserUrl)
            scope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = if (externalUrl == null) {
                        "已阻止不安全的网页跳转"
                    } else {
                        "已阻止外站在应用内打开"
                    },
                    actionLabel = externalUrl?.let { "浏览器打开" },
                    withDismissAction = externalUrl != null,
                    duration = SnackbarDuration.Long
                )
                if (result == SnackbarResult.ActionPerformed && externalUrl != null) {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(externalUrl))
                                .addCategory(Intent.CATEGORY_BROWSABLE)
                        )
                    }.onFailure {
                        snackbarHostState.showSnackbar("无法打开系统浏览器")
                    }
                }
            }
        }
        events.onLoadError = {
            scope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = "网页加载失败，请检查网络后重试",
                    actionLabel = "重试",
                    withDismissAction = true,
                    duration = SnackbarDuration.Long
                )
                if (result == SnackbarResult.ActionPerformed) {
                    events.markNavigationIntent()
                    runCatching { webView.reload() }
                }
            }
        }
        events.onFullscreenChanged = onFullscreenChanged
        onDispose {
            events.onProgress = {}
            events.onUrlChanged = {}
            events.onTitleChanged = { _, _, _ -> }
            events.onNavigationBlocked = {}
            events.onLoadError = {}
            events.onFullscreenChanged = {}
        }
    }

    LaunchedEffect(rendererRecoveryPending) {
        if (rendererRecoveryPending) {
            snackbarHostState.showSnackbar("视频页面异常退出，正在重新载入")
            onRendererRecoveryNoticeShown()
        }
    }

    LaunchedEffect(webView) {
        if (webView.url.isNullOrBlank() || webView.url == "about:blank") {
            events.markNavigationIntent()
            webView.loadUrl(hanimeResumeUrl(initialUrl))
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onExitWebsite) {
                Icon(Icons.Default.Close, contentDescription = "退出网页模式")
            }
            Text(
                "网页模式",
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp, top = 14.dp),
                style = MaterialTheme.typography.titleMedium
            )
            IconButton(
                onClick = {
                    events.markNavigationIntent()
                    webView.goBack()
                },
                enabled = webView.canGoBack()
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "网页后退")
            }
            IconButton(
                onClick = {
                    events.markNavigationIntent()
                    webView.goForward()
                },
                enabled = webView.canGoForward()
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "网页前进")
            }
            IconButton(
                onClick = {
                    events.markNavigationIntent()
                    webView.loadUrl(HANIME_HOME_URL)
                }
            ) {
                Icon(Icons.Default.Home, contentDescription = "Hanime 首页")
            }
            IconButton(
                onClick = {
                    events.markNavigationIntent()
                    webView.reload()
                },
                enabled = webView.url != null
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
            IconButton(
                onClick = {
                    val safeUrl = currentUrl.takeIf(::isAllowedHanimeNavigation) ?: HANIME_HOME_URL
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
                    }.onFailure {
                        scope.launch { snackbarHostState.showSnackbar("无法打开系统浏览器") }
                    }
                }
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "系统浏览器打开")
            }
        }
        if (progress in 0.01f..0.99f) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
        ) {
            key(webView) {
                AndroidView(
                    factory = { webView },
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                )
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createHanimeWebView(
    context: Context,
    events: HanimeWebViewEvents
): WebView {
    val fullscreen = HanimeFullscreenController(context, events)
    events.exitFullscreen = fullscreen::exit

    return ManagedHanimeWebView(context).apply {
        settings.apply {
            userAgentString = app.dualdeck.hanjm.data.HanimeRepository.USER_AGENT
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            safeBrowsingEnabled = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                events.onProgress(newProgress)
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                events.onTitleChanged(view, view.url.orEmpty(), title)
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                fullscreen.show(view, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, callback)
            }

            override fun onShowCustomView(
                view: View,
                requestedOrientation: Int,
                callback: CustomViewCallback
            ) {
                fullscreen.show(view, requestedOrientation, callback)
            }

            override fun onHideCustomView() {
                fullscreen.hide()
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                if (app.dualdeck.hanjm.BuildConfig.DEBUG) {
                    HanimeWebViewDebugFixtures.interceptRequest?.let { return it(request) }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                if (!request.isForMainFrame) return false
                return if (isAllowedHanimeNavigation(request.url.toString())) {
                    events.markNavigationIntent()
                    false
                } else {
                    events.onNavigationBlocked(request.url.toString())
                    true
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                events.markNavigationIntent()
                events.onUrlChanged(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                events.onUrlChanged(url)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                if (request.isForMainFrame) events.onLoadError()
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: android.net.http.SslError
            ) {
                handler.cancel()
            }

            @TargetApi(Build.VERSION_CODES.O_MR1)
            override fun onSafeBrowsingHit(
                view: WebView,
                request: WebResourceRequest,
                threatType: Int,
                callback: SafeBrowsingResponse
            ) {
                callback.backToSafety(true)
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: android.webkit.RenderProcessGoneDetail
            ): Boolean {
                try {
                    events.onRenderProcessGone(view)
                } finally {
                    destroyHanimeWebView(view)
                }
                return true
            }
        }
    }
}

private class HanimeFullscreenController(
    context: Context,
    private val events: HanimeWebViewEvents
) {
    private val activity = context.findActivity()
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var previousSystemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
    private var statusBarsWereVisible = true
    private var navigationBarsWereVisible = true
    private var keepScreenOnWasSet = false

    fun show(
        view: View,
        requestedOrientation: Int,
        callback: WebChromeClient.CustomViewCallback
    ) {
        if (customView != null) {
            callback.onCustomViewHidden()
            return
        }

        val currentActivity = activity
        val decor = currentActivity?.window?.decorView as? ViewGroup
        if (currentActivity == null || decor == null) {
            callback.onCustomViewHidden()
            return
        }

        previousOrientation = currentActivity.requestedOrientation
        val windowInsets = ViewCompat.getRootWindowInsets(decor)
        statusBarsWereVisible =
            windowInsets?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true
        navigationBarsWereVisible =
            windowInsets?.isVisible(WindowInsetsCompat.Type.navigationBars()) ?: true
        keepScreenOnWasSet =
            currentActivity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0

        val attached = try {
            (view.parent as? ViewGroup)?.removeView(view)
            decor.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            true
        } catch (_: RuntimeException) {
            (view.parent as? ViewGroup)?.removeView(view)
            false
        }
        if (!attached) {
            callback.onCustomViewHidden()
            return
        }

        customView = view
        customViewCallback = callback

        if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
            currentActivity.requestedOrientation = requestedOrientation
        }
        currentActivity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(currentActivity.window, decor).apply {
            previousSystemBarsBehavior = systemBarsBehavior
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        events.onFullscreenChanged(true)
    }

    fun exit() {
        if (customView == null) return
        customViewCallback?.onCustomViewHidden()
        if (customView != null) hide()
    }

    fun hide() {
        val view = customView ?: return
        (view.parent as? ViewGroup)?.removeView(view)
        customView = null
        customViewCallback = null

        activity?.let { currentActivity ->
            currentActivity.requestedOrientation = previousOrientation
            val decor = currentActivity.window.decorView
            val insetsController = WindowCompat.getInsetsController(currentActivity.window, decor)
            insetsController.systemBarsBehavior = previousSystemBarsBehavior
            val statusBars = WindowInsetsCompat.Type.statusBars()
            val navigationBars = WindowInsetsCompat.Type.navigationBars()
            if (statusBarsWereVisible) insetsController.show(statusBars)
            else insetsController.hide(statusBars)
            if (navigationBarsWereVisible) insetsController.show(navigationBars)
            else insetsController.hide(navigationBars)
            if (!keepScreenOnWasSet) {
                currentActivity.window.clearFlags(
                    android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                )
            }
        }
        events.onFullscreenChanged(false)
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
