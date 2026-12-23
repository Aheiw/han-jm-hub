package app.dualdeck.hanjm.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.dualdeck.hanjm.data.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun OfflineScreen(
    modifier: Modifier,
    libraryOverride: OfflineLibrary? = null,
    onReaderModeChange: (Boolean) -> Unit = {},
    back: () -> Unit
) {
    val context = LocalContext.current
    val library = libraryOverride ?: OfflineLibrary.get(context)
    val chapters by library.chapters.collectAsState()
    val groups by library.videoGroups.collectAsState()
    val videoFileSaves by library.videoFileSaves.collectAsState()
    var selectedGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var moving by rememberSaveable { mutableStateOf<String?>(null) }
    var videos by remember { mutableStateOf<List<Download>>(emptyList()) }
    var loadError by remember { mutableStateOf(false) }
    var readingId by rememberSaveable { mutableStateOf<String?>(null) }
    val reading = chapters.firstOrNull { it.id == readingId && it.state == Transfer.COMPLETE }
    var selectingExport by rememberSaveable { mutableStateOf(false) }
    var selectedExportIds by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val selectedExportChapters = chapters.filter { it.id in selectedExportIds }
    var readerControlsVisible by rememberSaveable(readingId) { mutableStateOf(false) }
    val currentOnReaderModeChange by rememberUpdatedState(onReaderModeChange)
    LaunchedEffect(reading?.id) {
        readerControlsVisible = false
        currentOnReaderModeChange(reading != null)
    }
    DisposableEffect(Unit) {
        onDispose { currentOnReaderModeChange(false) }
    }
    val canMergeExport = selectedExportChapters.size >= 2 &&
        runCatching { normalizeChapterExportSelection(selectedExportChapters) }.isSuccess
    var playing by remember { mutableStateOf<Download?>(null) }
    var local by remember { mutableStateOf<Uri?>(null) }
    var delete by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pdfBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun pdfTask(success: String, task: suspend () -> Unit) {
        if (pdfBusy) return
        pdfBusy = true
        scope.launch {
            val message = try {
                task()
                success
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "文件处理失败，请检查文件与可用空间"
            } finally {
                pdfBusy = false
            }
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val importPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri?.scheme == "content") pdfTask("已加入离线书架") {
            val title = withContext(Dispatchers.IO) {
                val name = android.provider.OpenableColumns.DISPLAY_NAME
                context.contentResolver.query(uri, arrayOf(name), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }
            readingId = library.importPdf(uri, title ?: "本地 PDF").id
        }
    }
    var exporting by rememberSaveable { mutableStateOf(false) }
    var cbz by rememberSaveable { mutableStateOf(false) }
    var pages by rememberSaveable { mutableStateOf("") }
    val exportChapters = selectedExportChapters.takeIf { it.isNotEmpty() }
        ?: reading?.let(::listOf).orEmpty()
    val export = exportChapters.takeIf { it.isNotEmpty() }
        ?.let { runCatching { ChapterExport(it, cbz, pages.toIntOrNull() ?: 0) }.getOrNull() }
    val save: (Uri?) -> Unit = { uri ->
        val requested = export
        if (uri?.scheme == "content" && requested != null) pdfTask("已导出 ${requested.parts} 个文件") {
            requested.write(context, library, uri)
        }
        selectedExportIds = emptySet()
    }
    val exportPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf"), save)
    val exportCbz = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.comicbook+zip"), save)
    val exportParts = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree(), save)
    if (exporting && export != null) AlertDialog(onDismissRequest = { exporting = false },
        title = { Text(if (export.chapters.size > 1) "合并导出" else "导出漫画") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!cbz, { cbz = false }, { Text("PDF") })
                    FilterChip(cbz, { cbz = true }, { Text("CBZ") })
                }
                OutlinedTextField(pages, { value -> if (value.length <= 6 && value.all { it in '0'..'9' }) pages = value },
                    singleLine = true, label = { Text("每卷页数") }, placeholder = { Text("不分卷") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    supportingText = {
                        Text("${export.chapters.size} 章，共 ${export.totalPages} 页，导出 ${export.parts} 个文件")
                    })
            }
        }, confirmButton = {
            TextButton({
                exporting = false
                if (selectingExport) selectingExport = false
                when {
                    export.parts > 1 -> exportParts.launch(null)
                    cbz -> exportCbz.launch(export.name())
                    else -> exportPdf.launch(export.name())
                }
            }) { Text(if (export.parts > 1) "选择文件夹" else "导出") }
        }, dismissButton = { TextButton({ exporting = false }) { Text("取消") } })
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri?.scheme == "content") local = uri
    }
    val chapter = reading
    val video = playing
    val viewing = chapter != null || video != null || local != null
    fun close() {
        if (selectingExport) {
            selectingExport = false
            selectedExportIds = emptySet()
            return
        }
        if (!viewing) back()
        readingId = null
        playing = null
        local = null
    }
    BackHandler(enabled = viewing || selectingExport) { close() }
    LaunchedEffect(viewing) {
        while (!viewing) {
            try {
                videos = library.videos()
                loadError = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadError = true
            }
            delay(1500)
        }
    }
    Column(
        modifier.fillMaxSize().then(
            if (chapter != null) Modifier else Modifier.padding(horizontal = 12.dp)
        )
    ) {
        if (chapter == null || readerControlsVisible) Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
            Text(
                if (selectingExport) "${selectedExportChapters.size} 章已选"
                else chapter?.title ?: video?.title() ?: if (viewing) "本地视频" else "下载与离线",
                Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
            if (pdfBusy) {
                CircularProgressIndicator(Modifier.size(24.dp))
            } else if (chapter != null) {
                IconButton(onClick = { exporting = true }) {
                    Icon(Icons.Default.IosShare, "导出漫画")
                }
            } else if (selectingExport) {
                TextButton(onClick = {
                    selectingExport = false
                    selectedExportIds = emptySet()
                }) { Text("取消") }
                TextButton(enabled = canMergeExport, onClick = {
                    cbz = false
                    pages = ""
                    exporting = true
                }) { Text("合并导出") }
            } else if (!viewing) {
                if (chapters.count { it.state == Transfer.COMPLETE } > 1) {
                    IconButton(onClick = {
                        selectedGroup = null
                        selectedExportIds = emptySet()
                        selectingExport = true
                    }) { Icon(Icons.Default.LibraryAddCheck, "选择章节合并导出") }
                }
                IconButton(onClick = { importPdf.launch(arrayOf("application/pdf")) }) {
                    Icon(Icons.Default.PictureAsPdf, "导入 PDF")
                }
                IconButton(onClick = { choose.launch(arrayOf("video/*")) }) {
                    Icon(Icons.Default.VideoFile, "打开本地视频")
                }
            }
        }
        when {
            chapter != null -> OfflineReader(
                library = library,
                chapter = chapter,
                controlsVisible = readerControlsVisible,
                onToggleControls = { readerControlsVisible = !readerControlsVisible }
            )
            video != null || local != null -> {
                val uri = video?.request?.uri ?: checkNotNull(local)
                val player = remember(uri) {
                    ExoPlayer.Builder(context).apply {
                        if (video != null) setMediaSourceFactory(DefaultMediaSourceFactory(library.offlineVideoSource()))
                    }.build()
                }
                val lifecycle = LocalLifecycleOwner.current.lifecycle
                DisposableEffect(player, lifecycle) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_PAUSE &&
                            (context as? app.dualdeck.hanjm.MainActivity)?.floatingPlayer !== player) player.pause()
                    }
                    lifecycle.addObserver(observer)
                    onDispose {
                        lifecycle.removeObserver(observer)
                        player.release()
                    }
                }
                HanimePlayerSurface(player, HanimeVideoSource("", uri.toString(), null, type = video?.request?.mimeType.orEmpty()),
                    video?.request?.id ?: "local-${uri.hashCode()}")
                SpeedSelector(player)
            }
            else -> {
                val names = videos.map { groups[it.request.id].orEmpty() }.distinct().sorted()
                val selected = selectedGroup?.takeIf { it in names }
                if (selectingExport && selectedExportIds.isNotEmpty() && !canMergeExport) {
                    Text(
                        "请选择同一作品中至少两章已下载完成的内容",
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (videos.isNotEmpty() && !selectingExport) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected == null, { selectedGroup = null }, { Text("全部") }) }
                    items(names) { name -> FilterChip(selected == name, { selectedGroup = name },
                        { Text(name.ifEmpty { "未分组" }, Modifier.widthIn(max = 180.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis) }) }
                }
                moving?.let { id ->
                    GroupEditor(groups[id].orEmpty(), names, { moving = null }) { group ->
                        library.moveVideo(id, group)
                        selectedGroup = group
                        moving = null
                    }
                }
                LazyVerticalGrid(GridCells.Adaptive(320.dp), Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!selectingExport) item(span = { GridItemSpan(maxLineSpan) }) {
                    VideoDownloadLocationSetting()
                }
                if (android.os.Build.VERSION.SDK_INT >= 33) item(span = { GridItemSpan(maxLineSpan) }) {
                    val permission = android.Manifest.permission.POST_NOTIFICATIONS
                    var granted by remember {
                        mutableStateOf(context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                    }
                    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
                    if (!granted) TextButton(onClick = { request.launch(permission) }) {
                        Icon(Icons.Default.Notifications, null)
                        Text("开启下载进度通知")
                    }
                }
                if (loadError) item { Text("无法读取视频任务", color = MaterialTheme.colorScheme.error) }
                if (chapters.isEmpty() && videos.isEmpty() && !loadError) item { Text("暂无下载") }
                if (selected == null) items(chapters.sortedBy { it.title }, key = { "c${it.id}" }) { entry ->
                    TransferRow(entry.title, "漫画 · ${entry.count}/${entry.total}", entry.state,
                        open = {
                            if (selectingExport && entry.state == Transfer.COMPLETE) {
                                selectedExportIds = if (entry.id in selectedExportIds) {
                                    selectedExportIds - entry.id
                                } else selectedExportIds + entry.id
                            } else {
                                readingId = entry.id
                            }
                        },
                        change = {
                            if (entry.state == Transfer.ACTIVE || entry.state == Transfer.QUEUED) library.pause(entry)
                            else library.enqueue(entry)
                        },
                        remove = { delete = { library.remove(entry) } },
                        selectable = selectingExport && entry.state == Transfer.COMPLETE,
                        checked = entry.id in selectedExportIds,
                        onSelect = {
                            selectedExportIds = if (entry.id in selectedExportIds) {
                                selectedExportIds - entry.id
                            } else selectedExportIds + entry.id
                        })
                }
                if (!selectingExport) items(videos.filter { selected == null || groups[it.request.id].orEmpty() == selected },
                    key = { "v${it.request.id}" }) { entry ->
                    val state = when (entry.state) {
                        Download.STATE_DOWNLOADING -> Transfer.ACTIVE
                        Download.STATE_COMPLETED -> Transfer.COMPLETE
                        Download.STATE_FAILED -> Transfer.FAILED
                        Download.STATE_STOPPED -> Transfer.PAUSED
                        else -> Transfer.QUEUED
                    }
                    val name = groups[entry.request.id].orEmpty().ifBlank { "视频" }
                    Column {
                        TransferRow(entry.title(), "$name · ${entry.bytesDownloaded / 1024 / 1024} MB", state,
                            open = { playing = entry }, change = { library.changeVideo(entry) },
                            move = { moving = entry.request.id },
                            remove = { delete = { library.removeVideo(entry) } })
                        if (state == Transfer.COMPLETE &&
                            !isSegmentedVideo(entry.request.mimeType, entry.request.uri.toString())
                        ) {
                            VideoFileSaveActions(
                                save = videoFileSaves[entry.request.id],
                                onSave = {
                                    if (!library.saveCompletedVideoToSelectedDirectory(entry)) {
                                        android.widget.Toast.makeText(context,
                                            "请先选择视频保存目录", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onRetry = { library.retryVideoFileSave(entry.request.id) }
                            )
                        }
                    }
                }
                }
            }
        }
    }
    delete?.let { remove ->
        AlertDialog(onDismissRequest = { delete = null }, title = { Text("删除任务及本地文件？") },
            confirmButton = { TextButton(onClick = { remove(); delete = null }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("取消") } })
    }
}

@Composable
internal fun VideoFileSaveActions(save: VideoFileSave?, onSave: () -> Unit, onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val busy = save?.status == VideoFileSaveStatus.SAVING
        if (busy) {
            CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
        }
        Text(
            when (save?.status) {
                null -> "仅保存在应用内"
                VideoFileSaveStatus.WAITING -> "等待保存到目录"
                VideoFileSaveStatus.SAVING -> "正在保存到目录"
                VideoFileSaveStatus.COMPLETE -> "已保存到所选目录"
                VideoFileSaveStatus.FAILED -> "保存失败：${save.failure.orEmpty()}"
            },
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = if (save?.status == VideoFileSaveStatus.FAILED) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (save?.status == VideoFileSaveStatus.FAILED || save?.status == VideoFileSaveStatus.WAITING) {
            IconButton(onClick = onRetry) { Icon(Icons.Default.Refresh, "重试保存视频文件") }
        }
        IconButton(onClick = onSave, enabled = !busy) {
            Icon(Icons.Default.SaveAlt, "另存视频文件")
        }
    }
}

private fun Download.title() = request.data.toString(Charsets.UTF_8).ifBlank { request.id }

@Composable
private fun GroupEditor(current: String, names: List<String>, close: () -> Unit, save: (String) -> Unit) {
    var draft by rememberSaveable(current) { mutableStateOf(current) }
    AlertDialog(onDismissRequest = close, title = { Text("视频分组") }, text = {
        Column {
            OutlinedTextField(draft, { draft = it.take(120) }, singleLine = true,
                label = { Text("组名") }, placeholder = { Text("未分组") })
            LazyColumn(Modifier.heightIn(max = 200.dp)) {
                items(listOf("") + names.filter(String::isNotBlank)) { name ->
                    TextButton(onClick = { draft = name }) { Text(name.ifBlank { "未分组" }) }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { save(draft.trim()) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = close) { Text("取消") } })
}

@Composable
private fun TransferRow(
    title: String, caption: String, state: Transfer, open: () -> Unit, change: () -> Unit, remove: () -> Unit,
    move: (() -> Unit)? = null, selectable: Boolean = false, checked: Boolean = false,
    onSelect: (() -> Unit)? = null
) {
    val status = when (state) {
        Transfer.QUEUED -> "等待中"
        Transfer.ACTIVE -> "下载中"
        Transfer.PAUSED -> "已暂停"
        Transfer.FAILED -> "下载失败"
        Transfer.COMPLETE -> "已完成"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (selectable) Checkbox(checked, { onSelect?.invoke() })
        Column(Modifier.weight(1f).clickable(enabled = state == Transfer.COMPLETE, onClick = open).padding(8.dp)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("$caption · $status", style = MaterialTheme.typography.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!selectable) {
            if (move != null) IconButton(onClick = move) { Icon(Icons.Default.FolderOpen, "调整分组") }
            when (state) {
                Transfer.COMPLETE -> IconButton(onClick = open) { Icon(Icons.Default.PlayArrow, "打开") }
                Transfer.ACTIVE, Transfer.QUEUED -> IconButton(onClick = change) { Icon(Icons.Default.Pause, "暂停") }
                else -> IconButton(onClick = change) { Icon(Icons.Default.Refresh, "继续下载") }
            }
            IconButton(onClick = remove) { Icon(Icons.Default.DeleteOutline, "删除下载") }
        }
    }
}

@Composable
private fun OfflineReader(
    library: OfflineLibrary,
    chapter: LocalChapter,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit
) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("offline_progress", 0)
    val readerSettings = context.getSharedPreferences("reader_settings", 0)
    val view = LocalView.current
    val window = (context as? android.app.Activity)?.window
    var awake by remember(readerSettings) {
        mutableStateOf(readerSettings.getBoolean("awake", false))
    }
    var brightness by remember(readerSettings) {
        mutableFloatStateOf(readerSettings.getFloat("brightness", -1f))
    }
    var showBrightness by rememberSaveable(chapter.id) { mutableStateOf(false) }
    var paged by rememberSaveable(chapter.id) {
        mutableStateOf(readerSettings.getBoolean("paged", false))
    }
    val initial = remember { prefs.getInt(chapter.id, 0).coerceIn(0, chapter.total - 1) }
    val list = rememberLazyListState(initial)
    val pager = rememberPagerState(initialPage = initial) { chapter.total }
    ReaderKeys(paged, chapter.total, pager, list)
    val readerWidth = rememberReaderWidth(paged)
    val index = if (paged) pager.currentPage else list.firstVisibleItemIndex
    LaunchedEffect(index) { prefs.edit().putInt(chapter.id, index).apply() }
    DisposableEffect(view, awake) {
        val previous = view.keepScreenOn
        view.keepScreenOn = previous || awake
        onDispose { view.keepScreenOn = previous }
    }
    DisposableEffect(window, brightness) {
        val previous = window?.attributes?.screenBrightness
        if (window != null && brightness >= 0f) {
            window.attributes = window.attributes.apply { screenBrightness = brightness }
        }
        onDispose {
            if (window != null && previous != null) {
                window.attributes = window.attributes.apply { screenBrightness = previous }
            }
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .pointerInput(controlsVisible) {
                detectTapGestures { onToggleControls() }
            }
    ) {
        if (controlsVisible) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1} / ${chapter.total}", Modifier.weight(1f))
                ReaderWidthButton(readerWidth)
                IconButton(onClick = { showBrightness = !showBrightness }) {
                    Icon(Icons.Default.LightMode, "阅读亮度")
                }
                IconButton(onClick = {
                    awake = !awake
                    readerSettings.edit().putBoolean("awake", awake).apply()
                }) {
                    Icon(
                        Icons.Default.ScreenLockPortrait,
                        if (awake) "关闭常亮" else "保持常亮",
                        tint = if (awake) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = {
                    if (paged) list.requestScrollToItem(index) else pager.requestScrollToPage(index)
                    val nextPaged = !paged
                    paged = nextPaged
                    readerSettings.edit().putBoolean("paged", nextPaged).apply()
                }) { Text(if (paged) "纵向滚动" else "横向翻页") }
            }
            if (showBrightness) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = if (brightness < 0f) 0.5f else brightness,
                        onValueChange = { brightness = it },
                        onValueChangeFinished = {
                            readerSettings.edit().putFloat("brightness", brightness).apply()
                        },
                        valueRange = 0.02f..1f,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        brightness = -1f
                        readerSettings.edit().remove("brightness").apply()
                    }) { Text("跟随系统") }
                }
            }
        }
        if (paged) {
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AsyncImage(library.file(chapter, page), "第 ${page + 1} 页",
                        Modifier.fillMaxSize(readerWidth.fraction), contentScale = ContentScale.Fit)
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                state = list,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                items(chapter.total) { page ->
                    AsyncImage(library.file(chapter, page), "第 ${page + 1} 页",
                        Modifier.fillMaxWidth(readerWidth.fraction).heightIn(min = 120.dp), contentScale = ContentScale.FillWidth)
                }
            }
        }
    }
}
