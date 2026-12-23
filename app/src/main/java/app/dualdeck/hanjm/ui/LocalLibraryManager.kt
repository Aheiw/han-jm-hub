package app.dualdeck.hanjm.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun localHistoryDay(
    timestamp: Long,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault()
): String {
    if (timestamp <= 0L) return "较早记录"
    val day = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
    return when (day) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> day.format(DateTimeFormatter.ISO_LOCAL_DATE)
    }
}

@Composable
internal fun LocalLibraryManager(
    modifier: Modifier = Modifier,
    library: ComicLibraryStore,
    history: Boolean,
    includeVideos: Boolean = true,
    onBack: () -> Unit,
    onVideo: (HanimeVideoItem) -> Unit = {},
    onComic: (ComicLibraryItem) -> Unit,
    onChanged: () -> Unit = {}
) {
    BackHandler(onBack = onBack)
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
            Text(if (history) "本地历史" else "漫画收藏夹", style = MaterialTheme.typography.titleLarge)
        }
        if (history) {
            LocalHistoryManager(library, includeVideos, onVideo, onComic, onChanged)
        } else {
            LocalFavoriteFolders(library, onComic, onChanged)
        }
    }
}

@Composable
private fun LocalFavoriteFolders(
    library: ComicLibraryStore,
    onComic: (ComicLibraryItem) -> Unit,
    onChanged: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var folderId by rememberSaveable { mutableStateOf(DEFAULT_COMIC_FOLDER) }
    val folders = remember(version) { library.folders() }
    val current = folders.find { it.id == folderId } ?: folders.first()
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var name by remember(action) {
        mutableStateOf(if (action == "rename") current.name else if (action == "copyFolder") "${current.name} 副本" else "")
    }
    var exportItems by remember { mutableStateOf(emptyList<ComicLibraryItem>()) }
    val matches = current.items.filter {
        query.isBlank() || it.title.contains(query.trim(), true) || it.albumId.contains(query.trim())
    }
    fun refreshed() { version++; selected = emptySet(); selectionMode = false; onChanged() }
    fun perform(block: () -> Unit) {
        runCatching(block).onSuccess { action = null; refreshed() }
            .onFailure { error = it.message ?: "操作失败" }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                        it.write(favoriteListText(exportItems))
                    }
                }
                android.widget.Toast.makeText(context, "已导出 ${exportItems.size} 条收藏", android.widget.Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "清单导出失败" }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TextButton(onClick = { folderMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Folder, null)
                Text(current.name, Modifier.weight(1f, fill = false).padding(horizontal = 8.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, null)
            }
            DropdownMenu(folderMenu, { folderMenu = false }) {
                folders.forEach { folder ->
                    DropdownMenuItem(
                        text = { Text("${folder.name} · ${folder.items.size}") },
                        onClick = { folderId = folder.id; folderMenu = false; selected = emptySet(); selectionMode = false }
                    )
                }
            }
        }
        IconButton(onClick = { action = "create" }) { Icon(Icons.Default.CreateNewFolder, "新建收藏夹") }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "收藏夹操作") }
            DropdownMenu(menu, { menu = false }) {
                listOf("rename" to "重命名", "copyFolder" to "复制收藏夹", "merge" to "全部合并到此夹",
                    "export" to "导出此夹清单", "deleteFolder" to "删除收藏夹").forEach { (id, label) ->
                    DropdownMenuItem(text = { Text(label) }, enabled = id != "deleteFolder" || current.id != DEFAULT_COMIC_FOLDER,
                        onClick = {
                            menu = false
                            if (id == "export") {
                                exportItems = current.items.toList()
                                export.launch("Hanjm-${current.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")}.txt")
                            } else action = id
                        })
                }
            }
        }
    }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        singleLine = true, placeholder = { Text("搜索当前收藏夹") },
        leadingIcon = { Icon(Icons.Default.Search, null) })
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${matches.size} 本", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        if (selectionMode) {
            TextButton(onClick = { selected = if (matches.all { it.albumId in selected }) emptySet() else matches.map { it.albumId }.toSet() }) {
                Text(if (matches.isNotEmpty() && matches.all { it.albumId in selected }) "全不选" else "全选")
            }
            TextButton(onClick = { selectionMode = false; selected = emptySet() }) { Text("取消") }
        } else IconButton(onClick = { selectionMode = true }) { Icon(Icons.Default.Checklist, "多选收藏") }
    }
    if (selectionMode) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(enabled = selected.isNotEmpty() && folders.size > 1, onClick = { action = "move" }) { Text("移动") }
        TextButton(enabled = selected.isNotEmpty() && folders.size > 1, onClick = { action = "copy" }) { Text("复制") }
        IconButton(enabled = selected.isNotEmpty(), onClick = { action = "remove" }) { Icon(Icons.Default.DeleteOutline, "移除所选收藏") }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (matches.isEmpty()) item { Text("暂无作品", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(matches, key = { it.albumId }) { item ->
            LocalLibraryRow(item.title, "JM${item.albumId}", item.coverUrl,
                selected = if (selectionMode) item.albumId in selected else null,
                onClick = {
                    if (selectionMode) selected = if (item.albumId in selected) selected - item.albumId else selected + item.albumId
                    else onComic(item)
                })
        }
    }
    when (action) {
        "create", "rename", "copyFolder" -> AlertDialog(
            onDismissRequest = { action = null },
            title = { Text(when (action) { "rename" -> "重命名收藏夹"; "copyFolder" -> "复制收藏夹"; else -> "新建收藏夹" }) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("名称") }) },
            confirmButton = {
                TextButton(enabled = name.trim().isNotEmpty() && name.trim().length <= 80, onClick = {
                    perform {
                        when (action) {
                            "rename" -> library.renameFolder(current.id, name)
                            "copyFolder" -> { folderId = library.createFolder(name, current.id) }
                            else -> { folderId = library.createFolder(name) }
                        }
                    }
                }) { Text("保存") }
            }, dismissButton = { TextButton(onClick = { action = null }) { Text("取消") } }
        )
        "move", "copy" -> AlertDialog(
            onDismissRequest = { action = null }, title = { Text(if (action == "move") "移动到" else "复制到") },
            text = {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(folders.filter { it.id != current.id }, key = { it.id }) { target ->
                        TextButton(onClick = { perform { library.transferFavorites(current.id, target.id, selected, action == "move") } },
                            modifier = Modifier.fillMaxWidth()) { Text(target.name) }
                    }
                }
            }, confirmButton = {}, dismissButton = { TextButton(onClick = { action = null }) { Text("取消") } }
        )
        "deleteFolder", "merge", "remove" -> AlertDialog(
            onDismissRequest = { action = null },
            title = { Text(when (action) { "merge" -> "合并收藏夹"; "remove" -> "移除 ${selected.size} 本收藏"; else -> "删除收藏夹" }) },
            text = { Text(when (action) {
                "merge" -> "全部收藏将去重合并到「${current.name}」，其他收藏夹将清空。"
                "remove" -> "只从「${current.name}」移除，其他收藏夹中的副本不受影响。"
                else -> "删除「${current.name}」及其中的收藏，其他收藏夹中的副本不受影响。"
            }) },
            confirmButton = { TextButton(onClick = { perform {
                when (action) {
                    "merge" -> library.mergeFavorites(current.id)
                    "remove" -> library.removeFavorites(current.id, selected)
                    else -> { library.deleteFolder(current.id); folderId = DEFAULT_COMIC_FOLDER }
                }
            } }) { Text("确认") } },
            dismissButton = { TextButton(onClick = { action = null }) { Text("取消") } }
        )
    }
    if (error != null) AlertDialog(onDismissRequest = { error = null }, title = { Text("操作失败") },
        text = { Text(error.orEmpty()) }, confirmButton = { TextButton(onClick = { error = null }) { Text("确定") } })
}

private data class LocalHistoryRow(
    val key: String, val title: String, val cover: String, val timestamp: Long,
    val comic: ComicLibraryItem? = null, val video: HanimeVideoItem? = null
)

@Composable
private fun LocalHistoryManager(
    library: ComicLibraryStore, includeVideos: Boolean,
    onVideo: (HanimeVideoItem) -> Unit, onComic: (ComicLibraryItem) -> Unit,
    onChanged: () -> Unit
) {
    val context = LocalContext.current
    val videoLibrary = remember { VideoLibrary(context) }
    var version by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var collapsed by remember { mutableStateOf(emptySet<String>()) }
    var removal by remember { mutableStateOf<Set<String>?>(null) }
    var clear by remember { mutableStateOf(false) }
    val entries = remember(version, includeVideos) {
        (library.browseHistory().map {
            LocalHistoryRow("c/${it.eventId}", it.item.title, it.item.coverUrl, it.visitedAt, comic = it.item)
        } +
            if (includeVideos) videoLibrary.historyEntries().map {
                LocalHistoryRow("v/${it.item.videoCode}", it.item.title, it.item.coverUrl, it.watchedAt, video = it.item)
            } else emptyList()).sortedByDescending { it.timestamp }
    }
    val matches = entries.filter { query.isBlank() || it.title.contains(query.trim(), true) || it.key.contains(query.trim()) }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        singleLine = true, placeholder = { Text("搜索本地历史") }, leadingIcon = { Icon(Icons.Default.Search, null) })
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${matches.size} 条", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        if (selectionMode) {
            TextButton(onClick = { selected = if (matches.all { it.key in selected }) emptySet() else matches.map { it.key }.toSet() }) {
                Text(if (matches.isNotEmpty() && matches.all { it.key in selected }) "全不选" else "全选")
            }
            IconButton(enabled = selected.isNotEmpty(), onClick = { removal = selected.toSet() }) {
                Icon(Icons.Default.DeleteOutline, "删除所选历史")
            }
            TextButton(onClick = { selectionMode = false; selected = emptySet() }) { Text("取消") }
        } else {
            IconButton(enabled = entries.isNotEmpty(), onClick = { selectionMode = true }) { Icon(Icons.Default.Checklist, "多选历史") }
            IconButton(enabled = entries.isNotEmpty(), onClick = { clear = true }) { Icon(Icons.Default.DeleteSweep, "清空本地历史") }
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (matches.isEmpty()) item { Text("暂无记录", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        matches.groupBy { localHistoryDay(it.timestamp) }.forEach { (day, rows) ->
            item(key = "day/$day") {
                ListItem(headlineContent = { Text("$day · ${rows.size}", style = MaterialTheme.typography.titleSmall) },
                    trailingContent = { Icon(if (day in collapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess, null) },
                    modifier = Modifier.clickable { collapsed = if (day in collapsed) collapsed - day else collapsed + day })
            }
            if (day !in collapsed) items(rows, key = { it.key }) { row ->
                val time = if (row.timestamp > 0L) Instant.ofEpochMilli(row.timestamp).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("HH:mm")) else ""
                val source = if (row.comic != null) "漫画" else "视频"
                LocalLibraryRow(row.title, listOf(source, time).filter(String::isNotBlank).joinToString(" · "), row.cover,
                    selected = if (selectionMode) row.key in selected else null,
                    onClick = {
                        if (selectionMode) selected = if (row.key in selected) selected - row.key else selected + row.key
                        else row.comic?.let(onComic) ?: row.video?.let(onVideo)
                    },
                    onRemove = if (selectionMode) null else ({ removal = setOf(row.key) }))
            }
        }
    }
    if (clear || removal != null) AlertDialog(
        onDismissRequest = { clear = false; removal = null },
        title = { Text(if (clear) "清空本地历史" else "删除 ${removal?.size ?: 0} 条历史") },
        text = { Text("云端记录、收藏、阅读进度和已下载内容不受影响。") },
        confirmButton = {
            TextButton(onClick = {
                if (clear) {
                    library.clearBrowseHistory()
                    if (includeVideos) videoLibrary.clearHistory()
                } else {
                    val keys = removal.orEmpty()
                    library.removeBrowseHistory(keys.filter { it.startsWith("c/") }.map { it.removePrefix("c/") }.toSet())
                    if (includeVideos) videoLibrary.removeHistory(keys.filter { it.startsWith("v/") }.map { it.removePrefix("v/") }.toSet())
                }
                clear = false; removal = null; selected = emptySet(); selectionMode = false; version++; onChanged()
            }) { Text("确认删除") }
        },
        dismissButton = { TextButton(onClick = { clear = false; removal = null }) { Text("取消") } }
    )
}

@Composable
private fun LocalLibraryRow(
    title: String, subtitle: String, cover: String, selected: Boolean?,
    onClick: () -> Unit, onRemove: (() -> Unit)? = null
) {
    ListItem(
        headlineContent = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(subtitle) },
        leadingContent = { AsyncImage(cover, null, Modifier.size(52.dp, 68.dp), contentScale = ContentScale.Crop) },
        trailingContent = {
            if (selected != null) Checkbox(selected, onCheckedChange = { onClick() })
            else if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Default.DeleteOutline, "删除此条历史") }
        },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    )
}
