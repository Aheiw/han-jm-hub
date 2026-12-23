package app.dualdeck.hanjm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import app.dualdeck.hanjm.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class QueueEntry(
    val key: String, val title: String, val state: Transfer,
    val createdAt: Long, val progress: Float,
    val chapter: LocalChapter? = null, val video: Download? = null
)

@Composable
internal fun DownloadQueue(
    library: OfflineLibrary,
    chapters: List<LocalChapter>,
    videos: List<Download>,
    fileSaves: Map<String, VideoFileSave>,
    openComic: (LocalChapter) -> Unit,
    openVideo: (Download) -> Unit,
    requestDelete: (() -> Unit) -> Unit,
    extraControls: @Composable () -> Unit
) {
    val context = LocalContext.current
    val assignments by library.videoGroups.collectAsState()
    val catalog by library.videoGroupCatalog.collectAsState()
    val settings = remember { context.getSharedPreferences("download_queue_settings", 0) }
    var filter by rememberSaveable {
        mutableStateOf(runCatching {
            DownloadQueueFilter.valueOf(settings.getString("filter", "ALL")!!)
        }.getOrDefault(DownloadQueueFilter.ALL))
    }
    var sort by rememberSaveable {
        mutableStateOf(runCatching {
            DownloadQueueSort.valueOf(settings.getString("sort", "TIME")!!)
        }.getOrDefault(DownloadQueueSort.TIME))
    }
    var descending by rememberSaveable { mutableStateOf(settings.getBoolean("descending", true)) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var sortMenu by remember { mutableStateOf(false) }
    var groupManager by rememberSaveable { mutableStateOf(false) }
    var moveIds by remember { mutableStateOf<Set<String>?>(null) }
    var collapsedStates by rememberSaveable { mutableStateOf(emptySet<String>()) }
    var showingFiles by rememberSaveable { mutableStateOf(false) }
    var localQuery by rememberSaveable { mutableStateOf("") }
    var localSearching by rememberSaveable { mutableStateOf(false) }
    var localSource by rememberSaveable { mutableStateOf("all") }
    var localFormat by rememberSaveable { mutableStateOf("all") }
    var localFormatMenu by remember { mutableStateOf(false) }
    var localFileError by rememberSaveable { mutableStateOf<String?>(null) }
    val localDocuments by library.localDocuments.collectAsState()
    val exportedFiles by library.exportedChapterFiles.collectAsState()
    val verified = remember { mutableStateMapOf<String, LocalDocumentVerification>() }
    var removeShelf by remember { mutableStateOf<LocalChapter?>(null) }
    var deleteDocument by remember { mutableStateOf<LocalChapter?>(null) }
    val scope = rememberCoroutineScope()
    val entries = buildList {
        chapters.forEach { chapter ->
            add(QueueEntry("c${chapter.id}", chapter.title, chapter.state,
                library.taskCreatedAt("c${chapter.id}"),
                if (chapter.total > 0) chapter.count.toFloat() / chapter.total else 0f,
                chapter = chapter))
        }
        videos.forEach { video ->
            val state = when (video.state) {
                Download.STATE_DOWNLOADING -> Transfer.ACTIVE
                Download.STATE_COMPLETED -> Transfer.COMPLETE
                Download.STATE_FAILED -> Transfer.FAILED
                Download.STATE_STOPPED -> Transfer.PAUSED
                else -> Transfer.QUEUED
            }
            add(QueueEntry("v${video.request.id}",
                video.request.data.decodeToString().ifBlank { video.request.id }, state,
                library.taskCreatedAt("v${video.request.id}").takeIf { it > 0 } ?: video.startTimeMs,
                video.percentDownloaded.takeIf { it >= 0f }?.div(100f) ?: 0f,
                video = video))
        }
    }
    val visible = entries.filter {
        filter.matches(it.state) && (query.isBlank() || it.title.contains(query.trim(), ignoreCase = true))
    }.let { filtered ->
        sortDownloadQueue(filtered, QueueEntry::title, QueueEntry::createdAt,
            QueueEntry::progress, sort, descending)
    }
    val selectedEntries = entries.filter { it.key in selected }
    val visibleDocuments = localDocuments.filter {
        localSource != "exported" &&
            (localQuery.isBlank() || it.title.contains(localQuery.trim(), true)) &&
            (localFormat == "all" || (localFormat == "pdf") == it.id.startsWith("pdf-"))
    }
    val visibleExports = exportedFiles.filter {
        localSource != "imported" &&
            (localQuery.isBlank() || it.name.contains(localQuery.trim(), true)) &&
            (localFormat == "all" || (localFormat == "cbz") == it.cbz)
    }
    fun choose(key: String) {
        selected = if (key in selected) selected - key else selected + key
    }
    fun pause(entry: QueueEntry) {
        entry.chapter?.let(library::pause)
        entry.video?.let(library::pauseVideo)
    }
    fun resume(entry: QueueEntry) {
        entry.chapter?.let(library::enqueue)
        entry.video?.let(library::resumeVideo)
    }
    fun remove(entry: QueueEntry) {
        entry.chapter?.let(library::remove)
        entry.video?.let(library::removeVideo)
    }
    suspend fun restoreLocalDocument(item: LocalChapter): Boolean {
        val restored = library.restoreLocalDocumentToShelf(item)
        if (restored) {
            localFileError = null
            verified[item.id] = library.verifyLocalDocument(item)
        } else {
            localFileError = "文件缺失或损坏，无法打开；请检查文件完整性。"
        }
        return restored
    }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = if (showingFiles) 1 else 0) {
            Tab(selected = !showingFiles, onClick = { showingFiles = false }, text = { Text("下载任务") })
            Tab(selected = showingFiles, onClick = { showingFiles = true },
                text = { Text("本地文件 ${localDocuments.size + exportedFiles.size}") })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${if (showingFiles) visibleDocuments.size + visibleExports.size else visible.size} 项", Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge)
            if (!showingFiles) {
                IconButton(onClick = { searching = !searching }) {
                    Icon(Icons.Default.Search, "搜索下载")
                }
                IconButton(onClick = { descending = !descending
                    settings.edit().putBoolean("descending", descending).apply() }) {
                    Icon(if (descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                        if (descending) "切换升序" else "切换降序")
                }
                Column {
                    IconButton(onClick = { sortMenu = true }) { Icon(Icons.Default.Sort, "下载排序") }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        DownloadQueueSort.entries.forEach { value ->
                            DropdownMenuItem(text = { Text(value.title) }, onClick = {
                                sort = value
                                settings.edit().putString("sort", value.name).apply()
                                sortMenu = false
                            }, trailingIcon = {
                                if (sort == value) Icon(Icons.Default.Check, null)
                            })
                        }
                    }
                }
                IconButton(onClick = { groupManager = true }) {
                    Icon(Icons.Default.CreateNewFolder, "管理视频分组")
                }
                IconButton(onClick = {
                    selecting = !selecting
                    selected = emptySet()
                }) { Icon(if (selecting) Icons.Default.Close else Icons.Default.Checklist,
                    if (selecting) "退出下载多选" else "多选下载任务") }
            } else {
                IconButton(onClick = { localSearching = !localSearching }) {
                    Icon(Icons.Default.Search, "搜索本地文件")
                }
                Column {
                    IconButton(onClick = { localFormatMenu = true }) {
                        Icon(Icons.Default.FilterList, "筛选文件格式")
                    }
                    DropdownMenu(localFormatMenu, { localFormatMenu = false }) {
                        listOf("all" to "全部格式", "pdf" to "PDF", "cbz" to "CBZ/ZIP")
                            .forEach { (value, label) ->
                                DropdownMenuItem(text = { Text(label) }, onClick = {
                                    localFormat = value
                                    localFormatMenu = false
                                }, trailingIcon = {
                                    if (localFormat == value) Icon(Icons.Default.Check, null)
                                })
                            }
                    }
                }
                IconButton(onClick = { scope.launch {
                    try {
                        visibleDocuments.forEach { item ->
                            verified[item.id] = library.verifyLocalDocument(item)
                        }
                        visibleExports.forEach { item -> library.verifyExportedChapterFile(item.id) }
                        localFileError = null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        localFileError = "部分文件检查失败，请检查保存位置和文件访问权限。"
                    }
                } }) {
                    Icon(Icons.Default.FactCheck, "检查本地漫画文件")
                }
            }
        }
        if (showingFiles && localSearching) OutlinedTextField(
            localQuery, { localQuery = it }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("搜索本地文件") },
            trailingIcon = {
                if (localQuery.isNotEmpty()) IconButton(onClick = { localQuery = "" }) {
                    Icon(Icons.Default.Close, "清空本地文件搜索")
                }
            }
        )
        if (showingFiles) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("all" to "全部文件", "exported" to "已导出", "imported" to "阅读副本")) { (value, label) ->
                FilterChip(localSource == value, { localSource = value }, { Text(label) })
            }
        }
        if (!showingFiles && searching) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("搜索下载") },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Default.Close, "清空下载搜索")
                }
            })
        if (!showingFiles) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(DownloadQueueFilter.entries) { value ->
                FilterChip(filter == value, {
                    filter = value
                    settings.edit().putString("filter", value.name).apply()
                }, { Text("${value.title} ${entries.count { value.matches(it.state) }}") })
            }
        }
        if (!showingFiles && selecting) {
            LazyRow(verticalAlignment = Alignment.CenterVertically) {
                item { Text("${selectedEntries.size} 已选", style = MaterialTheme.typography.labelLarge) }
                item { IconButton(onClick = {
                    val keys = visible.map { it.key }.toSet()
                    selected = if (keys.isNotEmpty() && selected.containsAll(keys)) selected - keys
                        else selected + keys
                }) { Icon(Icons.Default.SelectAll, "全选当前下载") } }
                item { IconButton(onClick = {
                    selectedEntries.filter { it.state == Transfer.ACTIVE || it.state == Transfer.QUEUED }
                        .forEach(::pause)
                }, enabled = selectedEntries.any { it.state == Transfer.ACTIVE || it.state == Transfer.QUEUED }) {
                    Icon(Icons.Default.Pause, "暂停所选下载")
                } }
                item { IconButton(onClick = {
                    selectedEntries.filter { it.state == Transfer.PAUSED || it.state == Transfer.FAILED }
                        .forEach(::resume)
                }, enabled = selectedEntries.any { it.state == Transfer.PAUSED || it.state == Transfer.FAILED }) {
                    Icon(Icons.Default.PlayArrow, "继续所选下载")
                } }
                item { IconButton(onClick = {
                    moveIds = selectedEntries.mapNotNull { it.video?.request?.id }.toSet()
                }, enabled = selectedEntries.any { it.video != null }) {
                    Icon(Icons.Default.FolderOpen, "移动所选视频")
                } }
                item { IconButton(onClick = {
                    val snapshot = selectedEntries.toList()
                    requestDelete { snapshot.forEach(::remove); selected = emptySet() }
                }, enabled = selectedEntries.isNotEmpty()) {
                    Icon(Icons.Default.DeleteOutline, "删除所选下载")
                } }
            }
        }
        if (showingFiles) {
            val shelfIds = chapters.mapTo(mutableSetOf()) { it.id }
            LazyColumn(Modifier.weight(1f)) {
                localFileError?.let { message ->
                    item(key = "local-file-error") {
                        Text(message, Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (visibleDocuments.isEmpty() && visibleExports.isEmpty()) item {
                    Text(if (localDocuments.isEmpty() && exportedFiles.isEmpty()) "暂无本地文件"
                        else "没有匹配的文件", Modifier.padding(vertical = 24.dp))
                }
                items(visibleExports, key = { "exported-${it.id}" }) { item ->
                    ExportedChapterFileRow(item, library, onOpen = openComic)
                }
                items(visibleDocuments.sortedBy { it.title }, key = { "local-${it.id}" }) { item ->
                    val check = verified[item.id]
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable {
                            scope.launch {
                                val restored = item.id in shelfIds ||
                                    restoreLocalDocument(item)
                                if (restored) {
                                    localFileError = null
                                    openComic(item)
                                }
                            }
                        }.padding(8.dp)) {
                            Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val status = check?.let {
                                if (it.valid) "文件正常 · ${formatFileSize(it.sizeBytes)}"
                                else "缺 ${it.missingPages} 页，损坏 ${it.invalidPages} 页"
                            } ?: "尚未检查"
                            Text("${item.total} 页 · $status", style = MaterialTheme.typography.bodySmall,
                                color = if (check?.valid == false) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (item.id !in shelfIds) IconButton(onClick = { scope.launch {
                            restoreLocalDocument(item)
                        } }) { Icon(Icons.Default.LibraryAdd, "恢复到离线书架") }
                        else IconButton(onClick = { removeShelf = item }) {
                            Icon(Icons.Default.BookmarkRemove, "仅从离线书架移除")
                        }
                        IconButton(onClick = { scope.launch {
                            verified[item.id] = library.verifyLocalDocument(item)
                        } }) { Icon(Icons.Default.FactCheck, "检查文件完整性") }
                        IconButton(onClick = { deleteDocument = item }) {
                            Icon(Icons.Default.DeleteForever, "删除本地文件")
                        }
                    }
                }
            }
        } else LazyVerticalGrid(
            GridCells.Adaptive(320.dp), Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { extraControls() }
            if (visible.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(if (entries.isEmpty()) "暂无下载" else "没有匹配的下载",
                    Modifier.padding(vertical = 24.dp))
            }
            listOf(Transfer.ACTIVE, Transfer.QUEUED, Transfer.PAUSED, Transfer.FAILED, Transfer.COMPLETE)
                .forEach { state ->
                    val statusEntries = visible.filter { it.state == state }
                    if (statusEntries.isNotEmpty()) {
                        item(key = "status-${state.name}", span = { GridItemSpan(maxLineSpan) }) {
                            Row(Modifier.fillMaxWidth().clickable {
                                collapsedStates = if (state.name in collapsedStates) collapsedStates - state.name
                                    else collapsedStates + state.name
                            }, verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (state.name in collapsedStates) Icons.Default.ChevronRight
                                    else Icons.Default.ExpandMore, null)
                                Text("${transferLabel(state)} ${statusEntries.size}",
                                    style = MaterialTheme.typography.titleSmall)
                            }
                        }
                        if (state.name !in collapsedStates) {
                            val byGroup = statusEntries.groupBy { entry ->
                                if (state == Transfer.COMPLETE && entry.video != null)
                                    assignments[entry.video.request.id].orEmpty() else null
                            }
                            byGroup.forEach { (name, groupEntries) ->
                                val group = catalog.firstOrNull { it.name == name }
                                if (name != null) item(key = "group-$state-$name",
                                    span = { GridItemSpan(maxLineSpan) }) {
                                    Row(Modifier.fillMaxWidth().then(
                                        if (name.isNotEmpty()) Modifier.clickable { library.toggleVideoGroup(name) }
                                        else Modifier
                                    ), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(if (group?.collapsed == true) Icons.Default.ChevronRight
                                            else Icons.Default.ExpandMore, null)
                                        Text("${name.ifBlank { "未分组视频" }} ${groupEntries.size}",
                                            style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                                if (group?.collapsed != true) items(groupEntries, key = { it.key }) { entry ->
                                    Column {
                                        TransferRow(
                                            entry.title,
                                            entry.chapter?.let { "漫画 · ${it.count}/${it.total}" }
                                                ?: "视频 · ${(entry.video?.bytesDownloaded ?: 0) / 1024 / 1024} MB",
                                            entry.state,
                                            open = {
                                                entry.chapter?.let(openComic)
                                                entry.video?.let(openVideo)
                                            },
                                            change = {
                                                if (entry.state == Transfer.ACTIVE || entry.state == Transfer.QUEUED)
                                                    pause(entry) else resume(entry)
                                            },
                                            remove = { requestDelete { remove(entry) } },
                                            move = entry.video?.let { video ->
                                                { moveIds = setOf(video.request.id) }
                                            },
                                            selectable = selecting,
                                            checked = entry.key in selected,
                                            onSelect = { choose(entry.key) }
                                        )
                                        val video = entry.video
                                        if (!selecting && video != null && state == Transfer.COMPLETE &&
                                            !isSegmentedVideo(video.request.mimeType, video.request.uri.toString())
                                        ) VideoFileSaveActions(
                                            fileSaves[video.request.id],
                                            onSave = {
                                                if (!library.saveCompletedVideoToSelectedDirectory(video)) {
                                                    android.widget.Toast.makeText(context,
                                                        "请先选择视频保存目录", android.widget.Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            onRetry = { library.retryVideoFileSave(video.request.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
        }
    }
    if (groupManager) VideoGroupManager(library) { groupManager = false }
    moveIds?.let { ids ->
        GroupEditor("", catalog.map { it.name }, { moveIds = null }) { name ->
            ids.forEach { library.moveVideo(it, name) }
            moveIds = null
        }
    }
    removeShelf?.let { item ->
        AlertDialog(onDismissRequest = { removeShelf = null },
            title = { Text("从书架移除？") },
            text = { Text("漫画文件会保留在本地文件列表中，不会删除。") },
            confirmButton = { TextButton(onClick = {
                library.removeLocalDocumentFromShelf(item)
                removeShelf = null
            }) { Text("移除书架记录") } },
            dismissButton = { TextButton(onClick = { removeShelf = null }) { Text("取消") } })
    }
    deleteDocument?.let { item ->
        AlertDialog(onDismissRequest = { deleteDocument = null },
            title = { Text("删除本地漫画？") },
            text = { Text("将永久删除 ${item.total} 页文件及书架记录。") },
            confirmButton = { TextButton(onClick = {
                library.deleteLocalDocument(item)
                verified.remove(item.id)
                deleteDocument = null
            }) { Text("删除文件") } },
            dismissButton = { TextButton(onClick = { deleteDocument = null }) { Text("取消") } })
    }
}

private fun transferLabel(state: Transfer): String = when (state) {
    Transfer.QUEUED -> "等待中"
    Transfer.ACTIVE -> "下载中"
    Transfer.PAUSED -> "已暂停"
    Transfer.FAILED -> "下载失败"
    Transfer.COMPLETE -> "已完成"
}

internal fun formatFileSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    else -> "${(bytes / 1024).coerceAtLeast(1)} KB"
}

@Composable
private fun VideoGroupManager(library: OfflineLibrary, close: () -> Unit) {
    val groups by library.videoGroupCatalog.collectAsState()
    var creating by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf<VideoDownloadGroup?>(null) }
    var failure by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<VideoDownloadGroup?>(null) }
    AlertDialog(onDismissRequest = close, title = { Text("视频分组") }, text = {
        Column {
            OutlinedTextField(creating, { creating = it.take(120); failure = false },
                Modifier.fillMaxWidth(), singleLine = true, label = { Text("新分组名称") },
                isError = failure, trailingIcon = {
                    IconButton(onClick = {
                        failure = !library.createVideoGroup(creating)
                        if (!failure) creating = ""
                    }, enabled = creating.isNotBlank()) { Icon(Icons.Default.Add, "创建视频分组") }
                })
            if (failure) Text("名称无效或已存在", color = MaterialTheme.colorScheme.error)
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(groups, key = { it.name }) { group ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(group.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { library.toggleVideoGroup(group.name) }) {
                            Icon(if (group.collapsed) Icons.Default.UnfoldMore else Icons.Default.UnfoldLess,
                                if (group.collapsed) "展开视频分组" else "折叠视频分组")
                        }
                        IconButton(onClick = { renaming = group }) {
                            Icon(Icons.Default.Edit, "重命名视频分组")
                        }
                        IconButton(onClick = { deleting = group }) {
                            Icon(Icons.Default.DeleteOutline, "删除视频分组")
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("完成") } })
    renaming?.let { group ->
        var draft by rememberSaveable(group.name) { mutableStateOf(group.name) }
        var invalid by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("重命名分组") },
            text = { OutlinedTextField(draft, { draft = it.take(120); invalid = false },
                singleLine = true, isError = invalid, label = { Text("分组名称") }) },
            confirmButton = { TextButton(onClick = {
                if (library.renameVideoGroup(group.name, draft)) renaming = null else invalid = true
            }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("取消") } })
    }
    deleting?.let { group ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text("删除分组？") }, text = { Text("视频会移至未分组，不会删除文件。") },
            confirmButton = { TextButton(onClick = {
                library.deleteVideoGroup(group.name)
                deleting = null
            }) { Text("删除分组") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
}
