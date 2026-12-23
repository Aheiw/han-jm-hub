package app.dualdeck.hanjm.ui

import android.content.Context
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
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.*
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

internal class VideoLibrary(context: Context) {
    private val prefs = context.getSharedPreferences("video_library", 0)

    fun read(history: Boolean): List<HanimeVideoItem> {
        val array = JSONArray(prefs.getString(if (history) "history" else "stars", "[]"))
        return List(array.length()) {
            val row = array.getJSONObject(it)
            HanimeVideoItem(row.getString("id"), row.getString("title"), row.optString("cover"))
        }
    }

    fun update(detail: HanimeVideoDetail, history: Boolean, remove: Boolean = false) {
        val rows = read(history).filterNot { it.videoCode == detail.videoCode }.toMutableList()
        if (!remove) rows.add(0, HanimeVideoItem(detail.videoCode, detail.title, detail.coverUrl.orEmpty()))
        val data = JSONArray()
        (if (history) rows.take(200) else rows).forEach {
            data.put(JSONObject().put("id", it.videoCode).put("title", it.title).put("cover", it.coverUrl))
        }
        prefs.edit().putString(if (history) "history" else "stars", data.toString()).apply()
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
    video: (HanimeVideoItem) -> Unit, comic: (ComicSummary) -> Unit
) {
    val context = LocalContext.current
    val repo = remember { HanimeRepository() }
    val member by JmSession.member.collectAsState()
    val localVideos = remember(history) { VideoLibrary(context).read(history) }
    val localComics = remember(history) {
        (if (history) library.history() else library.favorites()).map {
            ComicSummary(it.albumId, it.title, emptyList(), emptyList(), it.coverUrl)
        }
    }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var owner by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        error = false
        try { owner = repo.profileId() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    val videos = remember(owner, history) { SourcePages<HanimeVideoItem>() }
    val comics = remember(member, history) { SourcePages<ComicSummary>() }
    val account = member
    val cloudV = loadPages(videos, history, owner.orEmpty(), false,
        owner != null && filter != 2, HanimeVideoItem::videoCode) { page ->
        val result = repo.shelf(checkNotNull(owner), if (history) VideoShelf.HISTORY else VideoShelf.LIKES, page)
        result.items to result.totalPages
    }
    val cloudC = loadPages(comics, history, account ?: "", false,
        account != null && filter != 1, ComicSummary::id) { page ->
        val result = JmSession.shelf(checkNotNull(account), "0", page, history)
        result.comics to if (result.hasNext) page + 1 else page
    }
    val entries = mixMediaFeed(
        if (filter == 2) emptyList() else localVideos + cloudV.items,
        if (filter == 1) emptyList() else localComics + cloudC.items)
    Column(modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        Text(if (history) "历史" else "收藏", Modifier.padding(10.dp), style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("全部", "视频", "漫画").forEachIndexed { index, label ->
                FilterChip(filter == index, { filter = index }, { Text(label) })
            }
        }
        LazyVerticalStaggeredGrid(StaggeredGridCells.Adaptive(LocalCardWidth.current),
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
                    if (error || cloudV.error != null || cloudC.error != null) {
                        TextButton({
                            if (error) refresh++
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
