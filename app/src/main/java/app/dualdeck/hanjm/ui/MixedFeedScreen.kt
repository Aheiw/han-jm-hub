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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.FeedMediaFilter
import app.dualdeck.hanjm.data.HanimeRepository
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.JmRepository
import app.dualdeck.hanjm.data.MixedFeedItem
import app.dualdeck.hanjm.data.filterMediaFeed
import app.dualdeck.hanjm.data.mediaFeedTags
import app.dualdeck.hanjm.data.mixMediaFeed
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun MixedFeedScreen(
    modifier: Modifier = Modifier,
    onOpenVideo: (HanimeVideoItem) -> Unit,
    onOpenComic: (ComicSummary) -> Unit
) {
    val hanimeRepository = remember { HanimeRepository() }
    var query by rememberSaveable { mutableStateOf("") }
    var submittedQuery by rememberSaveable { mutableStateOf("") }
    var reloadGeneration by remember { mutableIntStateOf(0) }
    var mediaFilterName by rememberSaveable { mutableStateOf(FeedMediaFilter.ALL.name) }
    var selectedTag by rememberSaveable { mutableStateOf<String?>(null) }
    var videos by remember { mutableStateOf(emptyList<HanimeVideoItem>()) }
    var comics by remember { mutableStateOf(emptyList<ComicSummary>()) }
    var videosLoading by remember { mutableStateOf(false) }
    var comicsLoading by remember { mutableStateOf(false) }
    var videoError by remember { mutableStateOf<String?>(null) }
    var comicError by remember { mutableStateOf<String?>(null) }
    val reloadFeed = {
        selectedTag = null
        reloadGeneration += 1
    }

    LaunchedEffect(submittedQuery, reloadGeneration) {
        videosLoading = true
        comicsLoading = true
        videoError = null
        comicError = null

        kotlinx.coroutines.coroutineScope {
            launchFeedRequest(
                onLoading = { videosLoading = it },
                onError = { videoError = it },
                onSuccess = { videos = it },
                onFailure = { videos = emptyList() },
                failureMessage = "视频暂时无法载入"
            ) {
                hanimeRepository.search(submittedQuery, page = 1).items
            }
            launchFeedRequest(
                onLoading = { comicsLoading = it },
                onError = { comicError = it },
                onSuccess = { comics = it },
                onFailure = { comics = emptyList() },
                failureMessage = "漫画暂时无法载入"
            ) {
                JmRepository.search(submittedQuery, page = 1).items
            }
        }
    }

    val allItems = remember(videos, comics) { mixMediaFeed(videos, comics) }
    val mediaFilter = FeedMediaFilter.valueOf(mediaFilterName)
    val availableTags = remember(allItems, mediaFilter) {
        mediaFeedTags(filterMediaFeed(allItems, mediaFilter, tag = null))
    }
    val visibleItems = remember(allItems, mediaFilter, selectedTag) {
        filterMediaFeed(allItems, mediaFilter, selectedTag)
    }
    val bothSourcesFailed = videoError != null && comicError != null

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
                selectedTag = null
                videos = emptyList()
                comics = emptyList()
                reloadGeneration++
            }),
            trailingIcon = {
                IconButton(onClick = {
                    submittedQuery = query.trim()
                    selectedTag = null
                    videos = emptyList()
                    comics = emptyList()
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
                        selectedTag = null
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, filterOptions.size)
                ) {
                    Text(label)
                }
            }
        }

        if (availableTags.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "漫画标签",
                    modifier = Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilterChip(
                    selected = selectedTag == null,
                    onClick = { selectedTag = null },
                    label = { Text("全部标签") }
                )
                availableTags.forEach { tag ->
                    FilterChip(
                        selected = selectedTag == tag,
                        onClick = { selectedTag = if (selectedTag == tag) null else tag },
                        label = { Text(tag, maxLines = 1) }
                    )
                }
            }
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
                        onRetry = reloadFeed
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
                    val message = when {
                        selectedTag != null -> "没有匹配“$selectedTag”的内容"
                        submittedQuery.isNotBlank() -> "没有找到相关内容"
                        else -> "暂无可显示内容"
                    }
                    Text(
                        message,
                        modifier = Modifier.align(Alignment.Center),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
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
                        onRetry = reloadFeed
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
                    }
                }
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
                        item.item.artist?.takeIf(String::isNotBlank),
                        item.item.views?.takeIf(String::isNotBlank),
                        item.item.uploadTime?.takeIf(String::isNotBlank)
                    ).joinToString(" · ")
                    is MixedFeedItem.Comic -> listOf(
                        item.item.authors.joinToString().ifBlank { "作者未知" },
                        item.item.tags.take(4).joinToString(" · ")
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

private fun <T> CoroutineScope.launchFeedRequest(
    onLoading: (Boolean) -> Unit,
    onError: (String?) -> Unit,
    onSuccess: (T) -> Unit,
    onFailure: () -> Unit,
    failureMessage: String,
    request: suspend () -> T
) = launch {
    onLoading(true)
    onError(null)
    try {
        onSuccess(request())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        onError(error.message?.takeIf(String::isNotBlank) ?: failureMessage)
        onFailure()
    } finally {
        onLoading(false)
    }
}
