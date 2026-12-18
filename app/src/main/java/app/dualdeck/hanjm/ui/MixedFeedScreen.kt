package app.dualdeck.hanjm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.FeedMediaFilter
import app.dualdeck.hanjm.data.FeedPageState
import app.dualdeck.hanjm.data.HanimeRepository
import app.dualdeck.hanjm.data.HanimeSearchPage
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.JmRepository
import app.dualdeck.hanjm.data.MixedFeedItem
import app.dualdeck.hanjm.data.filterMediaFeed
import app.dualdeck.hanjm.data.mediaFeedTags
import app.dualdeck.hanjm.data.mixMediaFeed
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private data class FeedLoadTrigger(
    val nearEnd: Boolean,
    val videosLoading: Boolean,
    val comicsLoading: Boolean,
    val manualRequest: Int,
    val retryRequest: Int
)

@Composable
internal fun MixedFeedScreen(
    modifier: Modifier = Modifier,
    onOpenVideo: (HanimeVideoItem) -> Unit,
    onOpenComic: (ComicSummary) -> Unit,
    videoSearch: (suspend (String, Int) -> HanimeSearchPage)? = null,
    comicSearch: (suspend (String, Int) -> ComicSearchPage)? = null,
    videoTagLookup: (suspend (String) -> List<String>)? = null
) {
    val hanimeRepository = remember { HanimeRepository() }
    val searchVideos: suspend (String, Int) -> HanimeSearchPage =
        videoSearch ?: remember(hanimeRepository) {
            { term: String, page: Int -> hanimeRepository.search(term, page) }
        }
    val searchComics: suspend (String, Int) -> ComicSearchPage =
        comicSearch ?: remember {
            { term: String, page: Int -> JmRepository.search(term, page) }
        }
    val loadVideoTags: suspend (String) -> List<String> =
        videoTagLookup ?: remember(hanimeRepository) {
            { videoCode: String -> hanimeRepository.videoTags(videoCode) }
        }
    val currentVideoTagLookup by rememberUpdatedState(loadVideoTags)
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var reloadGeneration by remember { mutableIntStateOf(0) }
    var manualLoadMoreGeneration by remember { mutableIntStateOf(0) }
    var retryFailedGeneration by remember { mutableIntStateOf(0) }
    var mediaFilterName by rememberSaveable { mutableStateOf(FeedMediaFilter.ALL.name) }
    var selectedVideoTag by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedComicTag by rememberSaveable { mutableStateOf<String?>(null) }
    var videoPages by remember { mutableStateOf(FeedPageState<HanimeVideoItem>()) }
    var comicPages by remember { mutableStateOf(FeedPageState<ComicSummary>()) }
    var videoTagsByCode by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    val requestedVideoTagCodes = remember { mutableSetOf<String>() }
    val videoTagSemaphore = remember { Semaphore(2) }
    val listState = rememberLazyListState()
    val feedKey = submittedQuery to reloadGeneration
    val currentFeedKey by rememberUpdatedState(feedKey)
    val reloadFeed = {
        selectedVideoTag = null
        selectedComicTag = null
        reloadGeneration += 1
    }

    LaunchedEffect(feedKey) {
        listState.scrollToItem(0)
        videoPages = FeedPageState()
        comicPages = FeedPageState()

        coroutineScope {
            val requestScope = this

            fun loadVideoPage(retry: Boolean = false) {
                val previous = videoPages
                val loading = previous.startLoading(retry)
                if (loading == previous) return
                val page = previous.nextPage
                videoPages = loading
                requestScope.launch {
                    try {
                        val result = searchVideos(feedKey.first, page)
                        if (currentFeedKey == feedKey) {
                            videoPages = videoPages.completePage(
                                page = page,
                                pageItems = result.items,
                                pageCount = result.totalPages,
                                key = HanimeVideoItem::videoCode
                            )
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        if (currentFeedKey == feedKey) {
                            videoPages = videoPages.fail(
                                error.message?.takeIf(String::isNotBlank)
                                    ?: "视频暂时无法载入"
                            )
                        }
                    }
                }
            }

            fun loadComicPage(retry: Boolean = false) {
                val previous = comicPages
                val loading = previous.startLoading(retry)
                if (loading == previous) return
                val page = previous.nextPage
                comicPages = loading
                requestScope.launch {
                    try {
                        val result = searchComics(feedKey.first, page)
                        if (currentFeedKey == feedKey) {
                            comicPages = comicPages.completePage(
                                page = page,
                                pageItems = result.items,
                                pageCount = result.totalPages,
                                key = ComicSummary::id
                            )
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        if (currentFeedKey == feedKey) {
                            comicPages = comicPages.fail(
                                error.message?.takeIf(String::isNotBlank)
                                    ?: "漫画暂时无法载入"
                            )
                        }
                    }
                }
            }

            loadVideoPage()
            loadComicPage()
            var handledManualRequest = manualLoadMoreGeneration
            var handledRetryRequest = retryFailedGeneration
            snapshotFlow {
                val layout = listState.layoutInfo
                val lastVisibleItem = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
                FeedLoadTrigger(
                    nearEnd = lastVisibleItem >= 0 &&
                        lastVisibleItem >= layout.totalItemsCount - 4,
                    videosLoading = videoPages.isLoading,
                    comicsLoading = comicPages.isLoading,
                    manualRequest = manualLoadMoreGeneration,
                    retryRequest = retryFailedGeneration
                )
            }.distinctUntilChanged().collect { trigger ->
                val isManualRequest = trigger.manualRequest != handledManualRequest
                handledManualRequest = trigger.manualRequest
                val isRetryRequest = trigger.retryRequest != handledRetryRequest
                handledRetryRequest = trigger.retryRequest
                if (isRetryRequest) {
                    if (videoPages.error != null) loadVideoPage(retry = true)
                    if (comicPages.error != null) loadComicPage(retry = true)
                }
                if (trigger.nearEnd || isManualRequest) {
                    if (videoPages.canLoadMoreAutomatically) loadVideoPage()
                    if (comicPages.canLoadMoreAutomatically) loadComicPage()
                }
            }
        }
    }

    LaunchedEffect(mediaFilterName, selectedVideoTag, selectedComicTag) {
        listState.scrollToItem(0)
    }

    val taggedVideos = remember(videoPages.items, videoTagsByCode) {
        videoPages.items.map { item ->
            videoTagsByCode[item.videoCode]?.let { item.copy(tags = it) } ?: item
        }
    }
    val allItems = remember(taggedVideos, comicPages.items) {
        mixMediaFeed(taggedVideos, comicPages.items)
    }
    val mediaFilter = FeedMediaFilter.valueOf(mediaFilterName)
    val availableVideoTags = remember(allItems) {
        mediaFeedTags(allItems.filterIsInstance<MixedFeedItem.Video>())
    }
    val availableComicTags = remember(allItems) {
        mediaFeedTags(allItems.filterIsInstance<MixedFeedItem.Comic>())
    }
    val visibleItems = remember(
        allItems,
        mediaFilter,
        selectedVideoTag,
        selectedComicTag
    ) {
        filterMediaFeed(
            items = allItems,
            mediaFilter = mediaFilter,
            videoTag = selectedVideoTag,
            comicTag = selectedComicTag
        )
    }
    val videoError = videoPages.error
    val comicError = comicPages.error
    val videosLoading = videoPages.isLoading
    val comicsLoading = comicPages.isLoading
    val bothSourcesFailed = videoError != null &&
        comicError != null &&
        videoPages.items.isEmpty() &&
        comicPages.items.isEmpty()

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "发现",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = reloadFeed) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新")
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            placeholder = { Text("同时搜索视频和漫画") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                submittedQuery = query.trim()
                selectedVideoTag = null
                selectedComicTag = null
                reloadGeneration++
            }),
            trailingIcon = {
                IconButton(onClick = {
                    submittedQuery = query.trim()
                    selectedVideoTag = null
                    selectedComicTag = null
                    reloadGeneration++
                }) {
                    Icon(Icons.Default.Search, contentDescription = "搜索")
                }
            }
        )
        Spacer(Modifier.height(10.dp))

        val filterOptions = listOf(
            FeedMediaFilter.ALL to "全部",
            FeedMediaFilter.VIDEO to "视频",
            FeedMediaFilter.COMIC to "漫画"
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            filterOptions.forEachIndexed { index, (filter, label) ->
                SegmentedButton(
                    selected = mediaFilter == filter,
                    onClick = {
                        mediaFilterName = filter.name
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, filterOptions.size)
                ) {
                    Text(label)
                }
            }
        }

        if (mediaFilter != FeedMediaFilter.COMIC && availableVideoTags.isNotEmpty()) {
            SourceTagFilterRow(
                title = "Han1me 标签与作者",
                tags = availableVideoTags,
                selectedTag = selectedVideoTag,
                testTagPrefix = "hanime-tag",
                onTagSelected = { selectedVideoTag = it }
            )
        }
        if (mediaFilter != FeedMediaFilter.VIDEO && availableComicTags.isNotEmpty()) {
            SourceTagFilterRow(
                title = "JMComic 标签",
                tags = availableComicTags,
                selectedTag = selectedComicTag,
                testTagPrefix = "jmcomic-tag",
                onTagSelected = { selectedComicTag = it }
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                visibleItems.isEmpty() && videosLoading && comicsLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text("正在加载两站内容")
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
                        onRetry = { retryFailedGeneration++ }
                    )
                }
                visibleItems.isEmpty() && (videosLoading || comicsLoading) -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text("正在载入筛选结果")
                    }
                }
                visibleItems.isEmpty() -> {
                    val selectedTags = listOfNotNull(selectedVideoTag, selectedComicTag)
                    val message = when {
                        selectedTags.isNotEmpty() ->
                            "没有匹配“${selectedTags.joinToString(" / ")}”的内容"
                        submittedQuery.isNotBlank() -> "没有找到相关内容"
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
                            message,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (videoPages.hasMore || comicPages.hasMore) {
                            OutlinedButton(onClick = { manualLoadMoreGeneration++ }) {
                                Text("继续加载")
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("mixed-feed-list"),
                        state = listState,
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            top = 10.dp,
                            end = 16.dp,
                            bottom = 16.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (videosLoading || comicsLoading || videoError != null || comicError != null) {
                            item(key = "feed-status") {
                                FeedStatus(
                                    videosLoading = videosLoading,
                                    comicsLoading = comicsLoading,
                                    videoError = videoError,
                                    comicError = comicError,
                                    onRetry = { retryFailedGeneration++ }
                                )
                            }
                        }
                        items(visibleItems, key = MixedFeedItem::key) { item ->
                            if (item is MixedFeedItem.Video && item.item.tags.isEmpty()) {
                                val videoCode = item.item.videoCode
                                LaunchedEffect(videoCode) {
                                    if (
                                        videoCode !in videoTagsByCode &&
                                        requestedVideoTagCodes.add(videoCode)
                                    ) {
                                        val tags = try {
                                            videoTagSemaphore.withPermit {
                                                currentVideoTagLookup(videoCode)
                                            }
                                        } catch (error: CancellationException) {
                                            requestedVideoTagCodes.remove(videoCode)
                                            throw error
                                        } catch (_: Exception) {
                                            emptyList()
                                        }
                                        videoTagsByCode = videoTagsByCode + (videoCode to tags)
                                    }
                                }
                            }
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
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceTagFilterRow(
    title: String,
    tags: List<String>,
    selectedTag: String?,
    testTagPrefix: String,
    onTagSelected: (String?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FilterChip(
            selected = selectedTag == null,
            onClick = { onTagSelected(null) },
            modifier = Modifier.testTag("$testTagPrefix:all"),
            label = { Text("全部") }
        )
        tags.forEach { tag ->
            FilterChip(
                selected = selectedTag == tag,
                onClick = { onTagSelected(if (selectedTag == tag) null else tag) },
                modifier = Modifier.testTag("$testTagPrefix:$tag"),
                label = { Text(tag, maxLines = 1) }
            )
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
private fun MixedFeedCard(item: MixedFeedItem, onClick: () -> Unit) {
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
                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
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
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                        item.tags.take(4).joinToString(" · ").takeIf(String::isNotBlank),
                        item.item.views?.takeIf(String::isNotBlank),
                        item.item.uploadTime?.takeIf(String::isNotBlank)
                    ).joinToString(" · ")
                    is MixedFeedItem.Comic -> listOf(
                        item.item.authors.joinToString().ifBlank { "作者未知" },
                        item.tags.take(4).joinToString(" · ")
                    ).filter(String::isNotBlank).joinToString(" · ")
                }
                if (metadata.isNotBlank()) {
                    Text(
                        text = metadata,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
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
