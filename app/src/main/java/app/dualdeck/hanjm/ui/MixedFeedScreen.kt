package app.dualdeck.hanjm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.platform.LocalFocusManager
import kotlin.random.Random
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ImageNotSupported
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.R
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.ComicFilters
import app.dualdeck.hanjm.data.UNCLASSIFIED_MEDIA_TAG
import io.github.jukomu.jmcomic.api.enums.SearchMainTag
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.FeedMediaFilter
import app.dualdeck.hanjm.data.FeedPageState
import app.dualdeck.hanjm.data.HanimeRepository
import app.dualdeck.hanjm.data.HanimeHttpStatusException
import app.dualdeck.hanjm.data.VideoFilters
import app.dualdeck.hanjm.data.VideoShelf
import app.dualdeck.hanjm.data.hanimeVerificationUrl
import app.dualdeck.hanjm.data.HANIME_CLOUDFLARE_CHALLENGE_ERROR
import app.dualdeck.hanjm.data.HanimeSearchPage
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.JmRepository
import app.dualdeck.hanjm.data.MixedFeedItem
import app.dualdeck.hanjm.data.filterMediaFeed
import app.dualdeck.hanjm.data.mediaFeedTags
import app.dualdeck.hanjm.data.mixMediaFeed
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import app.dualdeck.hanjm.data.JmSession

internal class SourcePages<T> {
    var key by mutableStateOf<Any?>(null)
    var state by mutableStateOf(FeedPageState<T>())
    var original: Pair<Any, FeedPageState<T>>? = null
    var tags by mutableStateOf(emptyMap<String, List<String>>())
    var choices by mutableStateOf(emptyList<String>())
    var request by mutableIntStateOf(0)
    var verificationUrl by mutableStateOf<String?>(null)
    var handled = 0
    var useDefault = false
}

internal class DiscoveryState {
    val videos = SourcePages<HanimeVideoItem>()
    val comics = SourcePages<ComicSummary>()
    private val comicFavoriteTagsMutex = kotlinx.coroutines.sync.Mutex()
    private var comicFavoriteTagsKey: Pair<Int, String>? = null
    private var comicFavoriteTagsLoaded = false
    private var cachedComicFavoriteTags = emptyList<String>()

    suspend fun comicFavoriteTags(
        generation: Int,
        owner: String,
        fetch: suspend () -> List<String>
    ): List<String> = comicFavoriteTagsMutex.withLock {
        val key = generation to owner
        if (comicFavoriteTagsKey != key) {
            comicFavoriteTagsKey = key
            comicFavoriteTagsLoaded = false
            cachedComicFavoriteTags = emptyList()
        }
        if (!comicFavoriteTagsLoaded) {
            cachedComicFavoriteTags = fetch().distinct()
            comicFavoriteTagsLoaded = true
        }
        cachedComicFavoriteTags
    }

    val videoUpdates = NewestFirstFeed<HanimeVideoItem, VideoInterestSource>(
        id = HanimeVideoItem::videoCode,
        order = Comparator { left, right ->
            val now = System.currentTimeMillis()
            (uploadMillis(right.uploadTime, now) ?: Long.MIN_VALUE)
                .compareTo(uploadMillis(left.uploadTime, now) ?: Long.MIN_VALUE)
        }
    )
    val comicUpdates = NewestFirstFeed<ComicSummary, ComicInterestSource>(
        id = ComicSummary::id,
        order = Comparator { left, right ->
            (right.id.toLongOrNull() ?: Long.MIN_VALUE)
                .compareTo(left.id.toLongOrNull() ?: Long.MIN_VALUE)
        }
    )
}

@Composable
internal fun <T> loadPages(
    source: SourcePages<T>, key: Any, session: Any, filtered: Boolean, enabled: Boolean,
    id: (T) -> String, fetch: suspend (Int) -> Pair<List<T>, Int>
): FeedPageState<T> {
    val request = key to session
    val latest by rememberUpdatedState(fetch)
    LaunchedEffect(request, enabled, source.request) {
        if (!enabled) return@LaunchedEffect
        val changed = source.key != request
        if (changed) {
            source.useDefault = false
            if ((source.key as? Pair<*, *>)?.second != session) {
                source.original = null
                source.choices = emptyList()
                source.tags = emptyMap()
            } else if (filtered && source.original == null) {
                source.original = checkNotNull(source.key) to source.state
            }
            source.key = request
            source.state = source.original?.takeIf { it.first == request }?.second ?: FeedPageState()
            if (!filtered) source.original = null
        }
        val before = source.state
        val requested = source.handled != source.request
        source.handled = source.request
        if (!requested && !before.isLoading && (before.nextPage > 1 || before.error != null)) return@LaunchedEffect
        val loading = before.copy(isLoading = false).startLoading(retry = true)
        if (!loading.isLoading) return@LaunchedEffect
        source.verificationUrl = null
        source.state = loading
        try {
            val (items, total) = latest(loading.nextPage)
            ensureActive()
            source.state = loading.completePage(loading.nextPage, items, total, id)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            ensureActive()
            source.verificationUrl = (e as? HanimeHttpStatusException)?.verificationUrl
            source.state = loading.fail(e.message ?: "暂时无法加载")
        }
    }
    return when {
        !enabled -> FeedPageState(totalPages = 0)
        source.key != request -> FeedPageState(isLoading = true)
        else -> source.state
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MixedFeedScreen(
    modifier: Modifier = Modifier,
    retained: DiscoveryState = remember { DiscoveryState() },
    listState: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
    onOpenVideo: (HanimeVideoItem) -> Unit,
    onOpenComic: (ComicSummary) -> Unit,
    onVerify: (String) -> Unit = {},
    videoSearch: (suspend (String, Int) -> HanimeSearchPage)? = null,
    comicSearch: (suspend (String, Int) -> ComicSearchPage)? = null,
    videoTagLookup: (suspend (String) -> List<String>)? = null,
    comicTagLookup: suspend (String) -> List<String> = { JmRepository.album(it).tags },
    taggedVideoSearch: (suspend (String, String, Int) -> HanimeSearchPage)? = null,
    taggedComicSearch: (suspend (String, Int) -> ComicSearchPage)? = null
) {
    val context = LocalContext.current
    val repo = remember { HanimeRepository() }
    var q by rememberSaveable { mutableStateOf(DiscoveryQuery()) }
    var reload by rememberSaveable { mutableIntStateOf(Random.nextInt()) }
    var refreshing by remember { mutableStateOf(false) }
    val reloadFeed: () -> Unit = { refreshing = true; reload++ }
    var manualLoadMoreGeneration by remember { mutableIntStateOf(0) }
    val mediaFilter = when(q.mode) { 2 -> FeedMediaFilter.VIDEO; 3 -> FeedMediaFilter.COMIC; else -> FeedMediaFilter.ALL }
    val showV = mediaFilter != FeedMediaFilter.COMIC
    val showC = mediaFilter != FeedMediaFilter.VIDEO
    val defaultFeed = showV && showC && q.video.isBlank() && q.comic.isBlank() &&
        q.left.count == 0 && q.right.count == 0
    val personal = remember { context.getSharedPreferences("reader_settings", 0).getBoolean("personal", true) }
    val member by JmSession.member.collectAsState()
    val useV = personal && showV && q.video.isBlank() && q.left.count == 0 && videoSearch == null
    val useC = personal && showC && q.comic.isBlank() && q.right.count == 0 && comicSearch == null
    val owner by androidx.compose.runtime.key(useV, reload) {
        produceState<String?>(if (useV) null else "") { if (useV) value = optional { repo.profileId() }.orEmpty() }
    }
    val jm = member.takeIf { useC }
    val tags = remember(owner) { owner?.takeIf(String::isNotBlank)?.let {
        context.getSharedPreferences("video_interests", 0).getString(it, "").orEmpty().interests()
    }.orEmpty() }
    val authors = remember(jm) { jm?.let {
        context.getSharedPreferences("comic_interests", 0).getString(it.name, "").orEmpty().interests()
    }.orEmpty() }
    val v = retained.videos
    val c = retained.comics
    val vt = q.left.tags.firstOrNull()?.takeUnless { q.left.any && q.left.tags.size > 1 || it == UNCLASSIFIED_MEDIA_TAG }
    val ct = q.right.tags.firstOrNull()?.takeUnless { q.right.any && q.right.tags.size > 1 || it == UNCLASSIFIED_MEDIA_TAG || q.comic.isNotEmpty() }
    val remoteV = videoSearch == null || taggedVideoSearch != null
    val remoteC = comicSearch == null || taggedComicSearch != null
    val videoPages = loadPages(v, q.video to q.left.takeIf { remoteV }, Triple(reload, owner, tags),
        q.left.count > 0, showV && owner != null, HanimeVideoItem::videoCode) { page ->
        val result: Pair<List<HanimeVideoItem>, Int> = when {
            !owner.isNullOrEmpty() -> (if (v.useDefault) null else {
                val sources = listOf(VideoInterestSource(reload, owner!!, null)) +
                    tags.map { VideoInterestSource(reload, owner!!, it) }
                retained.videoUpdates.page(sources, page) { source, sourcePage ->
                    val result = if (source.tag == null) {
                        repo.shelf(source.owner, VideoShelf.SUBSCRIPTIONS, sourcePage)
                    } else {
                        repo.search("", sourcePage, true, source.tag,
                            VideoFilters(mapOf("sort" to setOf("最新上傳"))))
                    }
                    result.items to result.totalPages
                }
            }) ?: repo.search("", page, true).let {
                v.useDefault = true
                it.items to it.totalPages
            }
            vt != null && taggedVideoSearch != null -> taggedVideoSearch(q.video, vt, page)
                .let { it.items to it.totalPages }
            videoSearch != null -> videoSearch(q.video, page).let { it.items to it.totalPages }
            else -> repo.search(q.video, page, true, vt, q.left.video()).let { it.items to it.totalPages }
        }
        result.first.map { if (remoteV && vt != null && q.left.tags.size == 1 && it.tags.isEmpty())
            it.copy(tags = listOf(vt)) else it } to result.second
    }
    val comicPages = loadPages(c, q.comic to q.right.takeIf { remoteC }, Triple(reload, jm, authors),
        q.right.count > 0, showC, ComicSummary::id) { page ->
        val filters = q.right.comic()
        suspend fun fetchComic(): Pair<List<ComicSummary>, Int> = when {
            jm != null -> (if (c.useDefault) null else {
                val sources = retained.comicFavoriteTags(reload, jm.name) { JmSession.favoriteTags(jm) }
                    .map { ComicInterestSource(reload, jm.name, it, SearchMainTag.TAG) } +
                    authors.map { ComicInterestSource(reload, jm.name, it, SearchMainTag.AUTHOR) }
                retained.comicUpdates.page(sources, page) { source, sourcePage ->
                    JmRepository.search(source.term, sourcePage, ComicFilters(field = source.field))
                        .let { it.items to it.totalPages }
                }
            }) ?: JmRepository.search("", page).let {
                c.useDefault = true
                it.items to it.totalPages
            }
            ct != null && taggedComicSearch != null -> taggedComicSearch(ct, page)
                .let { it.items to it.totalPages }
            comicSearch != null -> comicSearch(q.comic, page).let { it.items to it.totalPages }
            ct != null -> JmRepository.search(ct, page, filters.copy(field = SearchMainTag.TAG))
                .let { it.items to it.totalPages }
            else -> JmRepository.search(q.comic, page, filters).let { it.items to it.totalPages }
        }
        val result = if (defaultFeed && page == 1) {
            val first = optional { fetchComic() }
            if (first == null || first.first.isEmpty()) {
                delay(600)
                fetchComic().also { check(it.first.isNotEmpty()) { "漫画推荐暂时为空" } }
            } else first
        } else fetchComic()
        result.first.map { if (remoteC && ct != null && q.right.tags.size == 1 && it.tags.isEmpty())
            it.copy(tags = listOf(ct)) else it } to result.second
    }
    val videoIds = if (q.left.tags.isEmpty() && videoTagLookup == null) emptyList()
        else videoPages.items.filter { it.tags.isEmpty() }.map { it.videoCode }
    val comicIds = if (q.right.tags.isEmpty() && comicSearch == null) emptyList()
        else comicPages.items.filter { it.tags.isEmpty() }.map { it.id }
    LaunchedEffect(videoIds) {
        resolveTags(videoIds, v.tags, videoTagLookup ?: repo::videoTags) { id, values -> v.tags += id to values }
    }
    LaunchedEffect(comicIds) {
        resolveTags(comicIds, c.tags, comicTagLookup) { id, values -> c.tags += id to values }
    }
    val videos = remember(videoPages.items, v.tags) { videoPages.items.map {
        if (it.tags.isEmpty()) it.copy(tags = v.tags[it.videoCode].orEmpty()) else it
    } }
    val comics = remember(comicPages.items, c.tags) { comicPages.items.map {
        if (it.tags.isEmpty()) it.copy(tags = c.tags[it.id].orEmpty()) else it
    } }
    LaunchedEffect(videos) { v.choices = (v.choices + mediaFeedTags(videos.map { MixedFeedItem.Video(it) })).distinct() }
    LaunchedEffect(comics) { c.choices = (c.choices + mediaFeedTags(comics.map { MixedFeedItem.Comic(it) })).distinct() }
    val filteredV = remember(videos, q.left) { videos.filter { q.left.matches(MixedFeedItem.Video(it).tags) } }
    val filteredC = remember(comics, q.right, q.comic) {
        val category = q.right.comic().category
        comics.filter { q.right.matches(MixedFeedItem.Comic(it).tags) &&
            (q.right.category.isEmpty() || (q.comic.isBlank() && ct == null) ||
                category.value in it.categories || category.description in it.categories) }
    }
    val sparseV = showV && q.left.tags.isNotEmpty() && (vt == null || !remoteV || q.left.tags.size > 1)
    val sparseC = showC && ((q.right.tags.isNotEmpty() && (ct == null || !remoteC || q.right.tags.size > 1)) ||
        (q.right.category.isNotEmpty() && (ct != null || q.comic.isNotEmpty())))
    val sparse = sparseV || sparseC
    val videosLoading = videoPages.isLoading || owner == null
    val comicsLoading = comicPages.isLoading
    val waitingForPair = defaultFeed && (
        filteredV.isEmpty() && videosLoading && filteredC.isNotEmpty() ||
        filteredC.isEmpty() && comicsLoading && filteredV.isNotEmpty())
    var released by rememberSaveable(reload) { mutableStateOf(false) }
    LaunchedEffect(waitingForPair, defaultFeed, reload, videosLoading, comicsLoading) {
        if (released || !defaultFeed) return@LaunchedEffect
        if (waitingForPair) delay(2500)
        else if (videosLoading || comicsLoading) return@LaunchedEffect
        released = true
    }
    val holdFirstPage = waitingForPair && !released
    val visibleItems = remember(filteredV, filteredC, reload, videoPages, comicPages, sparse, holdFirstPage) {
        if (holdFirstPage) emptyList() else mixMediaFeed(filteredV, filteredC, reload, !sparseV && videoPages.hasMore && videoPages.error == null,
            !sparseC && comicPages.hasMore && comicPages.error == null)
    }
    val sourcesReadyForRestore = (!showV || !videosLoading) && (!showC || !comicsLoading)
    var last by rememberSaveable { mutableStateOf(q) }
    var restoreViewportOnEntry by remember { mutableStateOf(true) }
    val holdingSavedViewport = restoreViewportOnEntry && !sourcesReadyForRestore
    LaunchedEffect(q) {
        if (last != q) {
            restoreViewportOnEntry = false
            listState.requestScrollToItem(0)
        }
        last = q
    }
    LaunchedEffect(sourcesReadyForRestore) {
        // Keep the grid's saved per-column offsets until both retained sources are restored.
        if (sourcesReadyForRestore) restoreViewportOnEntry = false
    }
    val nearEnd by remember { androidx.compose.runtime.derivedStateOf {
        val layout = listState.layoutInfo
        (layout.visibleItemsInfo.lastOrNull()?.index ?: -10) >= layout.totalItemsCount - 4
    } }
    var prefetchedVideo by remember(q.video, q.left, reload) { mutableStateOf(false) }
    var prefetchedComic by remember(q.comic, q.right, reload) { mutableStateOf(false) }
    var wasNearEnd by remember { mutableStateOf(false) }
    var handled by remember { mutableIntStateOf(0) }
    LaunchedEffect(nearEnd, videoPages, comicPages, manualLoadMoreGeneration, q, visibleItems.size, owner) {
        val manual = handled != manualLoadMoreGeneration
        if (wasNearEnd && !nearEnd) {
            if (filteredV.isNotEmpty()) prefetchedVideo = false
            if (filteredC.isNotEmpty()) prefetchedComic = false
        }
        wasNearEnd = nearEnd
        val needVideo = sparseV && filteredV.isEmpty() && videoPages.items.isNotEmpty()
        val needComic = sparseC && filteredC.isEmpty() && comicPages.items.isNotEmpty()
        val end = nearEnd || (sparse && visibleItems.isEmpty())
        if (!manual && !end && !needVideo && !needComic) return@LaunchedEffect
        handled = manualLoadMoreGeneration
        val moreV = videoPages.canLoadMoreAutomatically
        val moreC = comicPages.canLoadMoreAutomatically
        if (moreV && (manual || ((!sparseV || !prefetchedVideo) &&
                (needVideo || end && (!comicPages.hasMore || comicPages.error != null || sparseC || filteredV.size <= filteredC.size))))) {
            prefetchedVideo = true
            v.request++
        }
        if (moreC && (manual || ((!sparseC || !prefetchedComic) &&
                (needComic || end && (!videoPages.hasMore || videoPages.error != null || sparseV || filteredC.size <= filteredV.size))))) {
            prefetchedComic = true
            c.request++
        }
    }
    val videoError = videoPages.error
    val comicError = comicPages.error
    val challengeRequired = videoError == HANIME_CLOUDFLARE_CHALLENGE_ERROR
    val verificationUrl = v.verificationUrl?.let(::hanimeVerificationUrl)
    val denied = videoError?.contains("HTTP 403") == true
    fun retryFailed() {
        if (videoError != null) v.request++
        if (comicError != null) c.request++
    }
    LaunchedEffect(refreshing, videosLoading, comicsLoading) {
        if (!videosLoading && !comicsLoading) refreshing = false
    }
    val bothSourcesFailed = videoError != null && comicError != null
    Column(modifier.fillMaxSize()) {
        DiscoveryControls(q, v.choices, c.choices, comicSearch == null) { q = it }
        if (denied) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (challengeRequired) "视频站需要人工验证" else "视频站拒绝访问 (403)",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall
                )
                if (challengeRequired && verificationUrl != null) {
                    androidx.compose.material3.TextButton(
                        onClick = { onVerify(verificationUrl) },
                        modifier = Modifier.testTag("hanime-site-verification")
                    ) { Text("站点验证") }
                } else if (visibleItems.isNotEmpty()) {
                    IconButton({ v.request++ }) { Icon(Icons.Default.Refresh, "重试视频") }
                }
            }
            if (challengeRequired && verificationUrl != null) {
                Text(
                    "验证后返回会重新加载",
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = reloadFeed,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                holdingSavedViewport || holdFirstPage || (visibleItems.isEmpty() && videosLoading && comicsLoading) -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        HanimeLoadingContent(message = "正在加载两站内容")
                    }
                }
                visibleItems.isEmpty() && bothSourcesFailed -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("两站内容都暂时无法载入", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = reloadFeed) { Text("重试") }
                    }
                }
                visibleItems.isEmpty() &&
                    (videoError != null || comicError != null) &&
                    !videosLoading &&
                    !comicsLoading -> {
                    val failedSources = buildList {
                        if (videoError != null) add("视频")
                        if (comicError != null) add("漫画")
                    }
                    FeedErrorState(
                        message = "${failedSources.joinToString("和")}列表暂时无法载入",
                        onRetry = ::retryFailed
                    )
                }
                visibleItems.isEmpty() && (videosLoading || comicsLoading) -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        HanimeLoadingContent(message = "正在载入筛选结果")
                    }
                }
                visibleItems.isEmpty() -> {
                    val selectedTags = q.left.tags + q.right.tags
                    val message = when {
                        selectedTags.isNotEmpty() ->
                            "没有匹配“${selectedTags.joinToString(" / ")}”的内容"
                        q.video.isNotBlank() || q.comic.isNotBlank() -> "没有找到相关内容"
                        else -> "暂无可显示内容"
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = message,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if ((videoPages.hasMore && mediaFilter != FeedMediaFilter.COMIC) ||
                            (comicPages.hasMore && mediaFilter != FeedMediaFilter.VIDEO)) {
                            OutlinedButton(onClick = { manualLoadMoreGeneration++ }) {
                                Text("继续加载")
                            }
                        }
                    }
                }
                else -> {
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Adaptive(LocalCardWidth.current),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("mixed-feed-list"),
                        state = listState,
                        contentPadding = PaddingValues(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalItemSpacing = 10.dp
                    ) {
                        if (videoError != null && !denied || comicError != null) {
                            item(key = "feed-status", span = StaggeredGridItemSpan.FullLine) {
                                FeedStatus(
                                    videosLoading = videosLoading,
                                    comicsLoading = comicsLoading,
                                    videoError = videoError,
                                    comicError = comicError,
                                    onRetry = ::retryFailed
                                )
                            }
                        }
                        items(visibleItems, key = MixedFeedItem::key) { item ->
                            MixedFeedCard(
                                item = item,
                                onClick = {
                                    when (item) {
                                        is MixedFeedItem.Video -> onOpenVideo(item.item)
                                        is MixedFeedItem.Comic -> onOpenComic(item.item)
                                    }
                                }
                            )
                        }
                        if (videosLoading || comicsLoading) {
                            item(key = "loading", span = StaggeredGridItemSpan.FullLine) {
                                FeedStatus(videosLoading, comicsLoading, null, null) {}
                            }
                        } else if ((videoPages.canLoadMoreAutomatically && mediaFilter != FeedMediaFilter.COMIC) ||
                            (comicPages.canLoadMoreAutomatically && mediaFilter != FeedMediaFilter.VIDEO)) {
                            item(key = "more", span = StaggeredGridItemSpan.FullLine) {
                                OutlinedButton(onClick = { manualLoadMoreGeneration++ }) { Text("继续加载") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun resolveTags(
    ids: List<String>,
    known: Map<String, List<String>>,
    lookup: suspend (String) -> List<String>,
    onResult: (String, List<String>) -> Unit
) = coroutineScope {
    val permits = Semaphore(2)
    ids.filterNot(known::containsKey).forEach { id ->
        launch {
            try {
                onResult(id, permits.withPermit { lookup(id) })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A missing tag should not hide the card or fail the entire source.
            }
        }
    }
}

@Composable
private fun FeedStatus(
    videosLoading: Boolean,
    comicsLoading: Boolean,
    videoError: String?,
    comicError: String?,
    onRetry: () -> Unit
) {
    val message = when {
        videoError != null && comicError != null -> "视频与漫画列表载入失败"
        videoError != null -> "视频列表载入失败，仍可浏览漫画"
        comicError != null -> "漫画列表载入失败，仍可浏览视频"
        videosLoading && comicsLoading -> "正在载入视频与漫画"
        videosLoading -> "正在载入视频"
        comicsLoading -> "正在载入漫画"
        else -> return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (videoError != null || comicError != null) {
            IconButton(onClick = onRetry, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Refresh, contentDescription = "重试")
            }
        } else {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
internal fun MixedFeedCard(item: MixedFeedItem, onClick: () -> Unit) {
    val isVideo = item is MixedFeedItem.Video
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (isVideo) 16f / 9f else 3f / 4f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Icon(
                    imageVector = Icons.Default.ImageNotSupported,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(28.dp)
                )
                AsyncImage(
                    model = item.coverUrl,
                    contentDescription = "${item.title}封面",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)),
                    placeholder = painterResource(R.drawable.h_chan_loading),
                    error = painterResource(R.drawable.h_chan_loading)
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                    color = Color.Black.copy(alpha = 0.68f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = if (isVideo) "视频" else "漫画",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                if (item is MixedFeedItem.Video && !item.item.duration.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp),
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = item.item.duration.orEmpty(),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val metadata = when (item) {
                    is MixedFeedItem.Video -> listOfNotNull(
                        item.item.artist?.takeIf(String::isNotBlank),
                        item.item.views?.takeIf(String::isNotBlank),
                        item.item.uploadTime?.takeIf(String::isNotBlank)
                    ).joinToString(" · ")
                    is MixedFeedItem.Comic -> listOf(
                        item.item.authors.joinToString().ifBlank { "作者未知" },
                        item.item.tags.take(2).joinToString(" · ")
                    ).filter(String::isNotBlank).joinToString(" · ")
                }
                if (metadata.isNotBlank()) {
                    Text(
                        text = metadata,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.FeedErrorState(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .align(Alignment.Center)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = onRetry) { Text("重试") }
    }
}
