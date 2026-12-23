package app.dualdeck.hanjm.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AssistChip
import app.dualdeck.hanjm.data.ComicFilters
import io.github.jukomu.jmcomic.api.enums.Category
import io.github.jukomu.jmcomic.api.enums.OrderBy
import io.github.jukomu.jmcomic.api.enums.SearchMainTag
import io.github.jukomu.jmcomic.api.enums.TimeOption
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.runtime.collectAsState
import app.dualdeck.hanjm.data.OfflineLibrary
import app.dualdeck.hanjm.data.LocalChapter
import app.dualdeck.hanjm.data.Transfer
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import app.dualdeck.hanjm.data.ChapterSummary
import app.dualdeck.hanjm.data.ComicLibraryItem
import app.dualdeck.hanjm.data.ComicLibraryStore
import app.dualdeck.hanjm.data.ComicDetail
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.JmRepository
import app.dualdeck.hanjm.data.JmAccount
import app.dualdeck.hanjm.data.JmSession
import app.dualdeck.hanjm.data.adjacentChapter
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

private const val ROUTE_SEARCH = "search"
private const val ROUTE_LIBRARY = "library"
private const val ROUTE_ACCOUNT = "account"
private const val ROUTE_DETAIL = "detail"
private const val ROUTE_READER = "reader"

internal fun isLoadingOnRoute(loadingRoute: String?, currentRoute: String): Boolean =
    loadingRoute == currentRoute

internal data class ComicRouteError(
    val route: String,
    val message: String,
    val searchRequestKey: ComicSearchRequestKey? = null
)

internal fun errorMessageOnRoute(error: ComicRouteError?, currentRoute: String): String? =
    error?.takeIf { it.route == currentRoute }?.message

internal data class ComicSearchRequestKey(
    val query: String,
    val page: Int,
    val attempt: Int
)

internal fun comicSearchRequestForSubmission(
    query: String,
    currentRequest: ComicSearchRequestKey,
    failedRequest: ComicSearchRequestKey?
): ComicSearchRequestKey? {
    val normalizedQuery = query.trim()
    if (normalizedQuery.isEmpty()) return null

    return ComicSearchRequestKey(
        query = normalizedQuery,
        page = 1,
        attempt = if (
            failedRequest == currentRequest &&
            normalizedQuery == currentRequest.query &&
            currentRequest.page == 1
        ) {
            currentRequest.attempt + 1
        } else {
            currentRequest.attempt
        }
    )
}

internal data class ComicImageRequestKey(
    val photoId: String,
    val filename: String,
    val requestedWidth: Int,
    val attempt: Int,
    val scrambleId: String = "",
    val url: String = "",
    val queryParams: String = "",
    val sortOrder: Int = 0
) {
    companion object {
        fun from(
            image: io.github.jukomu.jmcomic.api.model.JmImage,
            requestedWidth: Int,
            attempt: Int
        ): ComicImageRequestKey = ComicImageRequestKey(
            photoId = image.photoId(),
            filename = image.filename(),
            requestedWidth = requestedWidth,
            attempt = attempt,
            scrambleId = image.scrambleId(),
            url = image.url(),
            queryParams = image.queryParams().orEmpty(),
            sortOrder = image.sortOrder()
        )
    }
}

internal fun shouldStartReaderImageLoad(isVisible: Boolean, hasResult: Boolean): Boolean =
    isVisible && !hasResult

internal data class ReaderImagesOwner(
    val albumId: String,
    val chapterId: String
)

internal fun shouldLoadComicAlbum(cachedAlbumId: String?, requestedAlbumId: String): Boolean =
    cachedAlbumId != requestedAlbumId

internal fun shouldLoadReaderImages(
    cachedOwner: ReaderImagesOwner?,
    requestedAlbumId: String,
    requestedChapterId: String
): Boolean =
    cachedOwner != ReaderImagesOwner(requestedAlbumId, requestedChapterId)

internal fun shouldPersistReaderProgress(
    progress: ComicLibraryItem,
    activeAlbumId: String,
    activeChapterId: String,
    imagesOwner: ReaderImagesOwner?,
    imageCount: Int
): Boolean =
    imageCount > 0 &&
        progress.albumId == activeAlbumId &&
        progress.chapterId == activeChapterId &&
        imagesOwner == ReaderImagesOwner(progress.albumId, progress.chapterId)

internal fun readerResumePageIndex(
    history: List<ComicLibraryItem>,
    activeAlbumId: String,
    activeChapterId: String,
    fallback: Int
): Int =
    history.firstOrNull {
        it.albumId == activeAlbumId && it.chapterId == activeChapterId
    }?.pageIndex?.coerceAtLeast(0) ?: fallback.coerceAtLeast(0)

internal fun readerDisposePageIndex(
    isRestored: Boolean,
    firstVisibleItemIndex: Int,
    imageCount: Int
): Int? {
    if (!isRestored || imageCount <= 0) return null
    return firstVisibleItemIndex.coerceIn(0, imageCount - 1)
}

internal fun readerBackRoute(returnToLibrary: Boolean): String =
    if (returnToLibrary) ROUTE_LIBRARY else ROUTE_DETAIL

internal class ComicRetainedState {
    val resultPage = mutableStateOf<ComicSearchPage?>(null)
    val album = mutableStateOf<ComicDetail?>(null)
    val readerImages =
        mutableStateOf<List<io.github.jukomu.jmcomic.api.model.JmImage>>(emptyList())
    val readerImagesOwner = mutableStateOf<ReaderImagesOwner?>(null)
}

@Composable
internal fun ComicScreen(
    retainedState: ComicRetainedState,
    modifier: Modifier = Modifier,
    account: JmAccount = JmSession,
    login: app.dualdeck.hanjm.data.JmLogin? = null,
    resumeRequest: ComicLibraryItem? = null,
    onResumeRequestHandled: () -> Unit = {},
    openRequest: FeedOpenRequest.Comic? = null,
    onReturnToFeed: () -> Unit = {},
    onReaderModeChange: (Boolean) -> Unit = {},
    onOpenRequestHandled: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val library = remember(context) {
        ComicLibraryStore(context.getSharedPreferences("dual_deck_preferences", 0))
    }
    var route by rememberSaveable { mutableStateOf(ROUTE_SEARCH) }
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var filters by rememberSaveable { mutableStateOf(ComicFilters()) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var searchAttempt by rememberSaveable { mutableIntStateOf(0) }
    var detailLoadAttempt by rememberSaveable { mutableIntStateOf(0) }
    var readerLoadAttempt by rememberSaveable { mutableIntStateOf(0) }
    var refreshReaderChapterId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedId by rememberSaveable { mutableStateOf("") }
    var selectedTitle by rememberSaveable { mutableStateOf("") }
    var selectedComicTitle by rememberSaveable { mutableStateOf("") }
    var selectedCoverUrl by rememberSaveable { mutableStateOf("") }
    var selectedChapterId by rememberSaveable { mutableStateOf("") }
    var returnToLibrary by rememberSaveable { mutableStateOf(false) }
    var detailOrigin by rememberSaveable { mutableStateOf(ROUTE_SEARCH) }
    var loginForDetail by rememberSaveable { mutableStateOf(false) }
    var readerControlsVisible by rememberSaveable { mutableStateOf(false) }
    var batch by remember { mutableStateOf(false) }
    val readerSettings = remember(context) { context.getSharedPreferences("reader_settings", 0) }
    var paged by remember { mutableStateOf(readerSettings.getBoolean("paged", false)) }
    var readerPrefetchPages by remember(readerSettings) {
        mutableIntStateOf(
            readerSettings.getInt(READER_PREFETCH_PAGES_KEY, DEFAULT_READER_PREFETCH_PAGES)
                .coerceIn(0, MAX_READER_PREFETCH_PAGES)
        )
    }
    val readerWidth = rememberReaderWidth(paged)
    var awake by remember { mutableStateOf(readerSettings.getBoolean("awake", false)) }
    var showBrightness by rememberSaveable { mutableStateOf(false) }
    var brightness by remember { androidx.compose.runtime.mutableFloatStateOf(readerSettings.getFloat("brightness", -1f)) }
    val accountState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val resultGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val libraryGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    var resumePageIndex by rememberSaveable { mutableIntStateOf(0) }
    var resultPage by retainedState.resultPage
    var album by retainedState.album
    var favorites by remember { mutableStateOf(library.favorites()) }
    var history by remember { mutableStateOf(library.history()) }
    var readerImages by retainedState.readerImages
    var readerImagesOwner by retainedState.readerImagesOwner
    var loadingRoute by remember { mutableStateOf<String?>(null) }
    var routeError by remember { mutableStateOf<ComicRouteError?>(null) }
    val readerChapters = remember(album, selectedId) {
        album?.takeIf { it.id == selectedId }?.chapters.orEmpty()
    }
    val currentOnReaderModeChange by rememberUpdatedState(onReaderModeChange)
    LaunchedEffect(route) {
        readerControlsVisible = false
        currentOnReaderModeChange(route == ROUTE_READER)
    }
    DisposableEffect(Unit) {
        onDispose { currentOnReaderModeChange(false) }
    }

    LaunchedEffect(
        resumeRequest?.albumId,
        resumeRequest?.chapterId,
        resumeRequest?.updatedAt
    ) {
        val item = resumeRequest ?: return@LaunchedEffect
        if (item.albumId.isBlank() || item.chapterId.isBlank()) {
            onResumeRequestHandled()
            return@LaunchedEffect
        }
        selectedId = item.albumId
        selectedTitle = item.chapterTitle.ifBlank { item.title }
        selectedComicTitle = item.title
        selectedCoverUrl = item.coverUrl
        selectedChapterId = item.chapterId
        resumePageIndex = item.pageIndex
        if (shouldLoadReaderImages(readerImagesOwner, item.albumId, item.chapterId)) {
            readerImages = emptyList()
            readerImagesOwner = null
        }
        returnToLibrary = true
        detailOrigin = ROUTE_LIBRARY
        if (shouldLoadComicAlbum(album?.id, item.albumId)) album = null
        route = ROUTE_READER
        onResumeRequestHandled()
    }

    LaunchedEffect(openRequest?.requestId) {
        val request = openRequest ?: return@LaunchedEffect
        loginForDetail = false
        val item = request.item
        selectedId = item.id
        selectedTitle = item.title
        selectedComicTitle = item.title
        selectedCoverUrl = item.coverUrl
        selectedChapterId = ""
        resumePageIndex = 0
        returnToLibrary = false
        detailOrigin = "feed"
        if (album?.id != item.id) album = null
        route = ROUTE_DETAIL
        onOpenRequestHandled(request.requestId)
    }

    fun openChapter(chapter: ChapterSummary) {
        val currentAlbum = album?.takeIf { it.id == selectedId }
        selectedChapterId = chapter.id
        selectedTitle = chapter.title.ifBlank { "第 ${chapter.sortOrder} 章" }
        resumePageIndex = library.history().firstOrNull {
            it.albumId == selectedId && it.chapterId == chapter.id
        }?.pageIndex ?: 0
        if (shouldLoadReaderImages(readerImagesOwner, selectedId, chapter.id)) {
            readerImages = emptyList()
            readerImagesOwner = null
        }
        library.recordProgress(
            ComicLibraryItem(
                albumId = selectedId,
                title = currentAlbum?.title ?: selectedComicTitle,
                coverUrl = currentAlbum?.coverUrl ?: selectedCoverUrl,
                chapterId = chapter.id,
                chapterTitle = selectedTitle,
                pageIndex = resumePageIndex
            )
        )
        history = library.history()
        route = ROUTE_READER
    }

    fun goBack() {
        route = when {
            route == ROUTE_ACCOUNT && loginForDetail -> {
                loginForDetail = false
                ROUTE_DETAIL
            }
            route == ROUTE_READER -> readerBackRoute(returnToLibrary)
            route == ROUTE_DETAIL && detailOrigin == "feed" -> {
                onReturnToFeed()
                ROUTE_SEARCH
            }
            route == ROUTE_DETAIL -> detailOrigin
            else -> ROUTE_SEARCH
        }
    }
    BackHandler(enabled = route != ROUTE_SEARCH) { goBack() }
    if (batch) ComicBatch(close = { batch = false }, save = {
        library.addFavorites(it)
        favorites = library.favorites()
    }, open = { item ->
        batch = false
        detailOrigin = route
        selectedId = item.id
        selectedTitle = item.title
        selectedComicTitle = item.title
        selectedCoverUrl = item.coverUrl
        returnToLibrary = false
        if (album?.id != item.id) album = null
        route = ROUTE_DETAIL
    })

    LaunchedEffect(route, selectedId, selectedChapterId, detailLoadAttempt, readerLoadAttempt) {
        when (route) {
            ROUTE_DETAIL -> {
                if (shouldLoadComicAlbum(album?.id, selectedId)) {
                    loadingRoute = ROUTE_DETAIL
                    routeError = null
                    album = requestOrNull(
                        request = { JmRepository.album(selectedId) },
                        onFailure = {
                            routeError = ComicRouteError(ROUTE_DETAIL, "作品详情暂时无法载入")
                        }
                    )
                    selectedComicTitle = album?.title ?: selectedComicTitle
                    loadingRoute = null
                }
            }
            ROUTE_READER -> {
                val requestedAlbumId = selectedId
                val requestedChapterId = selectedChapterId
                val forceRefresh = refreshReaderChapterId == requestedChapterId
                if (forceRefresh) refreshReaderChapterId = null
                val loadAlbum = shouldLoadComicAlbum(album?.id, requestedAlbumId)
                val loadImages = shouldLoadReaderImages(
                    cachedOwner = readerImagesOwner,
                    requestedAlbumId = requestedAlbumId,
                    requestedChapterId = requestedChapterId
                )
                resumePageIndex = readerResumePageIndex(
                    history = library.history(),
                    activeAlbumId = requestedAlbumId,
                    activeChapterId = requestedChapterId,
                    fallback = resumePageIndex
                )
                if (loadImages) loadingRoute = ROUTE_READER
                routeError = null
                fun applyImages(images: List<io.github.jukomu.jmcomic.api.model.JmImage>) {
                    if (
                        selectedId == requestedAlbumId &&
                        selectedChapterId == requestedChapterId
                    ) {
                        readerImages = images
                        readerImagesOwner = ReaderImagesOwner(requestedAlbumId, requestedChapterId)
                        loadingRoute = null
                    }
                }
                val images = requestOrNull(
                    request = {
                        JmRepository.readerChapterImages(
                            context,
                            requestedChapterId,
                            forceRefresh = forceRefresh,
                            onCachedImages = { cached ->
                                withContext(Dispatchers.Main.immediate) { applyImages(cached) }
                            }
                        )
                    },
                    onFailure = {
                        if (loadImages) {
                            routeError = ComicRouteError(ROUTE_READER, "章节暂时无法载入")
                        }
                    }
                )
                if (images != null) applyImages(images)
                loadingRoute = null
                if (loadAlbum) {
                    album = requestOrNull(
                        request = { JmRepository.album(requestedAlbumId) },
                        onFailure = {}
                    )
                }
            }
        }
    }

    val searchRequestKey = ComicSearchRequestKey(submittedQuery, page, searchAttempt)
    val searchHistory = rememberSearchHistory()
    LaunchedEffect(searchRequestKey, filters) {
        if (resultPage == null) resultGrid.requestScrollToItem(0)
    }
    LaunchedEffect(route, filters, searchRequestKey, resultPage == null) {
        if (route == ROUTE_SEARCH && openRequest == null && resumeRequest == null && resultPage == null) {
            loadingRoute = ROUTE_SEARCH
            routeError = null
            resultPage = requestOrNull(
                request = { JmRepository.search(submittedQuery, page, filters) },
                onFailure = {
                    routeError = ComicRouteError(
                        route = ROUTE_SEARCH,
                        message = "搜索暂时不可用，请稍后重试",
                        searchRequestKey = searchRequestKey
                    )
                }
            )
            loadingRoute = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .then(if (route == ROUTE_READER) Modifier else Modifier.padding(horizontal = 16.dp))
    ) {
        if (route != ROUTE_READER || readerControlsVisible) Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (route == ROUTE_DETAIL || route == ROUTE_READER || (route == ROUTE_ACCOUNT && loginForDetail)) {
                IconButton(onClick = ::goBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
            Text(
                text = when (route) {
                    ROUTE_READER -> selectedTitle
                    ROUTE_DETAIL -> album?.title ?: selectedTitle
                    ROUTE_LIBRARY -> "漫画书架"
                    ROUTE_ACCOUNT -> "JM 账号"
                    else -> "JM 漫画"
                },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (route == ROUTE_SEARCH || route == ROUTE_LIBRARY) {
                IconButton(onClick = { batch = true }) { Icon(Icons.Default.LibraryAdd, "批量解析") }
            }
            if (route == ROUTE_READER) {
                ReaderWidthButton(readerWidth)
                ReaderPrefetchButton(readerPrefetchPages) { pages ->
                    readerPrefetchPages = pages.coerceIn(0, MAX_READER_PREFETCH_PAGES)
                    readerSettings.edit()
                        .putInt(READER_PREFETCH_PAGES_KEY, readerPrefetchPages)
                        .apply()
                }
                IconButton(onClick = { showBrightness = !showBrightness }) {
                    Icon(Icons.Default.LightMode, "阅读亮度")
                }
                IconButton(onClick = {
                    awake = !awake
                    readerSettings.edit().putBoolean("awake", awake).apply()
                }) {
                    Icon(Icons.Default.ScreenLockPortrait, if (awake) "关闭常亮" else "保持常亮",
                        tint = if (awake) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = {
                    paged = !paged
                    readerSettings.edit().putBoolean("paged", paged).apply()
                }) {
                    Icon(if (paged) Icons.Default.SwapVert else Icons.Default.SwapHoriz,
                        if (paged) "切换纵向滚动" else "切换横向翻页")
                }
            }
            if (route == ROUTE_DETAIL && album != null) {
                JmActions(selectedId, onLogin = { loginForDetail = true; route = ROUTE_ACCOUNT }, account = account)
                val isFavorite = favorites.any { it.albumId == selectedId }
                IconButton(
                    onClick = {
                        album?.let { currentAlbum ->
                            library.toggleFavorite(
                                ComicLibraryItem(
                                    albumId = currentAlbum.id,
                                    title = currentAlbum.title,
                                    coverUrl = currentAlbum.coverUrl
                                )
                            )
                            favorites = library.favorites()
                        }
                    }
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = if (isFavorite) "移出本地书架" else "加入本地书架"
                    )
                }
            }
        }

        if (route == ROUTE_READER) {
            val view = LocalView.current
            val window = (context as? android.app.Activity)?.window
            DisposableEffect(view, awake) {
                val previous = view.keepScreenOn
                view.keepScreenOn = previous || awake
                onDispose { view.keepScreenOn = previous }
            }
            DisposableEffect(window, brightness) {
                val previous = window?.attributes?.screenBrightness
                if (window != null && brightness >= 0) {
                    window.attributes = window.attributes.apply { screenBrightness = brightness }
                }
                onDispose {
                    if (window != null && previous != null) {
                        window.attributes = window.attributes.apply { screenBrightness = previous }
                    }
                }
            }
            if (readerControlsVisible && showBrightness) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Slider(
                        value = if (brightness < 0) 0.5f else brightness,
                        onValueChange = { brightness = it },
                        onValueChangeFinished = { readerSettings.edit().putFloat("brightness", brightness).apply() },
                        valueRange = 0.02f..1f, modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        brightness = -1f
                        readerSettings.edit().remove("brightness").apply()
                    }) { Text("跟随系统") }
                }
            }
        }
        val tabs = listOf(ROUTE_SEARCH, ROUTE_LIBRARY, ROUTE_ACCOUNT)
        if (route in tabs && !(route == ROUTE_ACCOUNT && loginForDetail)) {
            PrimaryTabRow(selectedTabIndex = tabs.indexOf(route)) {
                Tab(
                    selected = route == ROUTE_SEARCH,
                    onClick = { route = ROUTE_SEARCH },
                    text = { Text("搜索") }
                )
                Tab(
                    selected = route == ROUTE_LIBRARY,
                    onClick = {
                        favorites = library.favorites()
                        history = library.history()
                        route = ROUTE_LIBRARY
                    },
                    text = { Text("本地书架") }
                )
                Tab(
                    selected = route == ROUTE_ACCOUNT,
                    onClick = { route = ROUTE_ACCOUNT },
                    text = { Text("账号与收藏") }
                )
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            when (route) {
                ROUTE_ACCOUNT -> accountState.SaveableStateProvider("cloud") {
                    JmAccountScreen(account, login = login, onSignedIn = { if (loginForDetail) goBack() }) { item ->
                        loginForDetail = false
                        selectedId = item.id
                        selectedTitle = item.title
                        selectedComicTitle = item.title
                        selectedCoverUrl = item.coverUrl
                        returnToLibrary = false
                        detailOrigin = ROUTE_ACCOUNT
                        if (album?.id != item.id) album = null
                        route = ROUTE_DETAIL
                    }
                }
                ROUTE_SEARCH -> SearchContent(
                    history = searchHistory,
                    gridState = resultGrid,
                    query = query,
                    filters = filters,
                    onFilters = {
                        filters = it
                        submittedQuery = query.trim()
                        page = 1
                        searchAttempt++
                        resultPage = null
                    },
                    onQueryChange = { query = it },
                    resultPage = resultPage,
                    loading = isLoadingOnRoute(loadingRoute, ROUTE_SEARCH),
                    error = errorMessageOnRoute(routeError, ROUTE_SEARCH),
                    onRetry = { searchAttempt++ },
                    onSearch = {
                        val request = comicSearchRequestForSubmission(
                            query = query,
                            currentRequest = searchRequestKey,
                            failedRequest = routeError?.searchRequestKey
                        )
                        if (request != null) {
                            searchHistory.record(SearchArea.COMIC, request.query)
                            query = request.query
                            submittedQuery = request.query
                            page = request.page
                            searchAttempt = request.attempt
                            routeError = null
                            resultPage = null
                        } else {
                            submittedQuery = ""
                            page = 1
                            searchAttempt++
                            routeError = null
                            resultPage = null
                        }
                    },
                    onPageChange = { nextPage ->
                        page = nextPage
                        resultPage = null
                    },
                    onSelect = { item ->
                        selectedId = item.id
                        selectedTitle = item.title
                        selectedComicTitle = item.title
                        selectedCoverUrl = item.coverUrl
                        returnToLibrary = false
                        detailOrigin = ROUTE_SEARCH
                        if (album?.id != item.id) album = null
                        route = ROUTE_DETAIL
                    }
                )
                ROUTE_LIBRARY -> LibraryContent(
                    gridState = libraryGrid,
                    favorites = favorites,
                    history = history,
                    onBrowse = { route = ROUTE_SEARCH },
                    onOpenFavorite = { item ->
                        detailOrigin = ROUTE_LIBRARY
                        selectedId = item.albumId
                        selectedTitle = item.title
                        selectedComicTitle = item.title
                        selectedCoverUrl = item.coverUrl
                        returnToLibrary = true
                        if (album?.id != item.albumId) album = null
                        route = ROUTE_DETAIL
                    },
                    onResume = { item ->
                        selectedId = item.albumId
                        selectedTitle = item.chapterTitle.ifBlank { item.title }
                        selectedComicTitle = item.title
                        selectedCoverUrl = item.coverUrl
                        selectedChapterId = item.chapterId
                        resumePageIndex = item.pageIndex
                        if (
                            shouldLoadReaderImages(
                                readerImagesOwner,
                                item.albumId,
                                item.chapterId
                            )
                        ) {
                            readerImages = emptyList()
                            readerImagesOwner = null
                        }
                        returnToLibrary = true
                        route = ROUTE_READER
                    },
                    onRemoveHistory = { item ->
                        library.removeHistory(item.albumId)
                        history = library.history()
                    }
                )
                ROUTE_DETAIL -> DetailContent(
                    album = album,
                    loading = isLoadingOnRoute(loadingRoute, ROUTE_DETAIL),
                    error = errorMessageOnRoute(routeError, ROUTE_DETAIL),
                    onRetry = { detailLoadAttempt++ },
                    onSelectChapter = { chapter ->
                        openChapter(chapter)
                    }
                )
                ROUTE_READER -> ReaderContent(
                    fraction = readerWidth.fraction,
                    paged = paged,
                    controlsVisible = readerControlsVisible,
                    onToggleControls = {
                        readerControlsVisible = !readerControlsVisible
                        if (readerControlsVisible) showBrightness = false
                    },
                    title = selectedTitle,
                    chapters = readerChapters,
                    currentChapterId = selectedChapterId,
                    chapterDirectoryUnavailable = readerChapters.isEmpty(),
                    progressItem = ComicLibraryItem(
                        albumId = selectedId,
                        title = album?.takeIf { it.id == selectedId }?.title ?: selectedComicTitle,
                        coverUrl = album?.takeIf { it.id == selectedId }?.coverUrl ?: selectedCoverUrl,
                        chapterId = selectedChapterId,
                        chapterTitle = selectedTitle
                    ),
                    images = readerImages,
                    preloadPages = readerPrefetchPages,
                    loading = isLoadingOnRoute(loadingRoute, ROUTE_READER),
                    error = errorMessageOnRoute(routeError, ROUTE_READER),
                    onRetry = {
                        refreshReaderChapterId = selectedChapterId
                        readerLoadAttempt++
                    },
                    initialPageIndex = resumePageIndex,
                    onSelectChapter = ::openChapter,
                    onPageChanged = { progress ->
                        if (
                            shouldPersistReaderProgress(
                                progress = progress,
                                activeAlbumId = selectedId,
                                activeChapterId = selectedChapterId,
                                imagesOwner = readerImagesOwner,
                                imageCount = readerImages.size
                            )
                        ) {
                            resumePageIndex = progress.pageIndex.coerceAtLeast(0)
                            library.recordProgress(progress)
                            history = library.history()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun LibraryContent(
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    favorites: List<ComicLibraryItem>,
    history: List<ComicLibraryItem>,
    onBrowse: () -> Unit,
    onOpenFavorite: (ComicLibraryItem) -> Unit,
    onResume: (ComicLibraryItem) -> Unit,
    onRemoveHistory: (ComicLibraryItem) -> Unit
) {
    if (favorites.isEmpty() && history.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("书架还是空的", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onBrowse) { Text("搜索漫画") }
        }
        return
    }

    var search by rememberSaveable { mutableStateOf("") }
    fun matches(item: ComicLibraryItem) = item.title.contains(search.trim(), true) || item.albumId.contains(search.trim())
    val saved = favorites.filter(::matches)
    val recent = history.filter(::matches)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri?.scheme == "content") scope.launch {
            val message = try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { writer ->
                        saved.forEach { writer.appendLine("JM${it.albumId}\t${it.title.replace('\n', ' ')}") }
                    }
                }
                "已导出 ${saved.size} 条收藏"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "导出失败"
            }
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(276.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("搜索书架和阅读记录") },
                trailingIcon = {
                    IconButton(enabled = saved.isNotEmpty(), onClick = { export.launch("Hanjm.txt") }) {
                        Icon(Icons.Default.FileUpload, "导出筛选后的收藏")
                    }
                })
        }
        if (saved.isEmpty() && recent.isEmpty()) item { Text("没有匹配的作品") }
        if (saved.isNotEmpty()) {
            item(key = "favorites-title", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "收藏 · ${saved.size}",
                    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(saved, key = { "favorite/${it.albumId}" }) { item ->
                LibraryItemRow(
                    item = item,
                    subtitle = "打开作品与章节",
                    onClick = { onOpenFavorite(item) }
                )
            }
        }
        if (recent.isNotEmpty()) {
            item(key = "history-title", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "最近阅读 · ${recent.size}",
                    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(recent, key = { "history/${it.albumId}" }) { item ->
                LibraryItemRow(
                    item = item,
                    subtitle = "${item.chapterTitle.ifBlank { "继续阅读" }} · 第 ${item.pageIndex + 1} 页",
                    onClick = { onResume(item) },
                    onRemove = { onRemoveHistory(item) }
                )
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun LibraryItemRow(
    item: ComicLibraryItem,
    subtitle: String,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 92.dp)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = item.coverUrl,
                contentDescription = "${item.title}封面",
                modifier = Modifier
                    .width(60.dp)
                    .height(76.dp),
                contentScale = ContentScale.Crop
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "移除阅读记录")
                }
            }
        }
    }
}

@Composable
private fun <T> ComicChoice(selected: T, values: List<T>, label: (T) -> String, choose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        AssistChip(onClick = { expanded = true }, label = { Text(label(selected)) })
        DropdownMenu(expanded, { expanded = false }) {
            values.forEach { value ->
                DropdownMenuItem(text = { Text(label(value)) }, onClick = {
                    expanded = false
                    choose(value)
                })
            }
        }
    }
}

@Composable
private fun SearchContent(
    history: SearchHistory,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    query: String,
    filters: ComicFilters,
    onFilters: (ComicFilters) -> Unit,
    onQueryChange: (String) -> Unit,
    resultPage: ComicSearchPage?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onSearch: () -> Unit,
    onPageChange: (Int) -> Unit,
    onSelect: (ComicSummary) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("搜索漫画") },
            leadingIcon = if (history.enabled) {{
                SearchHistoryButton(history, SearchArea.COMIC) { onQueryChange(it); onSearch() }
            }} else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            trailingIcon = {
                IconButton(onClick = onSearch) {
                    Icon(Icons.Default.Search, contentDescription = "搜索")
                }
            }
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (query.isBlank()) {
                ComicChoice(filters.category, Category.entries,
                    { if (it == Category.ALL) "全部分类" else it.description }) {
                    onFilters(filters.copy(category = it))
                }
            } else {
                ComicChoice(filters.field, SearchMainTag.entries, { it.description }) {
                    onFilters(filters.copy(field = it))
                }
            }
            ComicChoice(filters.order, OrderBy.entries, {
                when (it) {
                    OrderBy.LATEST -> "最新"
                    OrderBy.MOST_VIEWED -> "最多观看"
                    OrderBy.MOST_LIKED -> "最多喜欢"
                    OrderBy.MOST_IMAGES -> "图片最多"
                }
            }) { onFilters(filters.copy(order = it)) }
            ComicChoice(filters.time, TimeOption.entries, {
                when (it) {
                    TimeOption.ALL -> "全部时间"
                    TimeOption.TODAY -> "今天"
                    TimeOption.WEEK -> "本周"
                    TimeOption.MONTH -> "本月"
                }
            }) { onFilters(filters.copy(time = it)) }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    HanimeLoadingContent()
                }
                error != null -> RetryMessage(error, onRetry)
                resultPage == null -> CenterMessage("搜索漫画")
                resultPage.items.isEmpty() -> CenterMessage("没有找到作品")
                else -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(276.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(resultPage.items, key = { it.id }) { item ->
                            SearchResultRow(item = item, onClick = { onSelect(item) })
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = { onPageChange(resultPage.page - 1) },
                                    enabled = resultPage.page > 1
                                ) { Text("上一页") }
                                Text("${resultPage.page} / ${resultPage.totalPages.coerceAtLeast(1)}")
                                Button(
                                    onClick = { onPageChange(resultPage.page + 1) },
                                    enabled = resultPage.page < resultPage.totalPages
                                ) { Text("下一页") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SearchResultRow(item: ComicSummary, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 112.dp)
                .padding(8.dp)
        ) {
            AsyncImage(
                model = item.coverUrl,
                contentDescription = "${item.title}封面",
                modifier = Modifier
                    .width(72.dp)
                    .height(96.dp),
                contentScale = ContentScale.Crop
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    item.authors.joinToString().ifBlank { "作者未知" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    item.tags.take(4).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DetailContent(
    album: ComicDetail?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onSelectChapter: (ChapterSummary) -> Unit
) {
    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            HanimeLoadingContent()
        }
        error != null -> RetryMessage(error, onRetry)
        album == null -> CenterMessage("作品详情不可用")
        else -> ChapterGrid(album, onSelectChapter)
    }
}

@Composable
private fun AlbumOverview(album: ComicDetail) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                AsyncImage(
                    model = album.coverUrl,
                    contentDescription = "${album.title}封面",
                    modifier = Modifier
                        .width(112.dp)
                        .height(150.dp),
                    contentScale = ContentScale.Crop
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        album.authors.joinToString().ifBlank { "作者未知" },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        album.tags.take(8).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        album.description.ifBlank { " " },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
}

@Composable
private fun ChapterGrid(album: ComicDetail, onSelectChapter: (ChapterSummary) -> Unit) {
            val offline = OfflineLibrary.get(LocalContext.current)
            val downloads by offline.chapters.collectAsState()
            fun download(chapter: ChapterSummary) {
                if (!chapter.id.matches(Regex("[0-9]{1,32}"))) return
                val chapterTitle = chapter.title.ifBlank { "第 ${chapter.sortOrder} 章" }
                offline.enqueue(LocalChapter(chapter.id, "${album.title} · $chapterTitle",
                    albumId = album.id, albumTitle = album.title,
                    chapterTitle = chapterTitle, sortOrder = chapter.sortOrder))
            }
            var confirm by remember(album.id) { mutableStateOf(false) }
            var comments by rememberSaveable(album.id) { mutableStateOf(false) }
            if (comments) ComicComments(album.id) { comments = false }
            if (confirm) {
                androidx.compose.material3.AlertDialog(onDismissRequest = { confirm = false },
                    title = { Text("下载全部 ${album.chapters.size} 章？") },
                    confirmButton = { TextButton(onClick = {
                        confirm = false
                        album.chapters.forEach(::download)
                    }) { Text("下载") } },
                    dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(184.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { AlbumOverview(album) }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    val context = LocalContext.current
                    val saved = remember(album.id) {
                        ComicLibraryStore(context.getSharedPreferences("dual_deck_preferences", 0))
                            .history().find { it.albumId == album.id }
                    }
                    val resume = album.chapters.firstOrNull { it.id == saved?.chapterId }
                    val start = resume ?: album.chapters.firstOrNull()
                    androidx.compose.material3.Button(
                        onClick = { start?.let(onSelectChapter) }, enabled = start != null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (resume != null && saved != null) "继续阅读 · 第 ${saved.pageIndex + 1} 页"
                            else if (start == null) "暂无章节" else "开始阅读")
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("章节 · ${album.chapters.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { comments = true }) { Text("评论") }
                        if (album.chapters.size > 1) {
                            TextButton(onClick = { confirm = true }) { Text("下载全部") }
                        }
                    }
                }
                items(album.chapters, key = { it.id }) { chapter ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectChapter(chapter) },
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(chapter.title.ifBlank { "第 ${chapter.sortOrder} 章" },
                                modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 14.dp),
                                style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                                overflow = TextOverflow.Ellipsis)
                            val state = downloads.firstOrNull { it.id == chapter.id }?.state
                            when (state) {
                                Transfer.COMPLETE -> Icon(Icons.Default.DownloadDone, "已离线", Modifier.padding(12.dp))
                                Transfer.ACTIVE, Transfer.QUEUED -> CircularProgressIndicator(
                                    Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                                else -> IconButton(onClick = { download(chapter) }) {
                                    Icon(Icons.Default.Download, "下载章节")
                                }
                            }
                        }
                    }
                }
            }
}

@Composable
@OptIn(FlowPreview::class)
private fun ReaderContent(
    fraction: Float,
    paged: Boolean,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit,
    title: String,
    chapters: List<ChapterSummary>,
    currentChapterId: String,
    chapterDirectoryUnavailable: Boolean,
    progressItem: ComicLibraryItem,
    images: List<io.github.jukomu.jmcomic.api.model.JmImage>,
    preloadPages: Int,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    initialPageIndex: Int,
    onSelectChapter: (ChapterSummary) -> Unit,
    onPageChanged: (ComicLibraryItem) -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialPageIndex.coerceAtLeast(0))
    val pager = rememberPagerState { images.size }
    if (!loading && error == null) ReaderKeys(paged, images.size, pager, listState)
    var previousMode by remember(currentChapterId) { mutableStateOf(paged) }
    fun currentPage() = if (previousMode) pager.currentPage else listState.firstVisibleItemIndex
    val visibleImageIndices by remember(listState) {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.mapTo(mutableSetOf()) { it.index }
        }
    }
    var restored by remember(currentChapterId) { mutableStateOf(false) }
    val currentOnPageChanged by rememberUpdatedState(onPageChanged)
    val currentProgressItem by rememberUpdatedState(progressItem)

    LaunchedEffect(images, loading, paged, currentChapterId) {
        val target = if (restored) currentPage() else initialPageIndex
        if (!loading && images.isNotEmpty()) {
            val index = target.coerceIn(0, images.lastIndex)
            if (!restored || previousMode != paged || target != index) {
                if (paged) {
                    pager.scrollToPage(index)
                } else {
                    listState.scrollToItem(index)
                }
            }
            previousMode = paged
            restored = true
        }
    }

    LaunchedEffect(images, loading, paged, error, preloadPages) {
        if (loading || error != null || images.isEmpty()) return@LaunchedEffect
        val prefetchJobs = mutableMapOf<Int, Job>()
        var previousIndex: Int? = null
        try {
            snapshotFlow { currentPage().coerceIn(0, images.lastIndex) }
                .distinctUntilChanged()
                .collect { index ->
                    val wantedIndices = readerPrefetchPageIndices(
                        currentPageIndex = index,
                        pageCount = images.size,
                        previousPageIndex = previousIndex,
                        requestedPages = preloadPages
                    ).toSet()
                    previousIndex = index
                    (prefetchJobs.keys - wantedIndices).forEach { staleIndex ->
                        prefetchJobs.remove(staleIndex)?.cancel()
                    }
                    (wantedIndices - prefetchJobs.keys).forEach { pageIndex ->
                        prefetchJobs[pageIndex] = launch {
                            JmRepository.prefetchReaderPage(
                                context = context,
                                image = images[pageIndex],
                                chapterId = currentChapterId,
                                pageIndex = pageIndex
                            )
                        }
                    }
                }
        } finally {
            prefetchJobs.values.forEach { it.cancel() }
        }
    }

    LaunchedEffect(listState, images, loading) {
        if (!loading && images.isNotEmpty()) {
            snapshotFlow { currentPage() }
                .distinctUntilChanged()
                .debounce(600)
                .collect { index ->
                    if (restored) {
                        currentOnPageChanged(currentProgressItem.copy(pageIndex = index))
                    }
                }
        }
    }

    DisposableEffect(images, progressItem.albumId, progressItem.chapterId) {
        val itemToSave = progressItem
        onDispose {
            readerDisposePageIndex(
                isRestored = restored,
                firstVisibleItemIndex = currentPage(),
                imageCount = images.size
            )?.let { pageIndex ->
                currentOnPageChanged(itemToSave.copy(pageIndex = pageIndex))
            }
        }
    }

    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            HanimeLoadingContent()
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(controlsVisible) {
                    detectTapGestures { onToggleControls() }
                }
        ) {
            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val viewportHeight = maxHeight
                when {
                    error != null -> RetryMessage(error, onRetry)
                    images.isEmpty() -> Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("此章节没有可显示的页面")
                        TextButton(onClick = onRetry) {
                            Text("重新加载")
                        }
                    }
                    paged -> HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { index ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Box(Modifier.fillMaxSize(fraction)) {
                                ReaderImage(
                                    context = context,
                                    image = images[index],
                                    title = title,
                                    chapterId = currentChapterId,
                                    pageIndex = index,
                                    shouldLoad = true,
                                    onRefreshChapter = onRetry,
                                    fitPage = true
                                )
                            }
                        }
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        state = listState
                    ) {
                        itemsIndexed(
                            images,
                            key = { index, _ -> "$currentChapterId:$index" }
                        ) { index, image ->
                            // Keep the last page top-alignable before its image dimensions are known.
                            val pageModifier = if (index == images.lastIndex) {
                                Modifier.heightIn(min = viewportHeight)
                            } else {
                                Modifier
                            }
                            Box(pageModifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                                Box(Modifier.fillMaxWidth(fraction)) {
                                    ReaderImage(
                                        context = context,
                                        image = image,
                                        title = title,
                                        chapterId = currentChapterId,
                                        pageIndex = index,
                                        shouldLoad = index in visibleImageIndices,
                                        onRefreshChapter = onRetry
                                    )
                                }
                            }
                        }
                    }
                }
            }
            val currentIndex = chapters.indexOfFirst { it.id == currentChapterId }
            if (controlsVisible && images.isNotEmpty()) {
                Text("${currentPage() + 1} / ${images.size}", modifier = Modifier.align(Alignment.CenterHorizontally),
                    style = MaterialTheme.typography.labelSmall)
            }
            if (controlsVisible && currentIndex >= 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(
                        onClick = {
                            adjacentChapter(chapters, currentChapterId, -1)?.let(onSelectChapter)
                        },
                        enabled = adjacentChapter(chapters, currentChapterId, -1) != null
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        Text("上一章")
                    }
                    Text(
                        "第 ${currentIndex + 1} / ${chapters.size} 章",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            adjacentChapter(chapters, currentChapterId, 1)?.let(onSelectChapter)
                        },
                        enabled = adjacentChapter(chapters, currentChapterId, 1) != null
                    ) {
                        Text("下一章")
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    }
                }
            } else if (controlsVisible && chapterDirectoryUnavailable) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onRetry) {
                        Text("重新载入章节目录")
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderImage(
    context: android.content.Context,
    image: io.github.jukomu.jmcomic.api.model.JmImage,
    title: String,
    chapterId: String,
    pageIndex: Int,
    shouldLoad: Boolean,
    onRefreshChapter: () -> Unit,
    fitPage: Boolean = false
) {
    val requestedWidth = LocalWindowInfo.current.containerSize.width.coerceAtLeast(1)
    var retryAttempt by remember(image) { mutableIntStateOf(0) }
    val requestKey = ComicImageRequestKey.from(image, requestedWidth, retryAttempt)
    val resultState = remember(requestKey) { mutableStateOf<Result<Bitmap>?>(null) }
    LaunchedEffect(requestKey, shouldLoad) {
        if (shouldStartReaderImageLoad(shouldLoad, resultState.value != null)) {
            resultState.value = try {
                Result.success(
                    JmRepository.imageBitmap(
                        context = context,
                        image = image,
                        requestedWidth = requestedWidth,
                        chapterId = chapterId,
                        pageIndex = pageIndex
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }
    val result = resultState.value

    val bitmap = result?.getOrNull()
    if (result == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp),
            contentAlignment = Alignment.Center
        ) {
            SittingCatLoadingAnimation(modifier = Modifier.size(48.dp))
        }
    } else if (bitmap == null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("本页图片暂时无法载入", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = {
                retryAttempt++
                onRefreshChapter()
            }) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Text("重试")
            }
        }
    } else {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "$title 第${image.sortOrder()}页",
            modifier = if (fitPage) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
            contentScale = if (fitPage) ContentScale.Fit else ContentScale.FillWidth
        )
    }
}

@Composable
private fun CenterMessage(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RetryMessage(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onRetry) {
            Text("重试")
        }
    }
}

internal suspend fun <T> requestOrNull(
    request: suspend () -> T,
    onFailure: () -> Unit
): T? {
    return try {
        request().also { currentCoroutineContext().ensureActive() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        onFailure()
        null
    }
}
