package app.dualdeck.hanjm.ui

import android.content.Context
import android.content.SharedPreferences
import android.view.Window
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.exoplayer.ExoPlayer
import app.dualdeck.hanjm.data.ComicLibraryItem
import app.dualdeck.hanjm.data.ComicLibraryStore
import app.dualdeck.hanjm.data.hanimeWatchUrl
import app.dualdeck.hanjm.data.hanimeVerificationUrl
import app.dualdeck.hanjm.data.HanimeSiteParser
import app.dualdeck.hanjm.data.OfflineLibrary
import app.dualdeck.hanjm.data.JmLogin
import app.dualdeck.hanjm.data.JmSession

private const val HANIME_RESUME_URL_KEY = "hanime_resume_url"
private const val HANIME_RESUME_TITLE_KEY = "hanime_resume_title"
private const val HANIME_RESUME_TITLE_URL_KEY = "hanime_resume_title_url"

internal enum class MainTab(val label: String) {
    DISCOVER("发现"),
    FAVORITES("收藏"),
    HISTORY("历史"),
    PROFILE("我的"),
    DOWNLOADS("下载与离线"),
    CONTINUE("继续"),
    COMICS("漫画"),
    VIDEO("视频"),
    SETTINGS("设置")
}

private val navigationTabs = listOf(MainTab.DISCOVER, MainTab.FAVORITES, MainTab.HISTORY, MainTab.PROFILE)

@Composable
internal fun ReaderSystemBars(active: Boolean, window: Window?) {
    DisposableEffect(window, active) {
        val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        val previousBehavior = controller?.systemBarsBehavior
        if (active) {
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (active) {
                controller?.show(WindowInsetsCompat.Type.systemBars())
                previousBehavior?.let { controller?.systemBarsBehavior = it }
            }
        }
    }
}

@Composable
internal fun MainNavigation(
    tab: MainTab,
    onSelect: (MainTab) -> Unit,
    immersive: Boolean = false,
    content: @Composable (PaddingValues) -> Unit
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().then(
            if (immersive) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
        )
    ) {
        val rail = maxWidth >= 720.dp || (maxWidth >= 560.dp && maxHeight < 460.dp)
        val labels = maxHeight >= 420.dp
        val railItemHeight = ((maxHeight - 16.dp) / navigationTabs.size).coerceIn(48.dp, 76.dp)
        val zeroInsets = WindowInsets(0, 0, 0, 0)
        Row(Modifier.fillMaxSize()) {
            if (rail && !immersive) NavigationRail(windowInsets = zeroInsets) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    navigationTabs.forEach { item ->
                        NavigationRailItem(
                            modifier = Modifier.height(railItemHeight),
                            selected = item == tab, onClick = { onSelect(item) },
                            icon = { TabIcon(item) },
                            label = if (labels) ({ Text(item.label) }) else null
                        )
                    }
                }
            }
            Scaffold(
                contentWindowInsets = zeroInsets,
                bottomBar = {
                    if (!rail && !immersive) NavigationBar(windowInsets = zeroInsets) {
                        navigationTabs.forEach { item ->
                            NavigationBarItem(
                                selected = item == tab, onClick = { onSelect(item) },
                                icon = { TabIcon(item) }, label = { Text(item.label, maxLines = 1) }
                            )
                        }
                    }
                },
                content = content
            )
        }
    }
}

@Composable
private fun TabIcon(item: MainTab) {
    val icon = when (item) {
        MainTab.DISCOVER -> Icons.Default.Home
        MainTab.FAVORITES -> Icons.Default.Favorite
        MainTab.HISTORY -> Icons.Default.History
        MainTab.PROFILE -> Icons.Default.Person
        MainTab.DOWNLOADS -> Icons.Default.Download
        MainTab.CONTINUE -> Icons.Default.History
        MainTab.COMICS -> Icons.AutoMirrored.Filled.MenuBook
        MainTab.VIDEO -> Icons.Default.Movie
        MainTab.SETTINGS -> Icons.Default.Settings
    }
    Icon(icon, contentDescription = item.label)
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

    var theme by remember {
        mutableStateOf(Appearance.entries.firstOrNull { it.name == preferences.getString("theme", null) } ?: Appearance.DARK)
    }
    var dynamic by remember { mutableStateOf(preferences.getBoolean("dynamic_colors", false)) }
    MaterialTheme(colorScheme = appColors(theme, dynamic)) {
        if (adultAcknowledged) {
            MainContent(
                preferences = preferences,
                theme = theme, dynamic = dynamic,
                onTheme = { theme = it; preferences.edit().putString("theme", it.name).apply() },
                onDynamic = { dynamic = it; preferences.edit().putBoolean("dynamic_colors", it).apply() },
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
                .verticalScroll(rememberScrollState())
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
    theme: Appearance, dynamic: Boolean,
    onTheme: (Appearance) -> Unit, onDynamic: (Boolean) -> Unit,
    onResetAcknowledgement: () -> Unit
) {
    var size by remember {
        mutableStateOf(FeedSize.entries.firstOrNull { it.name == preferences.getString("feed_size", null) } ?: FeedSize.NORMAL)
    }
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.DISCOVER.name) }
    var origin by rememberSaveable { mutableStateOf(MainTab.DISCOVER.name) }
    var immersiveComicReader by rememberSaveable { mutableStateOf(false) }
    var immersiveOfflineReader by rememberSaveable { mutableStateOf(false) }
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
    val context = LocalContext.current
    val activity = context as? app.dualdeck.hanjm.MainActivity
    ReaderSystemBars(
        active = (tab == MainTab.COMICS && immersiveComicReader) ||
            (tab == MainTab.DOWNLOADS && immersiveOfflineReader),
        window = activity?.window
    )
    LaunchedEffect(activity?.openDownloads) {
        if (activity?.openDownloads == true) {
            origin = MainTab.PROFILE.name
            selectedTab = MainTab.DOWNLOADS.name
            activity.openDownloads = false
        }
    }
    BackHandler(tab !in navigationTabs) { selectedTab = origin }
    BackHandler(tab in navigationTabs && tab != MainTab.DISCOVER) { selectedTab = MainTab.DISCOVER.name }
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
        val floating = (context as? app.dualdeck.hanjm.MainActivity)?.floatingPlayer
        if (tab != MainTab.VIDEO || isHanimeWebMode || (!isActivityResumed && floating == null)) {
            hanimePlayer.value?.pause()
        }
    }
    var rendererRecoveryPending by remember { mutableStateOf(false) }
    var pendingComicResume by remember { mutableStateOf<ComicLibraryItem?>(null) }
    val comicLibrary = remember(preferences) { ComicLibraryStore(preferences) }
    val videoPositions = remember(context) { context.getSharedPreferences("hanime_positions", 0) }
    LaunchedEffect(context) { OfflineLibrary.get(context).resume() }
    val login = remember(context) { JmLogin(context, JmSession) }
    var loginChecked by remember(login) { mutableStateOf(false) }
    LaunchedEffect(login, isActivityResumed) {
        if (!isActivityResumed || (loginChecked && !login.readerChanged)) return@LaunchedEffect
        if (!login.restore()) {
            android.widget.Toast.makeText(context, "JM 自动登录失败，请在漫画账号页重试", android.widget.Toast.LENGTH_LONG).show()
        }
        loginChecked = true
    }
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
    val discovery = remember { DiscoveryState() }
    val favoritesRetainedState = remember { CombinedLibraryState() }
    val historyRetainedState = remember { CombinedLibraryState() }
    val videoCatalog = remember { VideoCatalogState() }
    var verifying by rememberSaveable { mutableStateOf(false) }
    var verificationUrl by rememberSaveable { mutableStateOf<String?>(null) }
    fun closeWebsite() {
        isHanimeWebMode = false
        if (verifying) {
            verifying = false
            verificationUrl = null
            discovery.videos.request++
            selectedTab = MainTab.DISCOVER.name
        }
    }

    BackHandler(
        enabled = tab == MainTab.VIDEO && isHanimeWebMode
    ) {
        if (isVideoFullscreen) {
            webViewEvents.exitFullscreen?.invoke()
        } else if (verifying) {
            closeWebsite()
        } else if (webView?.canGoBack() == true) {
            webViewEvents.markNavigationIntent()
            webView?.goBack()
        } else {
            isHanimeWebMode = false
        }
    }

    MainNavigation(
        if (tab in navigationTabs) tab else MainTab.valueOf(origin),
        immersive = (tab == MainTab.COMICS && immersiveComicReader) ||
            (tab == MainTab.DOWNLOADS && immersiveOfflineReader),
        onSelect = { item ->
        if (tab == MainTab.VIDEO && item != tab && isVideoFullscreen) {
            webViewEvents.exitFullscreen?.invoke()
        }
        if (verifying) closeWebsite()
        selectedTab = item.name
    }) { innerPadding ->
        val stateKey = if (tab == MainTab.VIDEO && isHanimeWebMode) "video-web" else tab.name
        CompositionLocalProvider(LocalCardWidth provides size.width.dp) {
        stateHolder.SaveableStateProvider(stateKey) {
            when (tab) {
                MainTab.DISCOVER, MainTab.HISTORY, MainTab.FAVORITES -> {
                    fun openVideo(item: app.dualdeck.hanjm.data.HanimeVideoItem) {
                        origin = tab.name
                        pendingFeedRequest = FeedOpenRequest.Video(++nextFeedRequestId, item.videoCode, item.title)
                        isHanimeWebMode = false
                        selectedTab = MainTab.VIDEO.name
                    }
                    fun openComic(item: app.dualdeck.hanjm.data.ComicSummary) {
                        origin = tab.name
                        pendingFeedRequest = FeedOpenRequest.Comic(++nextFeedRequestId, item)
                        selectedTab = MainTab.COMICS.name
                    }
                    if (tab == MainTab.DISCOVER) MixedFeedScreen(
                        retained = discovery, modifier = Modifier.padding(innerPadding),
                        onOpenVideo = ::openVideo, onOpenComic = ::openComic,
                        onVerify = verify@{ destination ->
                            val safeUrl = hanimeVerificationUrl(destination) ?: return@verify
                            origin = MainTab.DISCOVER.name
                            verificationUrl = safeUrl
                            verifying = true
                            webViewEvents.markNavigationIntent()
                            webView?.loadUrl(safeUrl)
                            isHanimeWebMode = true
                            selectedTab = MainTab.VIDEO.name
                        }
                    ) else CombinedLibrary(
                        Modifier.padding(innerPadding), tab == MainTab.HISTORY,
                        comicLibrary, ::openVideo, ::openComic,
                        retained = if (tab == MainTab.HISTORY) historyRetainedState else favoritesRetainedState
                    )
                }
                MainTab.PROFILE -> ProfileScreen(Modifier.padding(innerPadding)) { destination ->
                    origin = MainTab.PROFILE.name
                    isHanimeWebMode = false
                    selectedTab = destination.name
                }
                MainTab.DOWNLOADS -> OfflineScreen(
                    modifier = Modifier.padding(innerPadding),
                    back = { selectedTab = origin },
                    onReaderModeChange = { immersiveOfflineReader = it }
                )
                MainTab.CONTINUE -> ContinueScreen(
                    modifier = Modifier.padding(innerPadding),
                    latestComic = comicLibrary.history().firstOrNull { it.chapterId.isNotBlank() },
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
                        val code = HanimeSiteParser.videoCodeFromUrl(resumeUrl)
                        if (code != null) {
                            pendingFeedRequest = FeedOpenRequest.Video(
                                ++nextFeedRequestId, code, hanimeRestoreTitle.orEmpty(), fromFeed = false
                            )
                            isHanimeWebMode = false
                        } else isHanimeWebMode = false
                        selectedTab = MainTab.VIDEO.name
                    }
                )
                MainTab.COMICS -> ComicScreen(
                    login = login,
                    onReturnToFeed = { selectedTab = origin },
                    onReaderModeChange = { immersiveComicReader = it },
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
                        initialUrl = if (verifying) verificationUrl ?: HANIME_HOME_URL else hanimeRestoreUrl,
                        rendererRecoveryPending = rendererRecoveryPending,
                        onRendererRecoveryNoticeShown = { rendererRecoveryPending = false },
                        onExitWebsite = ::closeWebsite,
                        onCurrentUrlChanged = { url ->
                            if (!verifying && isAllowedHanimeNavigation(url)) {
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
                                !verifying &&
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
                        retained = videoCatalog,
                        onReturnToFeed = { selectedTab = origin },
                        modifier = Modifier.padding(innerPadding),
                        existingPlayer = hanimePlayer.value,
                        onPlayerCreated = { hanimePlayer.value = it },
                        onOpenWebsite = { destination ->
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
                    theme = theme, dynamic = dynamic, size = size,
                    onTheme = onTheme, onDynamic = onDynamic,
                    onSize = { size = it; preferences.edit().putString("feed_size", it.name).apply() },
                    onClearSiteData = {
                        context.getSharedPreferences("video_interests", 0).edit().clear().apply()
                        context.getSharedPreferences("video_library", 0).edit().remove("history").apply()
                        hanimePlayer.value?.stop()
                        hanimePlayer.value?.clearMediaItems()
                        videoPositions.edit().clear().apply()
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
                        OfflineLibrary.get(context).pauseAll()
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
}
