package app.dualdeck.hanjm.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.dualdeck.hanjm.data.*
import io.github.jukomu.jmcomic.api.enums.*
import kotlinx.coroutines.*
import org.json.JSONObject

internal data class SiteFilter(
    val tags: Set<String> = emptySet(), val any: Boolean = false,
    val category: String = "", val sort: String = "", val date: String = ""
) : java.io.Serializable {
    val count get() = tags.size + listOf(category, sort, date).count(String::isNotEmpty)
    fun matches(values: List<String>): Boolean {
        fun contains(tag: String) = values.any { it.equals(tag, ignoreCase = true) }
        return tags.isEmpty() || if (any) tags.any(::contains) else tags.all(::contains)
    }
    fun video() = VideoFilters(buildMap {
        if (category.isNotEmpty()) put("genre", setOf(category))
        if (sort.isNotEmpty()) put("sort", setOf(sort))
        if (date.isNotEmpty()) put("date", setOf(date))
    })
    fun comic() = ComicFilters(
        category = if (category.isEmpty()) Category.ALL else Category.valueOf(category),
        order = if (sort.isEmpty()) OrderBy.LATEST else OrderBy.valueOf(sort),
        time = if (date.isEmpty()) TimeOption.ALL else TimeOption.valueOf(date)
    )
}

internal data class DiscoveryQuery(
    val video: String = "", val comic: String = "", val mode: Int = 0,
    val left: SiteFilter = SiteFilter(), val right: SiteFilter = SiteFilter()
) : java.io.Serializable

@Composable
internal fun DiscoveryControls(
    query: DiscoveryQuery, videoTags: List<String>, comicTags: List<String>, live: Boolean,
    submit: (DiscoveryQuery) -> Unit
) {
    val focus = LocalFocusManager.current
    val history = rememberSearchHistory()
    var mode by rememberSaveable { mutableIntStateOf(query.mode) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var video by rememberSaveable { mutableStateOf(query.video) }
    var comic by rememberSaveable { mutableStateOf(query.comic) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    val count = (if (query.mode == 3) 0 else query.left.count) + (if (query.mode == 2) 0 else query.right.count)
    val search: () -> Unit = {
        focus.clearFocus()
        expanded = false
        if (mode == 0) history.record(SearchArea.DISCOVER, video)
        else {
            if (mode != 3) history.record(SearchArea.VIDEO, video)
            if (mode != 2) history.record(SearchArea.COMIC, comic)
        }
        submit(query.copy(video = video.trim(), comic = (if (mode == 0) video else comic).trim(), mode = mode))
    }
    val comicField: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedTextField(comic, { comic = it }, modifier.testTag("query-comic"),
            singleLine = true, placeholder = { Text("漫画关键词") },
            leadingIcon = { Text("漫画", color = MaterialTheme.colorScheme.secondary) },
            trailingIcon = {
                if (comic.isNotEmpty()) IconButton({ comic = "" }) { Icon(Icons.Default.Close, "清除漫画关键词") }
                else if (history.enabled) SearchHistoryButton(history, SearchArea.COMIC) { comic = it }
            }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }))
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
    val wide = maxWidth >= 600.dp
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(if (mode == 3) comic else video, { if (mode == 3) comic = it else video = it },
                singleLine = true, modifier = Modifier.weight(1f).testTag("query-main"),
                placeholder = { Text(if (mode == 0) "搜索视频和漫画" else "关键词", maxLines = 1) },
                leadingIcon = {
                    Row(Modifier.clickable { expanded = !expanded }
                        .semantics { contentDescription = "搜索模式" }.padding(start = 10.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(listOf("同搜", "视频", "仅视频", "仅漫画")[mode], color = MaterialTheme.colorScheme.primary)
                        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(18.dp))
                    }
                },
                trailingIcon = {
                    if ((if (mode == 3) comic else video).isNotEmpty()) IconButton({
                        if (mode == 3) comic = "" else video = ""
                    }) { Icon(Icons.Default.Close, "清除关键词") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }))
            if (mode == 1 && wide) comicField(Modifier.weight(1f).padding(start = 8.dp))
            IconButton(search) { Icon(Icons.Default.Search, "搜索") }
            IconButton({ focus.clearFocus(); filtering = true }, Modifier.testTag("filters:$count")) {
                BadgedBox(badge = { if (count > 0) Badge { Text("$count") } }) {
                    Icon(Icons.Default.Tune, "筛选")
                }
            }
        }
        if (expanded) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("同搜", "分别搜", "视频", "漫画").forEachIndexed { index, title ->
                    FilterChip(mode == index, {
                        mode = index
                    }, { Text(title) }, Modifier.testTag("search-mode-$index"))
                }
                if (history.enabled) SearchHistoryButton(history, when(mode) {
                    0 -> SearchArea.DISCOVER
                    3 -> SearchArea.COMIC
                    else -> SearchArea.VIDEO
                }) { if (mode == 3) comic = it else video = it }
            }
        }
        if (mode == 1 && !wide) comicField(Modifier.fillMaxWidth().padding(top = 5.dp))
    }
    }
    if (filtering) BoxWithConstraints {
        DiscoveryPanel(maxWidth >= 600.dp, query, videoTags, comicTags, live, { filtering = false }) {
            filtering = false
            submit(it)
        }
    }
}

private val tagGroups = mapOf("video_attributes" to "属性", "character_relationships" to "关系",
    "characteristics" to "特征", "appearance_and_figure" to "外形", "story_location" to "场景",
    "story_plot" to "剧情", "sex_positions" to "姿势")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiscoveryPanel(
    wide: Boolean, initial: DiscoveryQuery, videos: List<String>, comics: List<String>,
    live: Boolean, close: () -> Unit, apply: (DiscoveryQuery) -> Unit
) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    var video by rememberSaveable { mutableStateOf(initial.mode != 3) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var search by rememberSaveable(video, tab) { mutableStateOf("") }
    var group by rememberSaveable(video, tab) { mutableStateOf("") }
    val assets = LocalContext.current.assets
    val options = remember(assets) { FilterGroup.entries.associateWith { it.options(assets) } }
    val groups = remember(assets) {
        val obj = JSONObject(assets.open("search_options/tags.json").bufferedReader().use { it.readText() })
        tagGroups.keys.associateWith { name ->
            val array = obj.getJSONArray(name)
            List(array.length()) { array.getJSONObject(it).optString("search_key") }.toSet()
        }
    }
    var hot by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(video) {
        if (!video && live && hot == null) hot = try { JmRepository.hotTags() }
            catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }
    val current = if (video) draft.left else draft.right
    fun change(value: SiteFilter) { draft = if (video) draft.copy(left = value) else draft.copy(right = value) }
    val values = when {
        tab == 0 && video -> (videos.associateWith { it } + options.getValue(FilterGroup.TAGS))
            .filterKeys { group.isEmpty() || it in groups.getValue(group) || search.isNotBlank() }
        tab == 0 -> (comics + hot.orEmpty()).associateWith { it }
        video -> options.getValue(listOf(FilterGroup.TAGS, FilterGroup.GENRE, FilterGroup.SORT, FilterGroup.DATE)[tab])
        tab == 1 -> Category.entries.filter { it != Category.ALL }.associate { it.name to it.description }
        tab == 2 -> mapOf("LATEST" to "最新", "MOST_VIEWED" to "最多浏览", "MOST_IMAGES" to "最多图片", "MOST_LIKED" to "最多喜欢")
        else -> mapOf("TODAY" to "今天", "WEEK" to "本周", "MONTH" to "本月")
    }
    val prefix = if (video) "hanime-tag" else "jmcomic-tag"
    val panel: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf(true, false).forEach { v ->
                    TextButton({ video = v }, Modifier.testTag(if (v) "filter-video" else "filter-comic"), enabled = v != video) {
                        Text(if (v) "视频 ${draft.left.count}" else "漫画 ${draft.right.count}")
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton({ change(SiteFilter()); search = "" }, Modifier.testTag("$prefix:all")) { Text("清空") }
                Button({ apply(draft) }, Modifier.testTag("apply-feed")) { Text("应用") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("标签", "分类", "排序", "时间").forEachIndexed { i, name ->
                    FilterChip(i == tab, { tab = i }, { Text(name) })
                }
            }
            if (tab == 0) {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().testTag("find-tag"),
                    singleLine = true, placeholder = { Text("搜索或添加标签") },
                    trailingIcon = { if (search.isNotBlank()) IconButton({ search = "" }) { Icon(Icons.Default.Close, "清除输入") } })
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ change(current.copy(any = !current.any)) }) { Text(if (current.any) "任意匹配" else "全部匹配") }
                    current.tags.forEach { tag ->
                        InputChip(true, { change(current.copy(tags = current.tags - tag)) }, { Text(tag) },
                            trailingIcon = { Icon(Icons.Default.Close, "移除", Modifier.size(14.dp)) })
                    }
                }
            }
            val term = search.trim()
            val visible = values.filter { it.key.contains(term, true) || it.value.contains(term, true) }.toMutableMap()
            if (term.isNotEmpty() && term !in visible.values) visible.putIfAbsent(term, term)
            key(video, tab, group, term) {
                LazyVerticalGrid(GridCells.Adaptive(102.dp), Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (video && tab == 0 && term.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            (mapOf("" to "全部") + tagGroups).forEach { (id, label) ->
                                TextButton({ group = id }, enabled = group != id) { Text(label) }
                            }
                        }
                    }
                    items(visible.keys.toList(), key = { it }) { id ->
                        val active = when (tab) {
                            0 -> id in current.tags
                            1 -> id == current.category
                            2 -> id == current.sort
                            else -> id == current.date
                        }
                        FilterChip(active, {
                            val next = if (active) "" else id
                            change(when (tab) {
                                0 -> current.copy(tags = if (active) current.tags - id else current.tags + id)
                                1 -> current.copy(category = next)
                                2 -> current.copy(sort = next)
                                else -> current.copy(date = next)
                            })
                        }, { Text(visible.getValue(id)) }, Modifier.testTag("$prefix:$id"))
                    }
                }
            }
        }
    }
    if (wide) Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            IconButton(close, Modifier.align(Alignment.TopStart)) { Icon(Icons.Default.Close, "关闭筛选", tint = androidx.compose.ui.graphics.Color.White) }
            Surface(Modifier.align(Alignment.CenterEnd).width(424.dp).fillMaxHeight()) { panel() }
        }
    } else ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(true)) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(.88f)) { panel() }
    }
}
