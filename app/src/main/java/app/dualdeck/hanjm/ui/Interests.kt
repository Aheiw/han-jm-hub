package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.dualdeck.hanjm.data.*
import io.github.jukomu.jmcomic.api.enums.SearchMainTag
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal suspend fun <T> optional(block: suspend () -> T): T? = try { block() }
catch (e: CancellationException) { throw e } catch (_: Exception) { null }

@Composable
internal fun InterestSettings() {
    val context = LocalContext.current
    val member by JmSession.member.collectAsState()
    var editing by remember { mutableStateOf(false) }
    TextButton({ editing = true }) { Text("本机收藏标签与关注作者") }
    if (!editing) return
    val owner by produceState<String?>(null) { value = optional { HanimeRepository().profileId() } }
    val v = context.getSharedPreferences("video_interests", 0)
    val c = context.getSharedPreferences("comic_interests", 0)
    var tags by remember(owner) { mutableStateOf(owner?.let { v.getString(it, "") }.orEmpty()) }
    var authors by remember(member) { mutableStateOf(member?.let { c.getString(it.name, "") }.orEmpty()) }
    AlertDialog(onDismissRequest = { editing = false }, title = { Text("本机关注") },
        text = {
            Column {
                if (owner != null) OutlinedTextField(tags, { tags = it }, label = { Text("视频标签（逗号分隔）") })
                else Text("视频账号未登录或暂不可用")
                if (member != null) OutlinedTextField(authors, { authors = it }, label = { Text("漫画作者（逗号分隔）") })
                else Text("漫画账号未登录")
            }
        }, confirmButton = {
            TextButton({
                owner?.let { v.edit().putString(it, tags).apply() }
                member?.let { c.edit().putString(it.name, authors).apply() }
                editing = false
            }) { Text("保存") }
        }, dismissButton = { TextButton({ editing = false }) { Text("取消") } })
}

internal fun String.interests() = split(',', '，', '\n').map(String::trim).filter(String::isNotEmpty).distinct()

private val relativeTime = Regex("""(\d{1,6})\s*(秒|分鐘|分钟|小時|小时|天|日|週|周|個月|个月|月|年)\s*前""")
private val uploadDate = Regex("""\d{4}[-/]\d{2}[-/]\d{2}""")

internal fun uploadMillis(value: String?, now: Long): Long? {
    if (value.isNullOrBlank()) return null
    if (value == "刚刚" || value == "剛剛") return now
    uploadDate.find(value)?.let {
        return runCatching { java.time.LocalDate.parse(it.value.replace('/', '-'))
            .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
    }
    val (number, unit) = relativeTime.find(value)?.destructured ?: return null
    val seconds = when (unit) {
        "秒" -> 1L
        "分鐘", "分钟" -> 60L
        "小時", "小时" -> 3600L
        "天", "日" -> 86400L
        "週", "周" -> 604800L
        "年" -> 31536000L
        else -> 2592000L
    }
    return now - number.toLong() * seconds * 1000
}

internal suspend fun HanimeRepository.updates(owner: String, tags: List<String>, page: Int): HanimeSearchPage? = coroutineScope {
    val limit = Semaphore(2)
    val pages = (listOf("") + tags).map { tag ->
        async { limit.withPermit { optional {
            if (tag.isEmpty()) shelf(owner, VideoShelf.SUBSCRIPTIONS, page)
            else search("", page, true, tag, VideoFilters(mapOf("sort" to setOf("最新上傳"))))
        } } }
    }.awaitAll().filterNotNull()
    val items = pages.flatMap { it.items }.distinctBy { it.videoCode }
    val now = System.currentTimeMillis()
    if (items.isEmpty() && page == 1) null else HanimeSearchPage(
        items.sortedByDescending { uploadMillis(it.uploadTime, now) },
        pages.maxOfOrNull { it.totalPages } ?: page)
}

internal suspend fun comicUpdates(tags: List<String>, authors: List<String>, page: Int): ComicSearchPage? = coroutineScope {
    val limit = Semaphore(2)
    val terms = tags.map { it to SearchMainTag.TAG } + authors.map { it to SearchMainTag.AUTHOR }
    val pages = terms.map { (term, type) ->
        async { limit.withPermit { optional { JmRepository.search(term, page, ComicFilters(field = type)) } } }
    }.awaitAll().filterNotNull()
    // JM omits publication times from search cards. Merge the heads of its latest-first streams.
    val heads = java.util.PriorityQueue<Pair<ComicSummary, Iterator<ComicSummary>>>(
        compareByDescending { it.first.id.toLongOrNull() })
    fun advance(stream: Iterator<ComicSummary>) {
        if (stream.hasNext()) heads.add(stream.next() to stream)
    }
    pages.forEach { advance(it.items.iterator()) }
    val ordered = buildList {
        while (heads.isNotEmpty()) {
            val (item, stream) = heads.remove()
            add(item)
            advance(stream)
        }
    }
    if (ordered.isEmpty() && page == 1) null else ComicSearchPage(
        ordered.distinctBy { it.id }, page, pages.maxOfOrNull { it.totalPages } ?: page)
}
