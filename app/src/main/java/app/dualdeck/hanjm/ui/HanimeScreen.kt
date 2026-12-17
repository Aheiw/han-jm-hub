package app.dualdeck.hanjm.ui

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.webkit.SafeBrowsingResponse
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import java.net.URI

private const val HANIME_URL = "https://hanime1.me/"
private const val HANIME_HOST = "hanime1.me"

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

@Composable
fun HanimeScreen(
    modifier: Modifier = Modifier,
    existingWebView: WebView?,
    onWebViewCreated: (WebView) -> Unit
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var progress by remember { mutableFloatStateOf(0f) }
    var currentUrl by remember { mutableStateOf(HANIME_URL) }
    val webView = remember(existingWebView) {
        existingWebView ?: createHanimeWebView(
            context = context,
            onProgress = { progress = it / 100f },
            onUrlChanged = { currentUrl = it },
            onNavigationBlocked = {
                scope.launch { snackbarHostState.showSnackbar("已阻止跳转到其他站点") }
            },
            onLoadError = {
                scope.launch { snackbarHostState.showSnackbar("网页加载失败，请检查网络后重试") }
            }
        ).also(onWebViewCreated)
    }

    LaunchedEffect(webView) {
        if (webView.url.isNullOrBlank() || webView.url == "about:blank") {
            webView.loadUrl(HANIME_URL)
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
            Text(
                "Hanime",
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp, top = 14.dp),
                style = MaterialTheme.typography.titleMedium
            )
            IconButton(
                onClick = { webView.goBack() },
                enabled = webView.canGoBack()
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "网页后退")
            }
            IconButton(
                onClick = { webView.goForward() },
                enabled = webView.canGoForward()
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "网页前进")
            }
            IconButton(onClick = { webView.loadUrl(HANIME_URL) }) {
                Icon(Icons.Default.Home, contentDescription = "Hanime 首页")
            }
            IconButton(
                onClick = { webView.reload() },
                enabled = webView.url != null
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
            IconButton(
                onClick = {
                    val safeUrl = currentUrl.takeIf(::isAllowedHanimeNavigation) ?: HANIME_URL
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
        ) {
            AndroidView(
                factory = { webView },
                modifier = Modifier.fillMaxSize()
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createHanimeWebView(
    context: android.content.Context,
    onProgress: (Int) -> Unit,
    onUrlChanged: (String) -> Unit,
    onNavigationBlocked: () -> Unit,
    onLoadError: () -> Unit
): WebView =
    WebView(context).apply {
        settings.apply {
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
                onProgress(newProgress)
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                if (!request.isForMainFrame) return false
                return if (isAllowedHanimeNavigation(request.url.toString())) {
                    false
                } else {
                    onNavigationBlocked()
                    true
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                onUrlChanged(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                onUrlChanged(url)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                if (request.isForMainFrame) onLoadError()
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
        }
    }
