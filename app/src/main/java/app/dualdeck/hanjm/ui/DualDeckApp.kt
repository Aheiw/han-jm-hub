package app.dualdeck.hanjm.ui

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import app.dualdeck.hanjm.data.ComicLibraryItem
import app.dualdeck.hanjm.data.ComicLibraryStore
import app.dualdeck.hanjm.data.hanimeWatchUrl

private const val HANIME_RESUME_URL_KEY = "hanime_resume_url"
private const val HANIME_RESUME_TITLE_KEY = "hanime_resume_title"
private const val HANIME_RESUME_TITLE_URL_KEY = "hanime_resume_title_url"

private enum class MainTab(val label: String) {
    DISCOVER("发现"),
    CONTINUE("继续"),
    COMICS("漫画"),
    VIDEO("视频"),
    SETTINGS("设置")
}

internal fun shouldResumeHanimeWebView(
    isVideoTabVisible: Boolean,
    isActivityResumed: Boolean
): Boolean = isVideoTabVisible && isActivityResumed

@Composable
fun DualDeckApp() {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("dual_deck_preferences", Context.MODE_PRIVATE)
    }
    var adultAcknowledged by remember {
        mutableStateOf(preferences.getBoolean("adult_acknowledged", false))
    }

    MaterialTheme(colorScheme = DualDeckColors) {
        if (adultAcknowledged) {
            MainContent(
                preferences = preferences,
                onResetAcknowledgement = {
                    preferences.edit().putBoolean("adult_acknowledged", false).apply()
                    adultAcknowledged = false
                }
            )
        } else {
            AgeGate(
                onContinue = {
                    preferences.edit().putBoolean("adult_acknowledged", true).apply()
                    adultAcknowledged = true
                }
            )
        }
    }
}

@Composable
private fun AgeGate(onContinue: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start
        ) {
            Text("Hanjm", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(28.dp))
            Text(
                "仅限成年人",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "此应用会打开含成人内容的网站。请确认你已达到所在地法定年龄，并遵守当地法律及网站规则。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onContinue) {
                Text("我已达到法定年龄")
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "此声明仅保存在本机，不构成身份或年龄验证。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MainContent(
    preferences: SharedPreferences,
    onResetAcknowledgement: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.DISCOVER.name) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var isHanimeWebMode by rememberSaveable { mutableStateOf(false) }
    var nextFeedRequestId by rememberSaveable { mutableLongStateOf(0L) }
    var pendingFeedRequest by remember { mutableStateOf<FeedOpenRequest?>(null) }
    val hanimePlayer = remember { mutableStateOf<ExoPlayer?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var isActivityResumed by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isActivityResumed = true
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY -> isActivityResumed = false
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        isActivityResumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val tab = MainTab.valueOf(selectedTab)
    LaunchedEffect(webView, tab, isActivityResumed, isHanimeWebMode, hanimePlayer.value) {
        webView?.let {
            if (
                shouldResumeHanimeWebView(
                    isVideoTabVisible = tab == MainTab.VIDEO && isHanimeWebMode,
                    isActivityResumed = isActivityResumed
                )
            ) {
                it.onResume()
            } else {
                it.onPause()
            }
        }
        if (tab != MainTab.VIDEO || isHanimeWebMode || !isActivityResumed) {
            hanimePlayer.value?.pause()
        }
    }
    var rendererRecoveryPending by remember { mutableStateOf(false) }
    var pendingComicResume by remember { mutableStateOf<ComicLibraryItem?>(null) }
    val comicLibrary = remember(preferences) { ComicLibraryStore(preferences) }
    var hanimeRestoreUrl by remember(preferences) {
        mutableStateOf(hanimeResumeUrl(preferences.getString(HANIME_RESUME_URL_KEY, null)))
    }
    var hanimeRestoreTitle by remember(preferences) {
        val savedUrl = preferences.getString(HANIME_RESUME_TITLE_URL_KEY, null)
        mutableStateOf(
            hanimeResumeTitleForUrl(
                title = preferences.getString(HANIME_RESUME_TITLE_KEY, null),
                titleUrl = savedUrl,
                resumeUrl = hanimeRestoreUrl
            )
        )
    }
    val webViewEvents = remember { HanimeWebViewEvents() }
    var isVideoFullscreen by remember { mutableStateOf(false) }
    val currentWebView = remember { mutableStateOf<WebView?>(null) }
    val latestWebView = rememberUpdatedState(webView)
    SideEffect {
        webViewEvents.onRenderProcessGone = { failedWebView ->
            if (currentWebView.value === failedWebView) {
                val recoveryUrl = hanimeRendererRecoveryUrl(
                    rendererUrl = failedWebView.url,
                    lastKnownUrl = hanimeRestoreUrl
                )
                if (recoveryUrl != hanimeRestoreUrl) {
                    hanimeRestoreTitle = null
                    preferences.edit()
                        .remove(HANIME_RESUME_TITLE_KEY)
                        .remove(HANIME_RESUME_TITLE_URL_KEY)
                        .apply()
                }
                hanimeRestoreUrl = recoveryUrl
                preferences.edit().putString(HANIME_RESUME_URL_KEY, recoveryUrl).apply()
                val exitFullscreen = webViewEvents.exitFullscreen
                webViewEvents.exitFullscreen = null
                runCatching { exitFullscreen?.invoke() }
                currentWebView.value = null
                webView = null
                isVideoFullscreen = false
                rendererRecoveryPending = true
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { webViewEvents.exitFullscreen?.invoke() }
            webViewEvents.exitFullscreen = null
            webViewEvents.onRenderProcessGone = {}
            webViewEvents.onFullscreenChanged = {}
            currentWebView.value = null
            latestWebView.value?.let(::destroyHanimeWebView)
            hanimePlayer.value?.release()
            hanimePlayer.value = null
        }
    }
    val stateHolder = rememberSaveableStateHolder()
    val comicRetainedState = remember { ComicRetainedState() }

    BackHandler(
        enabled = tab == MainTab.VIDEO && isHanimeWebMode
    ) {
        if (isVideoFullscreen) {
            webViewEvents.exitFullscreen?.invoke()
        } else if (webView?.canGoBack() == true) {
            webViewEvents.markNavigationIntent()
            webView?.goBack()
        } else {
            isHanimeWebMode = false
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar {
                MainTab.entries.forEach { item ->
                    val icon = when (item) {
                        MainTab.DISCOVER -> Icons.Default.Home
                        MainTab.CONTINUE -> Icons.Default.History
                        MainTab.COMICS -> Icons.AutoMirrored.Filled.MenuBook
                        MainTab.VIDEO -> Icons.Default.Movie
                        MainTab.SETTINGS -> Icons.Default.Settings
                    }
                    NavigationBarItem(
                        selected = item == tab,
                        onClick = {
                            if (tab == MainTab.VIDEO && item != tab && isVideoFullscreen) {
                                webViewEvents.exitFullscreen?.invoke()
                            }
                            selectedTab = item.name
                        },
                        icon = { Icon(icon, contentDescription = item.label) },
                        label = { Text(item.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        stateHolder.SaveableStateProvider(tab.name) {
            when (tab) {
                MainTab.DISCOVER -> MixedFeedScreen(
                    modifier = Modifier.padding(innerPadding),
                    onOpenVideo = { item ->
                        nextFeedRequestId += 1
                        pendingFeedRequest = FeedOpenRequest.Video(
                            requestId = nextFeedRequestId,
                            videoCode = item.videoCode,
                            title = item.title
                        )
                        isHanimeWebMode = false
                        selectedTab = MainTab.VIDEO.name
                    },
                    onOpenComic = { item ->
                        nextFeedRequestId += 1
                        pendingFeedRequest = FeedOpenRequest.Comic(
                            requestId = nextFeedRequestId,
                            item = item
                        )
                        selectedTab = MainTab.COMICS.name
                    }
                )
                MainTab.CONTINUE -> ContinueScreen(
                    modifier = Modifier.padding(innerPadding),
                    latestComic = comicLibrary.history().firstOrNull(),
                    hasHanimeResume = preferences.getString(HANIME_RESUME_URL_KEY, null)
                        ?.let(::isAllowedHanimeNavigation) == true,
                    hanimeResumeTitle = hanimeResumeTitleForUrl(
                        title = hanimeRestoreTitle,
                        titleUrl = preferences.getString(HANIME_RESUME_TITLE_URL_KEY, null),
                        resumeUrl = preferences.getString(HANIME_RESUME_URL_KEY, null)
                    ),
                    onContinueComic = { item ->
                        pendingComicResume = item
                        selectedTab = MainTab.COMICS.name
                    },
                    onBrowseComics = { selectedTab = MainTab.COMICS.name },
                    onContinueVideo = {
                        val resumeUrl = preferences.getString(HANIME_RESUME_URL_KEY, null)
                            ?.takeIf(::isAllowedHanimeNavigation)
                            ?: HANIME_HOME_URL
                        webView?.takeIf { it.url != resumeUrl }?.let {
                            webViewEvents.markNavigationIntent()
                            it.loadUrl(resumeUrl)
                        }
                        isHanimeWebMode = true
                        selectedTab = MainTab.VIDEO.name
                    }
                )
                MainTab.COMICS -> ComicScreen(
                    modifier = Modifier.padding(innerPadding),
                    retainedState = comicRetainedState,
                    resumeRequest = pendingComicResume,
                    onResumeRequestHandled = { pendingComicResume = null },
                    openRequest = pendingFeedRequest as? FeedOpenRequest.Comic,
                    onOpenRequestHandled = { requestId ->
                        if (pendingFeedRequest?.requestId == requestId) {
                            pendingFeedRequest = null
                        }
                    }
                )
                MainTab.VIDEO -> if (isHanimeWebMode) {
                    HanimeScreen(
                        modifier = Modifier.padding(innerPadding),
                        existingWebView = webView,
                        onWebViewCreated = {
                            currentWebView.value = it
                            webView = it
                        },
                        events = webViewEvents,
                        initialUrl = hanimeRestoreUrl,
                        rendererRecoveryPending = rendererRecoveryPending,
                        onRendererRecoveryNoticeShown = { rendererRecoveryPending = false },
                        onExitWebsite = { isHanimeWebMode = false },
                        onCurrentUrlChanged = { url ->
                            if (isAllowedHanimeNavigation(url)) {
                                val safeUrl = hanimeResumeUrl(url)
                                if (safeUrl != hanimeRestoreUrl) {
                                    hanimeRestoreTitle = null
                                    preferences.edit()
                                        .remove(HANIME_RESUME_TITLE_KEY)
                                        .remove(HANIME_RESUME_TITLE_URL_KEY)
                                        .apply()
                                }
                                hanimeRestoreUrl = safeUrl
                                preferences.edit()
                                    .putString(HANIME_RESUME_URL_KEY, safeUrl)
                                    .apply()
                            }
                        },
                        onTitleChanged = { source, url, title ->
                            if (
                                currentWebView.value === source &&
                                source.url == url &&
                                preferences.getString(HANIME_RESUME_URL_KEY, null) == hanimeRestoreUrl
                            ) {
                                val safeTitle = hanimeResumeTitleForUrl(
                                    title = title,
                                    titleUrl = url,
                                    resumeUrl = hanimeRestoreUrl
                                )
                                if (safeTitle != null) {
                                    hanimeRestoreTitle = safeTitle
                                    preferences.edit()
                                        .putString(HANIME_RESUME_TITLE_KEY, safeTitle)
                                        .putString(HANIME_RESUME_TITLE_URL_KEY, hanimeRestoreUrl)
                                        .apply()
                                }
                            }
                        },
                        onFullscreenChanged = { isVideoFullscreen = it }
                    )
                } else {
                    HanimeNativeScreen(
                        modifier = Modifier.padding(innerPadding),
                        existingPlayer = hanimePlayer.value,
                        onPlayerCreated = { hanimePlayer.value = it },
                        onOpenWebsite = { videoCode ->
                            val destination = videoCode?.let(::hanimeWatchUrl) ?: HANIME_HOME_URL
                            val safeUrl = hanimeResumeUrl(destination)
                            if (safeUrl != hanimeRestoreUrl) {
                                hanimeRestoreTitle = null
                                preferences.edit()
                                    .remove(HANIME_RESUME_TITLE_KEY)
                                    .remove(HANIME_RESUME_TITLE_URL_KEY)
                                    .apply()
                            }
                            hanimeRestoreUrl = safeUrl
                            preferences.edit()
                                .putString(HANIME_RESUME_URL_KEY, safeUrl)
                                .apply()
                            webView?.takeIf { it.url != safeUrl }?.let {
                                webViewEvents.markNavigationIntent()
                                it.loadUrl(safeUrl)
                            }
                            isHanimeWebMode = true
                        },
                        onSaveProgress = { videoCode, title ->
                            val url = hanimeWatchUrl(videoCode)
                            val safeTitle = sanitizeHanimeResumeTitle(title)
                            hanimeRestoreUrl = url
                            hanimeRestoreTitle = safeTitle
                            preferences.edit()
                                .putString(HANIME_RESUME_URL_KEY, url)
                                .putString(HANIME_RESUME_TITLE_KEY, safeTitle)
                                .putString(HANIME_RESUME_TITLE_URL_KEY, url)
                                .apply()
                        },
                        openRequest = pendingFeedRequest as? FeedOpenRequest.Video,
                        onOpenRequestHandled = { requestId ->
                            if (pendingFeedRequest?.requestId == requestId) {
                                pendingFeedRequest = null
                            }
                        }
                    )
                }
                MainTab.SETTINGS -> SettingsScreen(
                    modifier = Modifier.padding(innerPadding),
                    onClearSiteData = {
                        hanimePlayer.value?.stop()
                        hanimePlayer.value?.clearMediaItems()
                        hanimeRestoreUrl = HANIME_HOME_URL
                        hanimeRestoreTitle = null
                        preferences.edit()
                            .remove(HANIME_RESUME_URL_KEY)
                            .remove(HANIME_RESUME_TITLE_KEY)
                            .remove(HANIME_RESUME_TITLE_URL_KEY)
                            .apply()
                        val siteDataWebView = webView
                        siteDataWebView?.apply {
                            stopLoading()
                            clearCache(true)
                            clearHistory()
                        }
                        val navigationVersionAtClear = webViewEvents.navigationVersion()
                        val urlAtClear = siteDataWebView?.url
                        CookieManager.getInstance().removeAllCookies {
                            CookieManager.getInstance().flush()
                            WebStorage.getInstance().deleteAllData()
                            if (
                                shouldReloadHanimeHomeAfterDataClear(
                                    isCurrentWebView = siteDataWebView != null &&
                                        currentWebView.value === siteDataWebView,
                                    navigationVersionAtClear = navigationVersionAtClear,
                                    currentNavigationVersion = webViewEvents.navigationVersion(),
                                    urlAtClear = urlAtClear,
                                    currentUrl = siteDataWebView?.url
                                )
                            ) {
                                webViewEvents.markNavigationIntent()
                                siteDataWebView?.loadUrl(HANIME_HOME_URL)
                            }
                        }
                    },
                    onResetAcknowledgement = {
                        runCatching { webViewEvents.exitFullscreen?.invoke() }
                        webViewEvents.exitFullscreen = null
                        val retiringWebView = webView
                        webView = null
                        isHanimeWebMode = false
                        currentWebView.value = null
                        retiringWebView?.let {
                            destroyHanimeWebView(it)
                        }
                        isVideoFullscreen = false
                        onResetAcknowledgement()
                    }
                )
            }
        }
    }
}
