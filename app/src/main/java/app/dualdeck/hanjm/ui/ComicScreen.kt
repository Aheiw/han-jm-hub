package app.dualdeck.hanjm.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import app.dualdeck.hanjm.data.ChapterSummary
import app.dualdeck.hanjm.data.ComicLibraryItem
import app.dualdeck.hanjm.data.ComicLibraryStore
import app.dualdeck.hanjm.data.ComicDetail
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.JmRepository
import app.dualdeck.hanjm.data.adjacentChapter
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

private const val ROUTE_SEARCH = "search"
private const val ROUTE_LIBRARY = "library"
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
    albumLoader: (suspend (String) -> ComicDetail)? = null,
    returnToFeedOnBack: Boolean = false,
    onReturnToFeed: () -> Unit = {},
    resumeRequest: ComicLibraryItem? = null,
    onResumeRequestHandled: () -> Unit = {},
    openRequest: FeedOpenRequest.Comic? = null,
    onOpenRequestHandled: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val library = remember(context) {
        ComicLibraryStore(context.getSharedPreferences("dual_deck_preferences", 0))
    }
    var route by rememberSaveable { mutableStateOf(ROUTE_SEARCH) }
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var hasSearched by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var searchAttempt by rememberSaveable { mutableIntStateOf(0) }
    var detailLoadAttempt by rememberSaveable { mutableIntStateOf(0) }
    var readerLoadAttempt by rememberSaveable { mutableIntStateOf(0) }
    var selectedId by rememberSaveable { mutableStateOf("") }
    var selectedTitle by rememberSaveable { mutableStateOf("") }
    var selectedComicTitle by rememberSaveable { mutableStateOf("") }
    var selectedCoverUrl by rememberSaveable { mutableStateOf("") }
    var selectedChapterId by rememberSaveable { mutableStateOf("") }
    var returnToLibrary by rememberSaveable { mutableStateOf(false) }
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
        if (shouldLoadComicAlbum(album?.id, item.albumId)) album = null
        route = ROUTE_READER
        onResumeRequestHandled()
    }

    LaunchedEffect(openRequest?.requestId) {
        val request = openRequest ?: return@LaunchedEffect
        val item = request.item
        selectedId = item.id
        selectedTitle = item.title
        selectedComicTitle = item.title
        selectedCoverUrl = item.coverUrl
        selectedChapterId = ""
        resumePageIndex = 0
        returnToLibrary = false
        if (album?.id != item.id) album = null
        route = ROUTE_DETAIL
        onOpenRequestHandled(request.requestId)
    }

    fun openChapter(chapter: ChapterSummary) {
        val currentAlbum = album?.takeIf { it.id == selectedId }
        selectedChapterId = chapter.id
        selectedTitle = chapter.title.ifBlank { "第 ${chapter.sortOrder} 章" }
        resumePageIndex = 0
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
                chapterTitle = selectedTitle
            )
        )
        history = library.history()
        route = ROUTE_READER
    }

    fun handleBack() {
        if (route == ROUTE_DETAIL && returnToFeedOnBack) {
            route = ROUTE_SEARCH
            onReturnToFeed()
            return
        }
        route = when {
            route == ROUTE_READER -> readerBackRoute(returnToLibrary)
            route == ROUTE_LIBRARY -> ROUTE_SEARCH
            returnToLibrary -> ROUTE_LIBRARY
            else -> ROUTE_SEARCH
        }
    }

    BackHandler(
        enabled = route == ROUTE_DETAIL || route == ROUTE_READER || route == ROUTE_LIBRARY
    ) {
        handleBack()
    }

    LaunchedEffect(route, selectedId, selectedChapterId, detailLoadAttempt, readerLoadAttempt) {
        when (route) {
            ROUTE_DETAIL -> {
                if (shouldLoadComicAlbum(album?.id, selectedId)) {
                    loadingRoute = ROUTE_DETAIL
                    routeError = null
                    album = requestOrNull(
                        request = {
                            albumLoader?.invoke(selectedId) ?: JmRepository.album(selectedId)
                        },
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
                if (!loadAlbum && !loadImages) return@LaunchedEffect

                loadingRoute = ROUTE_READER
                routeError = null
                if (loadAlbum) {
                    album = requestOrNull(
                        request = {
                            albumLoader?.invoke(requestedAlbumId)
                                ?: JmRepository.album(requestedAlbumId)
                        },
                        onFailure = {}
                    )
                }
                if (loadImages) {
                    val images = requestOrNull(
                        request = { JmRepository.chapterImages(requestedChapterId) },
                        onFailure = {
                            routeError = ComicRouteError(ROUTE_READER, "章节暂时无法载入")
                        }
                    )
                    if (
                        images != null &&
                        selectedId == requestedAlbumId &&
                        selectedChapterId == requestedChapterId
                    ) {
                        readerImages = images
                        readerImagesOwner = ReaderImagesOwner(requestedAlbumId, requestedChapterId)
                    }
                }
                loadingRoute = null
            }
        }
    }

    val searchRequestKey = ComicSearchRequestKey(submittedQuery, page, searchAttempt)
    LaunchedEffect(route, hasSearched, searchRequestKey, resultPage == null) {
        if (route == ROUTE_SEARCH && hasSearched && submittedQuery.isNotBlank() && resultPage == null) {
            loadingRoute = ROUTE_SEARCH
            routeError = null
            resultPage = requestOrNull(
                request = { JmRepository.search(submittedQuery, page) },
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
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (route == ROUTE_DETAIL || route == ROUTE_READER) {
                IconButton(
                    onClick = ::handleBack
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
            Text(
                text = when (route) {
                    ROUTE_READER -> selectedTitle
                    ROUTE_DETAIL -> album?.title ?: selectedTitle
                    ROUTE_LIBRARY -> "漫画书架"
                    else -> "JM 漫画"
                },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (route == ROUTE_DETAIL && album != null) {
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
                        contentDescription = if (isFavorite) "取消收藏" else "收藏作品"
                    )
                }
            }
        }

        if (route == ROUTE_SEARCH || route == ROUTE_LIBRARY) {
            PrimaryTabRow(selectedTabIndex = if (route == ROUTE_SEARCH) 0 else 1) {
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
                    text = { Text("书架") }
                )
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            when (route) {
                ROUTE_SEARCH -> SearchContent(
                    query = query,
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
                            query = request.query
                            submittedQuery = request.query
                            page = request.page
                            searchAttempt = request.attempt
                            hasSearched = true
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
                        if (album?.id != item.id) album = null
                        route = ROUTE_DETAIL
                    }
                )
                ROUTE_LIBRARY -> LibraryContent(
                    favorites = favorites,
                    history = history,
                    onBrowse = { route = ROUTE_SEARCH },
                    onOpenFavorite = { item ->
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
                    loading = isLoadingOnRoute(loadingRoute, ROUTE_READER),
                    error = errorMessageOnRoute(routeError, ROUTE_READER),
                    onRetry = {
                        readerImagesOwner = null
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (favorites.isNotEmpty()) {
            item(key = "favorites-title") {
                Text(
                    "收藏 · ${favorites.size}",
                    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(favorites, key = { "favorite/${it.albumId}" }) { item ->
                LibraryItemRow(
                    item = item,
                    subtitle = "打开作品与章节",
                    onClick = { onOpenFavorite(item) }
                )
            }
        }
        if (history.isNotEmpty()) {
            item(key = "history-title") {
                Text(
                    "最近阅读 · ${history.size}",
                    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(history, key = { "history/${it.albumId}" }) { item ->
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
private fun SearchContent(
    query: String,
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
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            trailingIcon = {
                IconButton(onClick = onSearch) {
                    Icon(Icons.Default.Search, contentDescription = "搜索")
                }
            }
        )
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                error != null -> RetryMessage(error, onRetry)
                resultPage == null -> CenterMessage("搜索漫画")
                resultPage.items.isEmpty() -> CenterMessage("没有找到作品")
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(resultPage.items, key = { it.id }) { item ->
                            SearchResultRow(item = item, onClick = { onSelect(item) })
                        }
                        item {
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
private fun SearchResultRow(item: ComicSummary, onClick: () -> Unit) {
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
            CircularProgressIndicator()
        }
        error != null -> RetryMessage(error, onRetry)
        album == null -> CenterMessage("作品详情不可用")
        else -> Column(modifier = Modifier.fillMaxSize()) {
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
            Text(
                "章节 · ${album.chapters.size}",
                modifier = Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(album.chapters, key = { it.id }) { chapter ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectChapter(chapter) },
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            chapter.title.ifBlank { "第 ${chapter.sortOrder} 章" },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(FlowPreview::class)
private fun ReaderContent(
    title: String,
    chapters: List<ChapterSummary>,
    currentChapterId: String,
    chapterDirectoryUnavailable: Boolean,
    progressItem: ComicLibraryItem,
    images: List<io.github.jukomu.jmcomic.api.model.JmImage>,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    initialPageIndex: Int,
    onSelectChapter: (ChapterSummary) -> Unit,
    onPageChanged: (ComicLibraryItem) -> Unit
) {
    val listState = rememberLazyListState()
    val visibleImageIndices by remember(listState) {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.mapTo(mutableSetOf()) { it.index }
        }
    }
    var restored by remember { mutableStateOf(false) }
    val currentOnPageChanged by rememberUpdatedState(onPageChanged)
    val currentProgressItem by rememberUpdatedState(progressItem)

    LaunchedEffect(images, loading) {
        restored = false
        if (!loading && images.isNotEmpty()) {
            listState.scrollToItem(initialPageIndex.coerceIn(0, images.lastIndex))
            restored = true
        }
    }

    LaunchedEffect(listState, images, loading) {
        if (!loading && images.isNotEmpty()) {
            snapshotFlow { listState.firstVisibleItemIndex }
                .distinctUntilChanged()
                .debounce(600)
                .collect { index ->
                    if (restored) currentOnPageChanged(currentProgressItem.copy(pageIndex = index))
                }
        }
    }

    DisposableEffect(images, progressItem.albumId, progressItem.chapterId) {
        val itemToSave = progressItem
        onDispose {
            readerDisposePageIndex(
                isRestored = restored,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                imageCount = images.size
            )?.let { pageIndex ->
                currentOnPageChanged(itemToSave.copy(pageIndex = pageIndex))
            }
        }
    }

    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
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
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        state = listState
                    ) {
                        itemsIndexed(
                            images,
                            key = { _, image -> image }
                        ) { index, image ->
                            ReaderImage(
                                image = image,
                                title = title,
                                shouldLoad = index in visibleImageIndices
                            )
                        }
                    }
                }
            }
            val currentIndex = chapters.indexOfFirst { it.id == currentChapterId }
            if (currentIndex >= 0) {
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
            } else if (chapterDirectoryUnavailable) {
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
    image: io.github.jukomu.jmcomic.api.model.JmImage,
    title: String,
    shouldLoad: Boolean
) {
    val requestedWidth = LocalWindowInfo.current.containerSize.width.coerceAtLeast(1)
    var retryAttempt by remember(image) { mutableIntStateOf(0) }
    val requestKey = ComicImageRequestKey.from(image, requestedWidth, retryAttempt)
    val resultState = remember(requestKey) { mutableStateOf<Result<Bitmap>?>(null) }
    LaunchedEffect(requestKey, shouldLoad) {
        if (shouldStartReaderImageLoad(shouldLoad, resultState.value != null)) {
            resultState.value = try {
                Result.success(JmRepository.imageBitmap(image, requestedWidth))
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
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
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
            TextButton(onClick = { retryAttempt++ }) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Text("重试")
            }
        }
    } else {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "$title 第${image.sortOrder()}页",
            modifier = Modifier.fillMaxWidth(),
            contentScale = ContentScale.FillWidth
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
