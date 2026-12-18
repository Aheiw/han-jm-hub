package app.dualdeck.hanjm.ui

import android.webkit.WebSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import app.dualdeck.hanjm.data.HanimeRepository
import app.dualdeck.hanjm.data.HanimeSearchPage
import app.dualdeck.hanjm.data.HanimeVideoDetail
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.HanimeVideoSource
import app.dualdeck.hanjm.data.HANIME_HOME_URL
import app.dualdeck.hanjm.data.hanimeWatchUrl
import kotlinx.coroutines.CancellationException

@Composable
internal fun HanimeNativeScreen(
    modifier: Modifier = Modifier,
    existingPlayer: ExoPlayer?,
    onPlayerCreated: (ExoPlayer) -> Unit,
    onOpenWebsite: (String?) -> Unit,
    onSaveProgress: (String, String) -> Unit,
    searchPageLoader: (suspend (String, Int) -> HanimeSearchPage)? = null,
    detailLoader: (suspend (String) -> HanimeVideoDetail)? = null,
    returnToFeedOnBack: Boolean = false,
    onReturnToFeed: () -> Unit = {},
    openRequest: FeedOpenRequest.Video? = null,
    onOpenRequestHandled: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val repository = remember(context) {
        HanimeRepository(userAgent = WebSettings.getDefaultUserAgent(context))
    }
    val player = remember(context) {
        existingPlayer ?: createHanimePlayer(context)
    }
    SideEffect {
        if (existingPlayer !== player) onPlayerCreated(player)
    }
    DisposableEffect(player) {
        onDispose { player.pause() }
    }

    var searchText by rememberSaveable { mutableStateOf("") }
    var activeQuery by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var reloadGeneration by remember { mutableIntStateOf(0) }
    var videos by remember { mutableStateOf(emptyList<HanimeVideoItem>()) }
    var totalPages by remember { mutableIntStateOf(1) }
    var isSearching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var detailReloadGeneration by remember { mutableIntStateOf(0) }

    var selectedCode by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTitle by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<HanimeVideoDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var selectedQuality by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(openRequest?.requestId) {
        val request = openRequest ?: return@LaunchedEffect
        selectedTitle = request.title
        selectedCode = request.videoCode
        onOpenRequestHandled(request.requestId)
    }

    LaunchedEffect(activeQuery, page, reloadGeneration) {
        isSearching = true
        searchError = null
        try {
            val result = searchPageLoader?.invoke(activeQuery, page)
                ?: repository.search(activeQuery, page)
            videos = if (page == 1) {
                result.items
            } else {
                (videos + result.items).distinctBy(HanimeVideoItem::videoCode)
            }
            totalPages = result.totalPages
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            searchError = error.message ?: "视频列表加载失败"
            if (page == 1) videos = emptyList()
        } finally {
            isSearching = false
        }
    }

    LaunchedEffect(selectedCode, detailReloadGeneration) {
        val code = selectedCode ?: return@LaunchedEffect
        detail = null
        detailError = null
        detailLoading = true
        selectedQuality = ""
        player.pause()
        try {
            val result = detailLoader?.invoke(code) ?: repository.video(code)
            detail = result
            selectedTitle = result.title
            onSaveProgress(code, result.title)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            detailError = error.message ?: "视频详情加载失败"
        } finally {
            detailLoading = false
        }
    }

    fun handleDetailBack() {
        selectedCode = null
        detail = null
        detailError = null
        if (returnToFeedOnBack) onReturnToFeed()
    }

    BackHandler(enabled = selectedCode != null) {
        handleDetailBack()
    }

    if (selectedCode == null) {
        HanimeCatalog(
            modifier = modifier,
            query = searchText,
            onQueryChange = { searchText = it },
            onSearch = {
                activeQuery = searchText.trim()
                page = 1
                videos = emptyList()
                reloadGeneration++
            },
            videos = videos,
            isLoading = isSearching,
            error = searchError,
            page = page,
            totalPages = totalPages,
            onRetry = { reloadGeneration++ },
            onLoadMore = { page++ },
            onOpenWebsite = { onOpenWebsite(null) },
            onOpenVideo = { item ->
                selectedCode = item.videoCode
                selectedTitle = item.title
                onSaveProgress(item.videoCode, item.title)
            }
        )
    } else {
        HanimeDetail(
            modifier = modifier,
            fallbackTitle = selectedTitle,
            detail = detail,
            isLoading = detailLoading,
            error = detailError,
            backDescription = if (returnToFeedOnBack) "返回发现" else "返回视频列表",
            player = player,
            selectedQuality = selectedQuality,
            onQualityChange = { selectedQuality = it },
            onBack = ::handleDetailBack,
            onRetry = { detailReloadGeneration++ },
            onOpenWebsite = { onOpenWebsite(selectedCode) }
        )
    }
}

@Composable
private fun HanimeCatalog(
    modifier: Modifier,
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    videos: List<HanimeVideoItem>,
    isLoading: Boolean,
    error: String?,
    page: Int,
    totalPages: Int,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenWebsite: () -> Unit,
    onOpenVideo: (HanimeVideoItem) -> Unit
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("搜索视频") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "清空搜索")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() })
            )
            IconButton(onClick = onSearch, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Search, contentDescription = "搜索")
            }
            IconButton(onClick = onOpenWebsite, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "网页模式")
            }
        }
        if (isLoading && videos.isNotEmpty()) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (videos.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isLoading -> CircularProgressIndicator()
                    error != null -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onRetry) { Text("重试") }
                            OutlinedButton(onClick = onOpenWebsite) { Text("网页模式") }
                        }
                    }
                    else -> Text(
                        text = if (query.isBlank()) "暂无视频" else "没有找到相关视频",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 4.dp,
                    bottom = 10.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(videos, key = HanimeVideoItem::videoCode) { item ->
                    HanimeVideoCard(item = item, onClick = { onOpenVideo(item) })
                }
            }
            when {
                error != null -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(error, color = MaterialTheme.colorScheme.error, maxLines = 1)
                    IconButton(onClick = onRetry) {
                        Icon(Icons.Default.Refresh, contentDescription = "重试加载")
                    }
                }
                isLoading -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator(modifier = Modifier.size(22.dp)) }
                page < totalPages -> TextButton(
                    onClick = onLoadMore,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 4.dp)
                ) { Text("加载更多") }
            }
        }
    }
}

@Composable
private fun HanimeDetail(
    modifier: Modifier,
    fallbackTitle: String,
    detail: HanimeVideoDetail?,
    isLoading: Boolean,
    error: String?,
    backDescription: String,
    player: ExoPlayer,
    selectedQuality: String,
    onQualityChange: (String) -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenWebsite: () -> Unit
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = backDescription)
            }
            Text(
                text = detail?.title ?: fallbackTitle.ifBlank { "视频详情" },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = onOpenWebsite) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "网页模式")
            }
        }

        when {
            isLoading -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
            error != null -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onRetry) { Text("重试") }
                        OutlinedButton(onClick = onOpenWebsite) { Text("网页模式") }
                    }
                }
            }
            detail != null -> {
                val selectedSource = detail.sources.firstOrNull { it.quality == selectedQuality }
                    ?: detail.sources.firstOrNull()
                DisposableEffect(detail.videoCode, player) {
                    onDispose { player.pause() }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (selectedSource != null) {
                        HanimePlayerSurface(player = player, source = selectedSource)
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Movie, contentDescription = null, tint = Color.White)
                                Text("暂未解析到视频源", color = Color.White)
                                TextButton(onClick = onOpenWebsite) { Text("网页模式") }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = detail.views.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        QualitySelector(
                            sources = detail.sources,
                            selectedQuality = selectedSource?.quality.orEmpty(),
                            onQualityChange = onQualityChange
                        )
                    }

                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            detail.title,
                            style = MaterialTheme.typography.titleLarge
                        )
                        val metadata = listOfNotNull(
                            detail.uploadTime?.takeIf(String::isNotBlank),
                            detail.views?.takeIf(String::isNotBlank)
                        ).distinct().joinToString(" · ")
                        if (metadata.isNotBlank()) {
                            Text(
                                metadata,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (detail.tags.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                detail.tags.forEach { tag ->
                                    Text(
                                        text = tag,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier
                                            .background(
                                                MaterialTheme.colorScheme.surfaceVariant,
                                                RoundedCornerShape(6.dp)
                                            )
                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        detail.introduction?.takeIf(String::isNotBlank)?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QualitySelector(
    sources: List<HanimeVideoSource>,
    selectedQuality: String,
    onQualityChange: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { expanded = true },
            enabled = sources.size > 1
        ) {
            Text(
                text = if (selectedQuality.isBlank()) "画质" else selectedQuality,
                fontSize = 12.sp
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            sources.forEach { source ->
                DropdownMenuItem(
                    text = { Text(source.quality) },
                    onClick = {
                        expanded = false
                        onQualityChange(source.quality)
                    }
                )
            }
        }
    }
}

@Composable
private fun HanimePlayerSurface(
    player: ExoPlayer,
    source: HanimeVideoSource
) {
    var playbackError by remember(source.url) { mutableStateOf<String?>(null) }
    var retryGeneration by remember(source.url) { mutableIntStateOf(0) }
    LaunchedEffect(source.url, retryGeneration) {
        playbackError = null
        player.setMediaItem(MediaItem.fromUri(source.url))
        player.prepare()
        player.playWhenReady = true
    }
    DisposableEffect(player, source.url) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playbackError = "视频播放失败"
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    this.player = player
                    useController = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    setKeepContentOnPlayerReset(true)
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
            },
            modifier = Modifier.fillMaxSize()
        )
        playbackError?.let { message ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(message, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { retryGeneration++ }) { Text("重试播放") }
            }
        }
    }
}

private fun createHanimePlayer(context: android.content.Context): ExoPlayer {
    val httpDataSource = DefaultHttpDataSource.Factory()
        .setUserAgent(
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        )
        .setDefaultRequestProperties(mapOf("Referer" to HANIME_HOME_URL))
    val dataSource = DefaultDataSource.Factory(context, httpDataSource)
    return ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
        .build()
}
