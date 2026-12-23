package app.dualdeck.hanjm.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

internal data class VideoHistoryEntry(val item: HanimeVideoItem, val watchedAt: Long)

internal class CombinedLibraryState {
    val videos = SourcePages<HanimeVideoItem>()
    val comics = SourcePages<ComicSummary>()
    var owner by mutableStateOf<String?>(null)
    var ownerResolved by mutableStateOf(false)
    var ownerSessionRevision by mutableStateOf(-1L)
    var ownerError by mutableStateOf(false)
    var refresh by mutableIntStateOf(0)
}

internal interface CombinedLibraryCloud {
    val member: StateFlow<JmMember?>
    val videoAccountSession: StateFlow<HanimeAccountSnapshot>
    suspend fun videoOwner(): String?
    suspend fun videoPage(owner: String, history: Boolean, page: Int): Pair<List<HanimeVideoItem>, Int>
    suspend fun comicPage(owner: JmMember, history: Boolean, page: Int): Pair<List<ComicSummary>, Boolean>
}

private class SessionCombinedLibraryCloud(
    private val repo: HanimeRepository
) : CombinedLibraryCloud {
    override val member: StateFlow<JmMember?> get() = JmSession.member
    override val videoAccountSession: StateFlow<HanimeAccountSnapshot> get() = HanimeAccountSession.state
    override suspend fun videoOwner() = repo.profileId()
    override suspend fun videoPage(owner: String, history: Boolean, page: Int) =
        repo.shelf(owner, if (history) VideoShelf.HISTORY else VideoShelf.LIKES, page)
            .let { it.items to it.totalPages }

    override suspend fun comicPage(owner: JmMember, history: Boolean, page: Int) =
        JmSession.shelf(owner, "0", page, history).let { it.comics to it.hasNext }
}

internal class VideoLibrary(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("video_library", 0))

    private fun entries(history: Boolean): List<VideoHistoryEntry> = runCatching {
        val array = JSONArray(prefs.getString(if (history) "history" else "stars", "[]"))
        (0 until array.length()).mapNotNull { index ->
            val row = array.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
            VideoHistoryEntry(
                HanimeVideoItem(id, row.optString("title"), row.optString("cover")),
                row.optLong("watchedAt")
            )
        }.distinctBy { it.item.videoCode }
    }.getOrDefault(emptyList())

    fun read(history: Boolean): List<HanimeVideoItem> = entries(history).map { it.item }

    fun historyEntries(): List<VideoHistoryEntry> = entries(true)

    private fun write(history: Boolean, rows: List<VideoHistoryEntry>) {
        val data = JSONArray()
        (if (history) rows.take(200) else rows).forEach {
            data.put(JSONObject().put("id", it.item.videoCode).put("title", it.item.title)
                .put("cover", it.item.coverUrl).put("watchedAt", it.watchedAt))
        }
        prefs.edit().putString(if (history) "history" else "stars", data.toString()).apply()
    }

    fun update(detail: HanimeVideoDetail, history: Boolean, remove: Boolean = false) = synchronized(prefs) {
        val rows = entries(history).filterNot { it.item.videoCode == detail.videoCode }.toMutableList()
        if (!remove) {
            rows.add(0, VideoHistoryEntry(
                HanimeVideoItem(detail.videoCode, detail.title, detail.coverUrl.orEmpty()),
                if (history) System.currentTimeMillis() else 0L
            ))
        }
        write(history, rows)
    }

    fun removeHistory(videoIds: Set<String>) = synchronized(prefs) {
        write(true, historyEntries().filterNot { it.item.videoCode in videoIds })
    }

    fun clearHistory() = synchronized(prefs) {
        prefs.edit().remove("history").apply()
    }
}

@Composable
internal fun ProfileScreen(modifier: Modifier, open: (MainTab) -> Unit) {
    val links = listOf(
        Triple(MainTab.CONTINUE, "继续观看与阅读", Icons.Default.History),
        Triple(MainTab.DOWNLOADS, "下载与离线", Icons.Default.Download),
        Triple(MainTab.VIDEO, "Han1me 视频与账号", Icons.Default.Movie),
        Triple(MainTab.COMICS, "JM 漫画与账号", Icons.AutoMirrored.Filled.MenuBook),
        Triple(MainTab.SETTINGS, "设置", Icons.Default.Settings)
    )
    LazyColumn(modifier.fillMaxSize()) {
        item { Text("我的", Modifier.padding(20.dp), style = MaterialTheme.typography.headlineSmall) }
        items(links) { (destination, title, icon) ->
            ListItem(headlineContent = { Text(title) }, leadingContent = { Icon(icon, null) },
                trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                modifier = Modifier.clickable { open(destination) })
        }
    }
}

@Composable
internal fun CombinedLibrary(
    modifier: Modifier, history: Boolean, library: ComicLibraryStore,
    video: (HanimeVideoItem) -> Unit, comic: (ComicSummary) -> Unit,
    retained: CombinedLibraryState = remember { CombinedLibraryState() },
    cloud: CombinedLibraryCloud? = null
) {
    val context = LocalContext.current
    val repo = remember { HanimeRepository() }
    val source = remember(repo, cloud) { cloud ?: SessionCombinedLibraryCloud(repo) }
    val member by source.member.collectAsState()
    val accountSession by source.videoAccountSession.collectAsState()
    var localVersion by remember { mutableIntStateOf(0) }
    var manageLocal by rememberSaveable { mutableStateOf(false) }
    val localVideos = remember(history, localVersion) { VideoLibrary(context).read(history) }
    val localComics = remember(history, localVersion) {
        (if (history) library.browseHistory().map { it.item }.distinctBy { it.albumId } else library.favorites()).map {
            ComicSummary(it.albumId, it.title, emptyList(), emptyList(), it.coverUrl)
        }
    }
    if (manageLocal) {
        LocalLibraryManager(
            modifier = modifier, library = library, history = history,
            onBack = { manageLocal = false; localVersion++ },
            onVideo = video, onComic = { item ->
                comic(ComicSummary(item.albumId, item.title, emptyList(), emptyList(), item.coverUrl))
            },
            onChanged = { localVersion++ }
        )
        return
    }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(retained, retained.refresh, accountSession.revision) {
        if (retained.ownerResolved && retained.ownerSessionRevision == accountSession.revision) {
            return@LaunchedEffect
        }
        retained.ownerError = false
        try {
            val owner = if (accountSession.resolved) accountSession.owner else source.videoOwner()
            val latestSession = source.videoAccountSession.value
            retained.owner = if (latestSession.resolved) latestSession.owner else owner
            retained.ownerSessionRevision = latestSession.revision
            retained.ownerResolved = true
        }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            retained.ownerError = true
            retained.ownerResolved = true
            retained.ownerSessionRevision = source.videoAccountSession.value.revision
        }
    }
    val videos = retained.videos
    val comics = retained.comics
    val account = member
    val cloudV = loadPages(videos, history, retained.owner.orEmpty(), false,
        retained.ownerResolved && retained.owner != null && filter != 2, HanimeVideoItem::videoCode) { page ->
        source.videoPage(checkNotNull(retained.owner), history, page)
    }
    val cloudC = loadPages(comics, history, account ?: "", false,
        account != null && filter != 1, ComicSummary::id) { page ->
        val result = source.comicPage(checkNotNull(account), history, page)
        result.first to if (result.second) page + 1 else page
    }
    val entries = mixMediaFeed(
        if (filter == 2) emptyList() else localVideos + cloudV.items,
        if (filter == 1) emptyList() else localComics + cloudC.items)
    Column(modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (history) "历史" else "收藏", Modifier.weight(1f).padding(10.dp),
                style = MaterialTheme.typography.headlineSmall)
            IconButton(onClick = { manageLocal = true }) {
                Icon(Icons.Default.ManageSearch, if (history) "管理本地历史" else "管理本地漫画收藏夹")
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("全部", "视频", "漫画").forEachIndexed { index, label ->
                FilterChip(filter == index, { filter = index }, { Text(label) })
            }
        }
        LazyVerticalStaggeredGrid(StaggeredGridCells.Adaptive(LocalCardWidth.current),
            modifier = Modifier.testTag("combined-library-list"),
            state = rememberLazyStaggeredGridState(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalItemSpacing = 8.dp) {
            items(entries, key = MixedFeedItem::key) { item ->
                MixedFeedCard(item) {
                    when (item) {
                        is MixedFeedItem.Video -> video(item.item)
                        is MixedFeedItem.Comic -> comic(item.item)
                    }
                }
            }
            item(span = StaggeredGridItemSpan.FullLine) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (cloudV.isLoading || cloudC.isLoading) CircularProgressIndicator()
                    else if (entries.isEmpty()) Text(if (history) "暂无浏览记录" else "暂无收藏")
                    if (retained.ownerError || cloudV.error != null || cloudC.error != null) {
                        TextButton({
                            if (retained.ownerError) {
                                retained.ownerResolved = false
                                retained.refresh++
                            }
                            if (cloudV.error != null) videos.request++
                            if (cloudC.error != null) comics.request++
                        }) { Text("云端加载失败，重试") }
                    }
                    if (cloudV.canLoadMoreAutomatically || cloudC.canLoadMoreAutomatically) {
                        TextButton({
                            if (cloudV.canLoadMoreAutomatically) videos.request++
                            if (cloudC.canLoadMoreAutomatically) comics.request++
                        }) { Text("加载更多") }
                    }
                }
            }
        }
    }
}
