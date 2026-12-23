/*
 * Playback interactions adapted from Han1meViewer PlayerGestureLayer.kt and
 * VideoRouteHostScreen.kt at 4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122, Apache-2.0.
 */
package app.dualdeck.hanjm.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay
import app.dualdeck.hanjm.MainActivity
import app.dualdeck.hanjm.data.OfflineLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import app.dualdeck.hanjm.data.PlaylistChoice
import app.dualdeck.hanjm.data.VideoFilters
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import app.dualdeck.hanjm.data.HanimeRepository
import app.dualdeck.hanjm.data.HanimeKeyframe
import app.dualdeck.hanjm.data.HanimeKeyframeStore
import app.dualdeck.hanjm.data.VideoShelf
import app.dualdeck.hanjm.data.HanimeVideoDetail
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.HanimeVideoSource
import app.dualdeck.hanjm.data.VideoDownloadDirectory
import app.dualdeck.hanjm.data.VideoFileSaveStatus
import app.dualdeck.hanjm.data.isSegmentedVideo
import app.dualdeck.hanjm.data.HANIME_HOME_URL
import app.dualdeck.hanjm.data.hanimeWatchUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

internal class VideoCatalogState {
    var videos by mutableStateOf(emptyList<HanimeVideoItem>())
    var pages by mutableIntStateOf(1)
    var loaded: Pair<String, Int>? = null
}

@Composable
internal fun HanimeNativeScreen(
    retained: VideoCatalogState,
    modifier: Modifier = Modifier,
    existingPlayer: ExoPlayer?,
    onPlayerCreated: (ExoPlayer) -> Unit,
    onOpenWebsite: (String) -> Unit,
    onSaveProgress: (String, String) -> Unit,
    onReturnToFeed: () -> Unit,
    openRequest: FeedOpenRequest.Video? = null,
    onOpenRequestHandled: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val repository = remember { HanimeRepository() }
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
    var filters by rememberSaveable { mutableStateOf(VideoFilters()) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var activeQuery by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(1) }
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    var reloadGeneration by remember { mutableIntStateOf(0) }
    val videos = retained.videos
    val totalPages = retained.pages
    var isSearching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var detailReloadGeneration by remember { mutableIntStateOf(0) }

    var selectedCode by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTitle by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<HanimeVideoDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var selectedQuality by rememberSaveable { mutableStateOf("") }
    var fromFeed by rememberSaveable { mutableStateOf(false) }
    var shelf by rememberSaveable { mutableStateOf<VideoShelf?>(null) }
    var shelfPage by rememberSaveable { mutableIntStateOf(1) }
    var playlist by rememberSaveable { mutableStateOf<String?>(null) }
    var playlistTitle by rememberSaveable { mutableStateOf("") }
    var directoryPage by rememberSaveable { mutableIntStateOf(1) }
    var owner by remember { mutableStateOf<String?>(null) }
    val shelfGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()

    LaunchedEffect(openRequest?.requestId) {
        val request = openRequest ?: return@LaunchedEffect
        shelf = null
        fromFeed = request.fromFeed
        selectedTitle = request.title
        selectedCode = request.videoCode
        onOpenRequestHandled(request.requestId)
    }

    LaunchedEffect(activeQuery, page, reloadGeneration, selectedCode == null, shelf, filters) {
        if (selectedCode != null || openRequest != null || shelf != null) return@LaunchedEffect
        if (retained.loaded == (activeQuery to page)) return@LaunchedEffect
        if (videos.isEmpty() && page > 1) {
            page = 1
            return@LaunchedEffect
        }
        isSearching = true
        searchError = null
        try {
            val result = repository.search(activeQuery, page, catalog = true, filters = filters)
            retained.videos = if (page == 1) {
                result.items
            } else {
                (videos + result.items).distinctBy(HanimeVideoItem::videoCode)
            }
            retained.pages = if (retained.videos.size == videos.size && page > 1) page else result.totalPages
            retained.loaded = activeQuery to page
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            searchError = error.message ?: "视频列表加载失败"
            if (page == 1) retained.videos = emptyList()
        } finally {
            isSearching = false
        }
    }

    val localLibrary = remember { VideoLibrary(context) }
    LaunchedEffect(selectedCode, detailReloadGeneration) {
        val code = selectedCode ?: return@LaunchedEffect
        detail = null
        detailError = null
        detailLoading = true
        selectedQuality = ""
        player.pause()
        try {
            val result = repository.video(code)
            detail = result
            localLibrary.update(result, history = true)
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

    fun closeDetail() {
        selectedCode = null
        detail = null
        detailError = null
        if (fromFeed) onReturnToFeed()
        fromFeed = false
    }
    BackHandler(enabled = selectedCode != null) { closeDetail() }

    val activeShelf = shelf
    fun openItem(item: HanimeVideoItem) {
        selectedCode = item.videoCode
        selectedTitle = item.title
        onSaveProgress(item.videoCode, item.title)
    }
    if (selectedCode == null && activeShelf != null) {
        val listCode = playlist.takeIf { activeShelf == VideoShelf.PLAYLISTS }
        fun backToParent() {
            if (listCode == null) shelf = null else {
                playlist = null
                shelfPage = directoryPage
                shelfGrid.requestScrollToItem(0)
            }
        }
        BackHandler { backToParent() }
        var result by remember(activeShelf, shelfPage, listCode) { mutableStateOf<app.dualdeck.hanjm.data.HanimeSearchPage?>(null) }
        var directory by remember(activeShelf, shelfPage, listCode) { mutableStateOf<List<PlaylistChoice>?>(null) }
        var failed by remember(activeShelf, shelfPage, listCode) { mutableStateOf(false) }
        LaunchedEffect(activeShelf, shelfPage, listCode, reloadGeneration) {
            failed = false
            result = null
            try {
                val id = owner ?: checkNotNull(repository.profileId()).also { owner = it }
                if (activeShelf == VideoShelf.PLAYLISTS && listCode == null) {
                    val (entries, pages) = repository.playlists(id, shelfPage)
                    directory = entries
                    result = app.dualdeck.hanjm.data.HanimeSearchPage(emptyList(), pages)
                } else result = repository.shelf(id, activeShelf, shelfPage, listCode)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                owner = null
                failed = true
            }
        }
        Column(modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::backToParent) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回视频列表") }
                Text(if (listCode == null) activeShelf.title else playlistTitle, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { reloadGeneration++ }) { Icon(Icons.Default.Refresh, "刷新列表") }
                IconButton(onClick = {
                    onOpenWebsite(owner?.let {
                        HANIME_HOME_URL + if (listCode == null) activeShelf.route(it) else "playlist?list=$listCode"
                    } ?: "${HANIME_HOME_URL}login")
                }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "网页模式") }
            }
            val data = result
            when {
                failed -> TextButton(onClick = { reloadGeneration++ }) { Text("无法读取账号列表，点击重试") }
                data == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> {
                    val lists = directory
                    if (lists?.isEmpty() == true) Text("暂无播放列表", Modifier.padding(16.dp))
                    if (lists == null && data.items.isEmpty()) Text("暂无视频", Modifier.padding(16.dp))
                    LazyVerticalGrid(GridCells.Adaptive(LocalCardWidth.current), Modifier.weight(1f).padding(horizontal = 12.dp),
                        state = shelfGrid, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(lists.orEmpty(), key = PlaylistChoice::code) { entry ->
                            OutlinedButton(onClick = {
                                directoryPage = shelfPage
                                shelfPage = 1
                                playlist = entry.code
                                playlistTitle = entry.title
                                shelfGrid.requestScrollToItem(0)
                            }) { Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                        items(data.items, key = HanimeVideoItem::videoCode) { item ->
                            HanimeVideoCard(item, onClick = { openItem(item) })
                        }
                    }
                    if (data.totalPages > 1 || shelfPage > 1) Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = shelfPage > 1, onClick = {
                            shelfGrid.requestScrollToItem(0)
                            shelfPage--
                        }) { Text("上一页") }
                        Text("$shelfPage / ${maxOf(shelfPage, data.totalPages)}")
                        TextButton(enabled = shelfPage < data.totalPages, onClick = {
                            shelfGrid.requestScrollToItem(0)
                            shelfPage++
                        }) { Text("下一页") }
                    }
                }
            }
        }
    } else if (selectedCode == null) {
        val history = rememberSearchHistory()
        fun search() {
            activeQuery = searchText.trim()
            history.record(SearchArea.VIDEO, activeQuery)
            page = 1
            grid.requestScrollToItem(0)
            retained.videos = emptyList()
            retained.loaded = null
            reloadGeneration++
        }
        if (editing) VideoFilterSheet(filters, { editing = false }) {
            filters = it
            editing = false
            search()
        }
        HanimeCatalog(
            history = history,
            grid = grid,
            modifier = modifier,
            query = searchText,
            onQueryChange = { searchText = it },
            onSearch = ::search,
            filters = filters,
            onQuickFilter = {
                filters = it
                search()
            },
            onFilters = { editing = true },
            videos = videos,
            isLoading = isSearching,
            error = searchError,
            page = page,
            totalPages = totalPages,
            onRetry = { reloadGeneration++ },
            onLoadMore = { page++ },
            onOpenWebsite = onOpenWebsite,
            repository = repository,
            onShelf = { id, selected ->
                shelfGrid.requestScrollToItem(0)
                owner = id
                playlist = null
                shelfPage = 1
                shelf = selected
            },
            onOpenVideo = ::openItem
        )
    } else {
        key(selectedCode) { HanimeDetail(
            modifier = modifier,
            fallbackTitle = selectedTitle,
            detail = detail,
            isLoading = detailLoading,
            error = detailError,
            player = player,
            selectedQuality = selectedQuality,
            onQualityChange = { selectedQuality = it },
            onBack = ::closeDetail,
            onRetry = { detailReloadGeneration++ },
            onOpenWebsite = { onOpenWebsite(hanimeWatchUrl(checkNotNull(selectedCode))) },
            onLogin = { onOpenWebsite("${HANIME_HOME_URL}login") },
            repository = repository,
            onRelated = {
                player.pause()
                detail = null
                selectedCode = it.videoCode
                selectedTitle = it.title
            }
        ) }
    }
}

@Composable
private fun HanimeCatalog(
    history: SearchHistory,
    filters: VideoFilters,
    onQuickFilter: (VideoFilters) -> Unit,
    onFilters: () -> Unit,
    onShelf: (String, VideoShelf) -> Unit,
    grid: androidx.compose.foundation.lazy.grid.LazyGridState,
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
    onOpenWebsite: (String) -> Unit,
    repository: HanimeRepository,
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
                leadingIcon = if (history.enabled && query.isBlank()) {{
                    SearchHistoryButton(history, SearchArea.VIDEO) { onQueryChange(it); onSearch() }
                }} else null,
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
            AccountMenu(repository, onOpenWebsite, onShelf)
            IconButton(onClick = onFilters) {
                Icon(Icons.Default.Tune, contentDescription = "高级搜索",
                    tint = if (filters != VideoFilters()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        }
        QuickVideoFilters(filters, onQuickFilter)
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
                    isLoading -> HanimeLoadingContent()
                    error != null -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onRetry) { Text("重试") }
                            OutlinedButton(onClick = { onOpenWebsite(HANIME_HOME_URL) }) { Text("网页模式") }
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
                state = grid,
                columns = GridCells.Adaptive(minSize = LocalCardWidth.current),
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
    player: ExoPlayer,
    selectedQuality: String,
    onQualityChange: (String) -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenWebsite: () -> Unit,
    onLogin: () -> Unit,
    repository: HanimeRepository,
    onRelated: (HanimeVideoItem) -> Unit
) {
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回视频列表")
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
            ) { HanimeLoadingContent() }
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
                var links by remember(detail) { mutableStateOf(detail.sources) }
                val versions = links.distinctBy { it.version }
                var version by rememberSaveable(detail.videoCode) {
                    mutableStateOf((versions.firstOrNull { it.active } ?: versions.firstOrNull())?.version.orEmpty())
                }
                val sources = links.filter { it.version == version }.ifEmpty { links.take(1) }
                val ordered = sources.sortedByDescending { it.quality == selectedQuality }
                var attempt by remember(detail, version, selectedQuality) { mutableIntStateOf(0) }
                var refreshed by remember(detail, version, selectedQuality) { mutableStateOf(false) }
                var refreshedPlayer by remember(detail, version, selectedQuality) { mutableIntStateOf(0) }
                var failure by remember(detail, version, selectedQuality) { mutableStateOf<String?>(null) }
                val selectedSource = ordered.getOrNull(attempt % ordered.size.coerceAtLeast(1))
                val kernelPrefs = LocalContext.current.getSharedPreferences("playback", 0)
                val offlineLibrary = remember(context) { OfflineLibrary.get(context) }
                val videoFileSave by offlineLibrary.videoFileSaves.collectAsState()
                val playerOptions = remember(context, detail.videoCode) { readHanimeMpvSettings(context) }
                var keyframes by remember(detail.videoCode) {
                    mutableStateOf(HanimeKeyframeStore(context).read(detail.videoCode))
                }
                var preferredMpv by remember { mutableStateOf(kernelPrefs.getBoolean("mpv", false)) }
                val mpv = preferredMpv xor (attempt >= ordered.size)
                var speed by remember { mutableStateOf(player.playbackParameters.speed) }
                var currentPositionMs by remember(detail.videoCode) { mutableLongStateOf(0L) }
                var isPlaying by remember(detail.videoCode) { mutableStateOf(false) }
                var seekRequestId by remember(detail.videoCode) { mutableLongStateOf(0L) }
                var mpvSeekRequest by remember(detail.videoCode) {
                    mutableStateOf<VideoSeekRequest?>(null)
                }
                val onNextEpisode = {
                    if (kernelPrefs.getBoolean("auto_next_episode", true)) {
                        nextHanimeEpisode(detail.episodes, detail.videoCode)?.let(onRelated)
                    }
                }
                fun switchKernel(useMpv: Boolean) {
                    if (useMpv) {
                        player.pause()
                        player.clearMediaItems()
                    }
                    preferredMpv = useMpv
                    attempt = 0
                    failure = null
                    kernelPrefs.edit().putBoolean("mpv", useMpv).apply()
                }
                val expired = selectedSource?.expired(System.currentTimeMillis()) == true
                LaunchedEffect(failure, expired, attempt, version, selectedQuality) {
                    if (failure == null && !expired && selectedSource != null) return@LaunchedEffect
                    if (!refreshed) {
                        refreshed = true
                        val updated = optional { repository.video(detail.videoCode) }
                        val valid = updated?.sources.orEmpty().filterNot { it.expired(System.currentTimeMillis()) }
                        if (valid.isNotEmpty()) {
                            links = valid
                            if (valid.none { it.version == version }) {
                                version = (valid.firstOrNull { it.active } ?: valid.first()).version
                            }
                            failure = null
                            refreshedPlayer++
                            return@LaunchedEffect
                        }
                    }
                    if (attempt + 1 < ordered.size * 2) {
                        player.pause()
                        failure = null
                        attempt++
                    } else if (expired) failure = "播放链接已过期"
                }
                DisposableEffect(detail.videoCode, player) {
                    onDispose { player.pause() }
                }
                VideoDetailLayout(detail.related, onRelated, comments = {
                    val user = detail.actions
                    DiscussionPanel(
                        load = { offset -> repository.comments(detail.videoCode, offset) },
                        loadReplies = { parent -> repository.replies(detail.videoCode, parent) },
                        publish = if (user == null) null else { parent, text ->
                            repository.publish(detail.videoCode, user, parent, text)
                        }
                    )
                }) {
                    if (selectedSource != null && !expired) {
                        androidx.compose.runtime.key(version, attempt, refreshedPlayer, selectedSource.url, mpv) {
                            if (mpv) {
                                MpvPlayer(selectedSource.url, detail.videoCode, speed,
                                    onFailure = { failure = "MPV 无法载入媒体或连接超时" },
                                    onNextEpisode = onNextEpisode,
                                    keyframes = keyframes,
                                    playerOptions = playerOptions,
                                    keyframeSeekRequest = mpvSeekRequest,
                                    onKeyframeSeekHandled = { requestId ->
                                        if (mpvSeekRequest?.id == requestId) mpvSeekRequest = null
                                    },
                                    onPositionChanged = { currentPositionMs = it },
                                    onPlayingChanged = { isPlaying = it }) { switchKernel(false) }
                            } else {
                                HanimePlayerSurface(
                                    player,
                                    selectedSource,
                                    detail.videoCode,
                                    onFailure = { failure = it },
                                    onNextEpisode = onNextEpisode,
                                    keyframes = keyframes,
                                    playerOptions = playerOptions,
                                    onPositionChanged = { currentPositionMs = it },
                                    onPlayingChanged = { isPlaying = it }
                                )
                            }
                        }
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
                                Text(if (expired) "播放链接已过期" else "暂未解析到视频源", color = Color.White)
                                TextButton(onClick = onRetry) { Text("重新获取") }
                                TextButton(onClick = onOpenWebsite) { Text("网页模式") }
                            }
                        }
                    }

                    if (versions.size > 1) {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            versions.forEach { choice ->
                                FilterChip(choice.version == version, { version = choice.version },
                                    { Text(choice.versionTitle) })
                            }
                        }
                    }
                    if (failure != null && attempt + 1 >= ordered.size * 2) {
                        TextButton(onClick = onRetry) { Text("${failure.orEmpty()} · 重新获取") }
                    }
                    videoFileSave[detail.videoCode]?.let { saved ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                when (saved.status) {
                                    VideoFileSaveStatus.WAITING -> "等待写入所选目录"
                                    VideoFileSaveStatus.SAVING -> "正在写入所选目录"
                                    VideoFileSaveStatus.COMPLETE -> "已保存：${saved.fileName}"
                                    VideoFileSaveStatus.FAILED ->
                                        saved.failure ?: "保存到所选目录失败"
                                },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (saved.status == VideoFileSaveStatus.FAILED)
                                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (saved.status == VideoFileSaveStatus.FAILED) {
                                TextButton(onClick = { offlineLibrary.retryVideoFileSave(detail.videoCode) }) {
                                    Text("重试")
                                }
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
                        SpeedSelector(player) { speed = it }
                        TextButton(onClick = { switchKernel(!mpv) }) { Text(if (mpv) "备用播放" else "默认播放") }
                        if (selectedSource != null && !expired) {
                            val context = LocalContext.current
                            IconButton(onClick = {
                                val saveToDirectory = OfflineLibrary.get(context)
                                    .downloadVideo(detail, selectedSource)
                                val message = when {
                                    saveToDirectory -> "已加入下载队列，完成后保存到所选目录"
                                    VideoDownloadDirectory.read(context) != null &&
                                        isSegmentedVideo(selectedSource.mime, selectedSource.url) ->
                                        "已加入应用内离线库；分段视频不另存为单个文件"
                                    else -> "已加入离线下载队列"
                                }
                                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                            }) { Icon(Icons.Default.Download, "下载当前画质") }
                        }
                        QualitySelector(
                            sources = sources.distinctBy { it.quality },
                            selectedQuality = selectedSource?.quality.orEmpty(),
                            onQualityChange = onQualityChange
                        )
                    }
                    LocalHanimeKeyframes(
                        videoCode = detail.videoCode,
                        currentPositionMs = currentPositionMs,
                        isPlaying = isPlaying,
                        onSeek = { target ->
                            if (mpv) {
                                seekRequestId++
                                mpvSeekRequest = VideoSeekRequest(seekRequestId, target)
                            } else {
                                player.seekTo(target)
                            }
                        },
                        onEntriesChanged = { keyframes = it }
                    )
                    VideoActionsRow(repository, detail, onLogin, onOpenWebsite)
                    if (detail.episodes.isNotEmpty()) EpisodeSelector(detail, onRelated)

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
internal fun QuickVideoFilters(filters: VideoFilters, apply: (VideoFilters) -> Unit) {
    LazyRow(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterChip(filters == VideoFilters(), { apply(VideoFilters()) }, { Text("全部") }) }
        item {
            val selected = filters.terms["genre"] == setOf("新番預告")
            FilterChip(selected, {
                val terms = if (selected) filters.terms - "genre" else filters.terms + ("genre" to setOf("新番預告"))
                apply(filters.copy(terms = terms))
            }, { Text("新番预告") })
        }
        items(listOf("最新上市" to "最新上市", "最新上傳" to "最新上传", "本日排行" to "日榜",
            "本週排行" to "周榜", "本月排行" to "月榜")) { (sort, label) ->
            val selected = filters.terms["sort"] == setOf(sort)
            FilterChip(selected, {
                val terms = if (selected) filters.terms - "sort" else filters.terms + ("sort" to setOf(sort))
                apply(filters.copy(terms = terms))
            }, { Text(label) })
        }
    }
}

@Composable
internal fun EpisodeSelector(detail: HanimeVideoDetail, onOpen: (HanimeVideoItem) -> Unit) {
    val current = detail.episodes.indexOfFirst { it.videoCode == detail.videoCode }
    val state = androidx.compose.foundation.lazy.rememberLazyListState((current - 1).coerceAtLeast(0))
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(detail.seriesName ?: "选集", style = MaterialTheme.typography.titleMedium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(detail.episodes, key = { it.videoCode }) { episode ->
                val selected = detail.videoCode == episode.videoCode
                FilterChip(selected, { if (!selected) onOpen(episode) }, {
                    Text(episode.title, Modifier.widthIn(max = 196.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoDetailLayout(
    related: List<HanimeVideoItem>,
    onRelated: (HanimeVideoItem) -> Unit,
    comments: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    var selected by rememberSaveable { mutableIntStateOf(if (related.isEmpty()) 1 else 0) }
    val recommendations = androidx.compose.foundation.lazy.rememberLazyListState()
    val panel: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            PrimaryTabRow(selectedTabIndex = selected) {
                listOf("相关推荐", "评论").forEachIndexed { index, label ->
                    Tab(selected == index, { selected = index }, text = { Text(label) })
                }
            }
            if (selected == 1) comments()
            else LazyColumn(Modifier.fillMaxSize(), state = recommendations,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (related.isEmpty()) item { Text("暂无相关推荐") }
                items(related, key = { it.videoCode }) { item ->
                    HanimeVideoCard(item, onClick = { onRelated(item) })
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = maxWidth >= 680.dp
        val railWidth = (maxWidth * 0.34f).coerceIn(280.dp, 400.dp)
        val panelHeight = maxHeight
        val scroll = rememberScrollState()
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 1060.dp).fillMaxWidth().verticalScroll(scroll)) {
                    content()
                    if (!side) panel(Modifier.fillMaxWidth().height(panelHeight))
                }
            }
            if (side) panel(Modifier.width(railWidth))
        }
    }
}

@Composable
private fun AccountMenu(repository: HanimeRepository, open: (String) -> Unit, onShelf: (String, VideoShelf) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (!expanded) return@LaunchedEffect
        loading = true
        failure = false
        user = null
        try {
            user = repository.profileId()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failure = true
        } finally {
            loading = false
        }
    }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Default.AccountCircle, "视频账号") }
        DropdownMenu(expanded, { expanded = false }) {
            val id = user
            if (loading) LinearProgressIndicator()
            if (failure) Text("账号状态读取失败", Modifier.padding(12.dp))
            if (id != null) VideoShelf.entries.forEach { shelf ->
                DropdownMenuItem(text = { Text(shelf.title) }, onClick = {
                    expanded = false
                    onShelf(id, shelf)
                })
            }
            val links = buildList {
                if (id == null) {
                    if (!loading) add("登录 Han1me" to "login")
                } else {
                    add("账号资料" to "user/$id/edit")
                }
                add("网页模式" to "")
            }
            links.forEach { (label, path) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    expanded = false
                    open(HANIME_HOME_URL + path)
                })
            }
        }
    }
}

@Composable
internal fun VideoActionsRow(
    repository: HanimeRepository,
    detail: HanimeVideoDetail,
    onLogin: () -> Unit,
    onOpenWebsite: () -> Unit
) {
    val context = LocalContext.current
    val library = remember { VideoLibrary(context) }
    var starred by remember(detail.videoCode) {
        mutableStateOf(library.read(false).any { it.videoCode == detail.videoCode })
    }
    var actions by remember(detail) { mutableStateOf(detail.actions) }
    var busy by remember(detail) { mutableStateOf(false) }
    var failed by remember(detail) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val current = actions
    fun change(like: Boolean, playlist: String? = null, subscribe: Boolean = false) {
        if (current == null || busy) return
        busy = true
        failed = false
        scope.launch {
            try {
                actions = if (subscribe) repository.subscribe(detail.videoCode, current)
                    else repository.changeList(detail.videoCode, current, like, playlist)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        TextButton({
            library.update(detail, history = false, remove = starred)
            starred = !starred
        }) { Text(if (starred) "已收藏" else "本机收藏") }
        if (current == null) TextButton(onClick = onLogin) { Text("登录 Han1me") }
        current?.liked?.let { liked ->
            TextButton(enabled = !busy, onClick = { change(true) }) {
                Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null)
                Text(if (liked) "已喜欢" else "喜欢")
            }
        }
        current?.later?.let { later ->
            TextButton(enabled = !busy, onClick = { change(false) }) {
                Icon(if (later) Icons.Default.WatchLater else Icons.Default.Schedule, null)
                Text(if (later) "已加稍后观看" else "稍后观看")
            }
        }
        if (current != null) Box {
            var open by remember { mutableStateOf(false) }
            TextButton(onClick = { open = true }) {
                Icon(Icons.Default.PlaylistAdd, null)
                Text("播放列表")
            }
            DropdownMenu(open, { open = false }) {
                current.playlists.forEach { list ->
                    DropdownMenuItem(
                        text = { Text(list.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Checkbox(list.selected, onCheckedChange = null) },
                        enabled = !busy,
                        onClick = { open = false; change(false, list.code) }
                    )
                }
                DropdownMenuItem(text = { Text("在站内新建列表") }, onClick = {
                    open = false
                    onOpenWebsite()
                })
            }
        }
        current?.subscription?.let { artist ->
            TextButton(enabled = !busy, onClick = { change(false, subscribe = true) }) {
                Text((if (artist.subscribed) "取消订阅 " else "订阅 ") + artist.name.ifBlank { "作者" })
            }
        }
        TextButton(onClick = onOpenWebsite) { Text("网页详情") }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (failed) TextButton(onClick = onOpenWebsite) { Text("同步未确认，打开站点核对") }
}

@Composable
internal fun SpeedSelector(player: ExoPlayer, onChange: (Float) -> Unit = {}) {
    var speed by remember(player) { mutableStateOf(player.playbackParameters.speed) }
    var expanded by remember { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackParametersChanged(
                playbackParameters: androidx.media3.common.PlaybackParameters
            ) {
                speed = playbackParameters.speed
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    Box {
        TextButton(onClick = { expanded = true }) { Text("${speed}x") }
        DropdownMenu(expanded, { expanded = false }) {
            HANIME_PLAYBACK_SPEEDS.forEach {
                DropdownMenuItem(text = { Text("${it}x") }, onClick = {
                    player.setPlaybackSpeed(it)
                    onChange(it)
                    speed = it
                    expanded = false
                })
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
internal fun HanimePlayerSurface(
    player: ExoPlayer,
    source: HanimeVideoSource,
    code: String,
    onNextEpisode: () -> Unit = {},
    onFailure: (String) -> Unit = {},
    onPositionChanged: (Long) -> Unit = {},
    onPlayingChanged: (Boolean) -> Unit = {},
    keyframes: List<HanimeKeyframe> = emptyList(),
    playerOptions: HanimeMpvSettings? = null
) {
    val context = LocalContext.current
    val activity = context as? MainActivity
    val options = playerOptions ?: remember(context) { readHanimeMpvSettings(context) }
    val storage = remember { context.getSharedPreferences("hanime_positions", 0) }
    val playbackSettings = remember(context) { context.getSharedPreferences("playback", 0) }
    val pipHost = remember(player) {
        VideoPictureInPictureHost(
            player = player,
            aspectRatio = playerVideoAspectRatio(
                player.videoSize.width,
                player.videoSize.height,
                player.videoSize.pixelWidthHeightRatio
            ) ?: (16f / 9f),
            eligible = player.isPlaying,
            playing = player.isPlaying,
            onTogglePlayPause = {
                if (player.isPlaying) player.pause() else player.play()
            }
        )
    }
    DisposableEffect(activity, pipHost) {
        if (activity == null) {
            onDispose {}
        } else {
            fun updatePipHost() {
                pipHost.aspectRatio = playerVideoAspectRatio(
                    player.videoSize.width,
                    player.videoSize.height,
                    player.videoSize.pixelWidthHeightRatio
                ) ?: (16f / 9f)
                pipHost.playing = player.isPlaying
                pipHost.eligible = player.isPlaying
                activity.updatePipParams()
            }

            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    updatePipHost()
                }

                override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                    updatePipHost()
                }
            }
            activity.registerPipHost(pipHost)
            player.addListener(listener)
            updatePipHost()
            onDispose {
                player.removeListener(listener)
                activity.unregisterPipHost(pipHost)
            }
        }
    }
    var looping by remember(context) {
        mutableStateOf(playbackSettings.getBoolean("repeat_one", false))
    }
    val currentOnNextEpisode by rememberUpdatedState(onNextEpisode)
    val currentOnFailure by rememberUpdatedState(onFailure)
    val currentOnPositionChanged by rememberUpdatedState(onPositionChanged)
    val currentOnPlayingChanged by rememberUpdatedState(onPlayingChanged)
    val currentLooping by rememberUpdatedState(looping)
    LaunchedEffect(player, looping) {
        player.repeatMode = if (looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }
    fun savePosition() {
        if (player.currentMediaItem?.mediaId != code) return
        val progress = player.currentPosition
        if (player.playbackState == Player.STATE_ENDED ||
            videoResumePosition(progress, player.duration) == 0L) {
            storage.edit().remove(code).apply()
        } else if (progress > 0) storage.edit().putLong(code, progress).apply()
    }
    LaunchedEffect(player, code) {
        while (true) {
            if (player.currentMediaItem?.mediaId == code) {
                currentOnPositionChanged(player.currentPosition.coerceAtLeast(0L))
                currentOnPlayingChanged(player.isPlaying)
            }
            delay(500)
        }
    }
    LaunchedEffect(player, code) {
        while (true) {
            delay(5000)
            if (player.isPlaying) savePosition()
        }
    }
    var playbackError by remember(source.url) { mutableStateOf<String?>(null) }
    var retryGeneration by remember(source.url) { mutableIntStateOf(0) }
    var restoringSavedPosition by remember(player, code) { mutableStateOf(false) }
    var videoAspectRatio by remember(player, code) { mutableStateOf<Float?>(null) }
    LaunchedEffect(source.url, retryGeneration) {
        playbackError = null
        val replacingSameVideo = player.currentMediaItem?.mediaId == code &&
            player.playbackState != Player.STATE_ENDED
        val shouldPlay = !replacingSameVideo || player.playWhenReady
        val position = if (replacingSameVideo) {
            player.currentPosition.coerceAtLeast(0L)
        } else videoResumePosition(storage.getLong(code, 0), 0L)
        restoringSavedPosition = !replacingSameVideo
        player.setMediaItem(MediaItem.Builder().setMediaId(code).setUri(source.url).setMimeType(source.mime).build(), position)
        player.prepare()
        player.playWhenReady = shouldPlay
    }
    DisposableEffect(player, source.url, code) {
        val listener = object : Player.Listener {
            private var advancedFromEnded = false

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                currentOnPlayingChanged(isPlaying)
                if (!isPlaying) savePosition()
            }

            override fun onPositionDiscontinuity(
                oldPosition: androidx.media3.common.Player.PositionInfo,
                newPosition: androidx.media3.common.Player.PositionInfo,
                reason: Int
            ) {
                if (newPosition.mediaItem?.mediaId == code) {
                    currentOnPositionChanged(newPosition.positionMs.coerceAtLeast(0L))
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (player.currentMediaItem?.mediaId != code) return
                currentOnPositionChanged(player.currentPosition.coerceAtLeast(0L))
                currentOnPlayingChanged(player.isPlaying)
                if (playbackState == Player.STATE_READY && restoringSavedPosition) {
                    restoringSavedPosition = false
                    if (videoResumePosition(player.currentPosition, player.duration) == 0L &&
                        player.currentPosition > 0L
                    ) {
                        storage.edit().remove(code).apply()
                        player.seekTo(0L)
                    }
                }
                if (playbackState == Player.STATE_ENDED && !advancedFromEnded && !currentLooping) {
                    advancedFromEnded = true
                    storage.edit().remove(code).apply()
                    currentOnNextEpisode()
                } else if (playbackState != Player.STATE_ENDED) {
                    advancedFromEnded = false
                }
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                videoAspectRatio = playerVideoAspectRatio(
                    videoSize.width,
                    videoSize.height,
                    videoSize.pixelWidthHeightRatio
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                val http = error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
                val reason = http?.let { "HTTP ${it.responseCode}" } ?: error.errorCodeName.removePrefix("ERROR_CODE_")
                playbackError = "播放失败 · $reason"
                currentOnFailure(reason)
            }
        }
        player.addListener(listener)
        currentOnPositionChanged(player.currentPosition.coerceAtLeast(0L))
        currentOnPlayingChanged(player.isPlaying)
        onDispose {
            savePosition()
            player.removeListener(listener)
        }
    }
    var fullscreen by rememberSaveable(code) { mutableStateOf(false) }
    var gestureLocked by rememberSaveable(code) { mutableStateOf(false) }
    LaunchedEffect(fullscreen) {
        if (!fullscreen) {
            gestureLocked = false
        }
    }
    val useLargeVideoLayout = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val lifecycleOwner = LocalLifecycleOwner.current
    val orientationManager = remember(activity) { activity?.let(::HanimeOrientationManager) }
    val latestFullscreen by rememberUpdatedState(fullscreen)
    val latestVideoAspectRatio by rememberUpdatedState(videoAspectRatio)
    val lastAutoFullscreenTime = remember { mutableLongStateOf(0L) }
    SideEffect {
        orientationManager?.onOrientationChanged = { orientation ->
            val now = System.currentTimeMillis()
            val portraitVideo = latestVideoAspectRatio?.let { it < 1.2f } ?: false
            val playerReady = player.currentMediaItem != null &&
                player.playbackState != Player.STATE_ENDED &&
                player.playbackState != Player.STATE_IDLE
            if (!useLargeVideoLayout && playerReady && !portraitVideo) {
                if (orientation.isLandscape && !latestFullscreen &&
                    now - lastAutoFullscreenTime.longValue > 2_000L
                ) {
                    lastAutoFullscreenTime.longValue = now
                    fullscreen = true
                } else if (orientation == HanimeDeviceOrientation.PORTRAIT && latestFullscreen) {
                    fullscreen = false
                }
            }
        }
    }
    DisposableEffect(lifecycleOwner, orientationManager) {
        val manager = orientationManager
        if (manager == null) {
            onDispose {}
        } else {
            lifecycleOwner.lifecycle.addObserver(manager)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(manager)
                manager.disable()
            }
        }
    }
    var capturedOrientation by remember { mutableStateOf(false) }
    var orientationBeforeFullscreen by remember {
        mutableIntStateOf(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
    }
    fun restoreOrientation() {
        val target = activity ?: return
        if (capturedOrientation) {
            target.requestedOrientation = orientationBeforeFullscreen
            capturedOrientation = false
        }
    }
    DisposableEffect(Unit) {
        onDispose { restoreOrientation() }
    }
    LaunchedEffect(fullscreen, videoAspectRatio) {
        val target = activity ?: return@LaunchedEffect
        if (!fullscreen) {
            restoreOrientation()
            return@LaunchedEffect
        }
        if (!capturedOrientation) {
            orientationBeforeFullscreen = target.requestedOrientation
            capturedOrientation = true
        }
        videoAspectRatio?.let { ratio ->
            target.requestedOrientation = if (ratio >= 1.2f) {
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
    }
    if (activity?.floatingPlayer === player) return
    val surface: @Composable () -> Unit = {
        PlayerFrame(
            player = player,
            playbackError = playbackError,
            fullscreen = fullscreen,
            isLooping = looping,
            keyframes = keyframes,
            playerOptions = options,
            toggleFullscreen = { fullscreen = !fullscreen },
            gestureLocked = gestureLocked,
            toggleGestureLock = { gestureLocked = !gestureLocked },
            toggleLooping = {
                looping = !looping
                playbackSettings.edit().putBoolean("repeat_one", looping).apply()
            },
            restart = {
                storage.edit().remove(code).apply()
                player.seekTo(0)
                player.play()
            },
            retry = { retryGeneration++ }
        )
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(videoAspectRatio ?: (16f / 9f))
            .background(Color.Black)
    ) {
        if (!fullscreen) surface()
    }
    if (fullscreen) {
        Dialog(onDismissRequest = { fullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            val view = LocalView.current
            DisposableEffect(view) {
                val window = (view.parent as DialogWindowProvider).window
                val controller = WindowCompat.getInsetsController(window, view)
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
                onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
            }
            surface()
        }
    }
}

@Composable
private fun PlayerFrame(
    player: ExoPlayer,
    playbackError: String?,
    fullscreen: Boolean,
    isLooping: Boolean,
    keyframes: List<HanimeKeyframe>,
    playerOptions: HanimeMpvSettings,
    toggleFullscreen: () -> Unit,
    gestureLocked: Boolean,
    toggleGestureLock: () -> Unit,
    toggleLooping: () -> Unit,
    restart: () -> Unit,
    retry: () -> Unit
) {
    val context = LocalContext.current
    var controls by remember { mutableStateOf(true) }
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var position by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0L)) }
    var duration by remember(player) {
        mutableLongStateOf(player.duration.takeIf { it > 0L } ?: 0L)
    }
    var seeking by remember { mutableStateOf(false) }
    var seekFraction by remember { mutableFloatStateOf(0f) }
    var indicator by remember { mutableStateOf<VideoGestureIndicator?>(null) }
    var speedBeforeBoost by remember(player) { mutableFloatStateOf(player.playbackParameters.speed) }
    var speedBoosted by remember(player) { mutableStateOf(false) }
    var lockVisible by remember { mutableStateOf(false) }
    LaunchedEffect(lockVisible, fullscreen) {
        if (!fullscreen || !lockVisible) return@LaunchedEffect
        delay(1_800)
        lockVisible = false
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                position = player.currentPosition.coerceAtLeast(0L)
                duration = player.duration.takeIf { it > 0L } ?: 0L
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                position = player.currentPosition.coerceAtLeast(0L)
                duration = player.duration.takeIf { it > 0L } ?: 0L
            }
        }
        player.addListener(listener)
        onDispose {
            if (speedBoosted) player.setPlaybackSpeed(speedBeforeBoost)
            player.removeListener(listener)
        }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.takeIf { it > 0L } ?: 0L
            playing = player.isPlaying
            delay(if (fullscreen && keyframes.isNotEmpty()) 100 else 400)
        }
    }
    LaunchedEffect(controls, playing, playbackError, seeking, speedBoosted, indicator, gestureLocked) {
        if (controls && !gestureLocked && playing && playbackError == null && !seeking && !speedBoosted && indicator == null) {
            delay(3_000)
            controls = false
        }
    }

    val controlsVisible = controls && !gestureLocked
    Box(Modifier.fillMaxSize().background(Color.Black).testTag("video-frame")) {
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    this.player = player
                    useController = false
                    setKeepContentOnPlayerReset(true)
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize()
        )
        Box(
            Modifier.fillMaxSize().testTag("video-gestures").videoPlayerGestures(
                enabled = playbackError == null,
                dragEnabled = !speedBoosted && !gestureLocked,
                durationMs = { player.duration.takeIf { it > 0L } ?: 0L },
                positionMs = { player.currentPosition.coerceAtLeast(0L) },
                onTap = {
                    if (gestureLocked) {
                        lockVisible = true
                    } else {
                        controls = !controls
                    }
                },
                onDoubleTap = {
                    if (!gestureLocked) {
                        if (player.isPlaying) player.pause() else player.play()
                        controls = true
                    }
                },
                onLongPressStart = {
                    if (!gestureLocked && player.isPlaying && !speedBoosted) {
                        speedBeforeBoost = player.playbackParameters.speed
                        player.setPlaybackSpeed(speedBeforeBoost * playerOptions.longPressSpeedMultiplier)
                        speedBoosted = true
                    }
                },
                onLongPressEnd = {
                    if (speedBoosted) {
                        player.setPlaybackSpeed(speedBeforeBoost)
                        speedBoosted = false
                    }
                },
                onSeek = {
                    if (!gestureLocked) {
                        player.seekTo(it)
                        position = it
                    }
                },
                slideSensitivity = hanimeRealSlideSensitivity(playerOptions.slideSensitivity),
                onIndicator = { indicator = it }
            )
        )
        if (fullscreen) {
            HanimeKeyframeCountdownOverlay(
                positionMs = position,
                keyframes = keyframes,
                remindAheadMs = playerOptions.countdownSeconds * 1_000,
                showPrompt = playerOptions.showCountdownPrompt,
                modifier = Modifier.align(Alignment.TopStart).padding(top = 80.dp, start = 12.dp)
            )
        }
        if (!controlsVisible && playerOptions.showBottomProgress && duration > 0L) {
            LinearProgressIndicator(
                progress = { (position.toFloat() / duration).coerceIn(0f, 1f) },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp)
            )
        }
        val activity = context as? MainActivity
        if (controlsVisible || playbackError != null) {
            if (activity != null && activity.packageManager.hasSystemFeature(
                    android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE
                )) {
                IconButton(
                    onClick = {
                        activity.startFloating(
                            player,
                            playerVideoAspectRatio(
                                player.videoSize.width,
                                player.videoSize.height,
                                player.videoSize.pixelWidthHeightRatio
                            )
                        )
                    },
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(8.dp))
                ) {
                    Icon(Icons.Default.PictureInPictureAlt, "画中画", tint = Color.White)
                }
            }
            IconButton(
                onClick = toggleFullscreen,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(8.dp))
            ) {
                Icon(
                    if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    if (fullscreen) "退出全屏" else "全屏",
                    tint = Color.White
                )
            }
            Row(
                modifier = Modifier.align(Alignment.Center),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = restart) {
                    Icon(Icons.Default.Replay, "从头播放", tint = Color.White)
                }
                IconButton(onClick = {
                    if (player.isPlaying) player.pause() else player.play()
                }) {
                    Icon(
                        if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (playing) "暂停" else "播放",
                        tint = Color.White
                    )
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                val shownFraction = if (seeking) seekFraction else if (duration > 0L) {
                    (position.toFloat() / duration).coerceIn(0f, 1f)
                } else 0f
                Slider(
                    value = shownFraction,
                    onValueChange = {
                        seeking = true
                        seekFraction = it
                    },
                    onValueChangeFinished = {
                        if (duration > 0L) player.seekTo((seekFraction * duration).toLong())
                        seeking = false
                    },
                    enabled = duration > 0L
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${videoTimeLabel(position)} / ${videoTimeLabel(duration)}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    TextButton(onClick = toggleLooping) {
                        Icon(
                            Icons.Default.RepeatOne,
                            contentDescription = if (isLooping) "关闭单曲循环" else "开启单曲循环",
                            tint = if (isLooping) MaterialTheme.colorScheme.primary else Color.White
                        )
                        Text(if (isLooping) "单曲循环" else "循环关", color = Color.White)
                    }
                }
            }
        }
        VideoGestureLockControl(
            fullscreen = fullscreen,
            locked = gestureLocked,
            visible = if (gestureLocked) lockVisible else controls || lockVisible,
            onToggle = {
                lockVisible = true
                toggleGestureLock()
            },
            modifier = Modifier.align(Alignment.CenterEnd)
        )
        indicator?.let { current ->
            val text = when (current.type) {
                VideoGestureType.SEEK -> "进度 ${current.value} / ${current.subtitle}"
                VideoGestureType.VOLUME -> "音量 ${current.value}"
                VideoGestureType.BRIGHTNESS -> "亮度 ${current.value}"
            }
            Text(
                text,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium
            )
        }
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
                TextButton(onClick = retry) { Text("重试播放") }
            }
        }
    }
}

internal fun nextHanimeEpisode(
    episodes: List<HanimeVideoItem>,
    currentCode: String
): HanimeVideoItem? {
    val currentIndex = episodes.indexOfFirst { it.videoCode == currentCode }
    return if (currentIndex < 0) null else episodes.getOrNull(currentIndex + 1)
}

private fun videoTimeLabel(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = totalSeconds / 60L % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(totalSeconds / 60L, seconds)
}

internal fun createHanimePlayer(context: android.content.Context): ExoPlayer {
    val dataSource = DefaultDataSource.Factory(context, OfflineLibrary.videoHttp())
    return ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
        .build().apply { setPlaybackSpeed(readHanimeMpvSettings(context).defaultSpeed) }
}
