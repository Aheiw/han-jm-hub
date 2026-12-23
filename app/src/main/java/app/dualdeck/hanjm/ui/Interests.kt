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

internal data class VideoInterestSource(val generation: Int, val owner: String, val tag: String?)
internal data class ComicInterestSource(
    val generation: Int,
    val owner: String,
    val term: String,
    val field: SearchMainTag
)

internal class NewestFirstFeed<T, S>(
    private val id: (T) -> String,
    private val pageSize: Int = 24,
    private val order: Comparator<T>
) {
    private inner class Cursor(val source: S) {
        private var buffer = emptyList<T>()
        private var position = 0
        private var nextPage = 1
        private var totalPages = 1
        var ended = false
            private set

        val head: T? get() = buffer.getOrNull(position)

        suspend fun ensureHead(fetch: suspend (S, Int) -> Pair<List<T>, Int>?) {
            while (position >= buffer.size && !ended) {
                if (nextPage > totalPages) {
                    ended = true
                    return
                }
                val page = nextPage
                val result = fetch(source, page)
                if (result == null) {
                    ended = true
                    return
                }
                nextPage = page + 1
                totalPages = result.second.coerceAtLeast(page)
                buffer = result.first.sortedWith(order)
                position = 0
                if (buffer.isEmpty()) ended = true
            }
        }

        fun advance() {
            position++
        }
    }

    private var sourceKeys: List<S>? = null
    private var cursors = emptyList<Cursor>()
    private val merged = mutableListOf<T>()
    private val emitted = mutableSetOf<String>()

    suspend fun page(
        sources: List<S>,
        page: Int,
        fetch: suspend (S, Int) -> Pair<List<T>, Int>?
    ): Pair<List<T>, Int>? {
        require(page > 0)
        if (sourceKeys != sources) {
            sourceKeys = sources.toList()
            cursors = sources.map(::Cursor)
            merged.clear()
            emitted.clear()
        }

        val targetSize = page * pageSize
        while (merged.size < targetSize) {
            kotlinx.coroutines.coroutineScope {
                cursors.filterNot { it.ended }.map { cursor ->
                    async { cursor.ensureHead(fetch) }
                }.forEach { it.await() }
            }
            val next = cursors.mapNotNull { cursor -> cursor.head?.let { cursor to it } }
                .minWithOrNull { left, right -> order.compare(left.second, right.second) }
                ?: break
            next.first.advance()
            if (emitted.add(id(next.second))) merged += next.second
        }

        if (page == 1 && merged.isEmpty()) return null
        if (merged.size >= targetSize) {
            kotlinx.coroutines.coroutineScope {
                cursors.filterNot { it.ended }.map { cursor ->
                    async { cursor.ensureHead(fetch) }
                }.forEach { it.await() }
            }
        }
        val items = merged.drop((page - 1) * pageSize).take(pageSize)
        val hasMore = cursors.any { it.head != null }
        return items to if (hasMore) page + 1 else page
    }
}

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

