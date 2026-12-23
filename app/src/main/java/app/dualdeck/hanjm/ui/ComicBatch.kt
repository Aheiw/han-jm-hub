/*
 * ID parsing adapted from JQ-Viewer src/utils/batchParse.ts, MIT, (c) 2026 JUKOMU.
 * Kotlin version keeps first occurrence order and limits IDs to 32 digits.
 */
package app.dualdeck.hanjm.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.TimeUnit
import java.text.DateFormat
import java.util.Date

internal fun parseAlbumIds(text: String): List<String> = Regex("[0-9]+").findAll(text)
    .map { it.value }.filter { it.length in 3..32 }.distinct().toList()

// Adapted from JQ-Viewer's SystemPluginHandler.recognizeText. Only send IDs after review.
internal suspend fun recognizeIds(context: Context, uri: Uri): List<String> = withContext(Dispatchers.IO) {
    val image = InputImage.fromFilePath(context, uri)
    val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    try {
        parseAlbumIds(Tasks.await(recognizer.process(image), 30, TimeUnit.SECONDS).text)
    } finally {
        recognizer.close()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComicBatch(
    close: () -> Unit,
    save: (List<ComicLibraryItem>) -> Unit,
    open: (ComicSummary) -> Unit
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val parseHistory = remember(context) {
        BatchParseHistoryStore(context.getSharedPreferences("batch_parse_history", Context.MODE_PRIVATE))
    }
    var input by remember { mutableStateOf("") }
    val ids = remember(input) { parseAlbumIds(input) }
    var loading by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var albums by remember { mutableStateOf<List<ComicDetail>>(emptyList()) }
    var failed by remember { mutableStateOf<List<String>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    val screenshot = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri?.scheme == "content") scope.launch {
            scanning = true
            try {
                val extra = recognizeIds(context, uri).filterNot(ids::contains)
                if (extra.isNotEmpty()) {
                    val merged = (input.trim() + "\n" + extra.joinToString("\n")).trim()
                    if (merged.length <= 16000) {
                        input = merged
                        albums = emptyList()
                        failed = emptyList()
                        message = "已添加 ${extra.size} 个编号，请核对"
                    } else message = "编号过多，请分批识别"
                } else message = "未识别到新编号"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "图片识别失败，请重试"
            } finally {
                scanning = false
            }
        }
    }
    val chapters = albums.flatMap { album ->
        album.chapters.filter { it.id.matches(Regex("[0-9]{1,32}")) }.map {
            val chapterTitle = it.title.ifBlank { "第 ${it.sortOrder} 章" }
            LocalChapter(it.id, "${album.title} · $chapterTitle", albumId = album.id,
                albumTitle = album.title, chapterTitle = chapterTitle, sortOrder = it.sortOrder,
                authors = album.authors, tags = album.tags)
        }
    }.distinctBy { it.id }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().imePadding(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("批量解析", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    ComicBatchHistoryButton(parseHistory, enabled = !loading && !scanning) {
                        input = it
                        albums = emptyList()
                        failed = emptyList()
                        message = ""
                    }
                }
                OutlinedTextField(input, {
                    input = it.take(16000)
                    albums = emptyList()
                    failed = emptyList()
                    message = ""
                }, Modifier.fillMaxWidth().testTag("batch_ids_input"), label = { Text("作品编号或多行文本") },
                    minLines = 2, maxLines = 4, enabled = !loading && !scanning,
                    trailingIcon = {
                        IconButton(enabled = !loading && !scanning,
                            onClick = { screenshot.launch(arrayOf("image/*")) }) {
                            Icon(Icons.Default.DocumentScanner, "识别图片编号")
                        }
                    })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !loading && !scanning && ids.isNotEmpty(), onClick = {
                        focus.clearFocus()
                        val queryIds = ids.toList()
                        parseHistory.record(input)
                        albums = emptyList()
                        failed = emptyList()
                        message = ""
                        loading = true
                        scope.launch {
                            try {
                                for (id in queryIds) {
                                    try {
                                        albums = albums + JmRepository.album(id)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        failed = failed + id
                                    }
                                }
                            } finally {
                                loading = false
                            }
                        }
                    }) { Text(if (loading) "${albums.size + failed.size}/${ids.size}" else "查询 ${ids.size} 项") }
                    TextButton(enabled = !loading && !scanning && albums.isNotEmpty(), onClick = {
                        save(albums.map { ComicLibraryItem(it.id, it.title, it.coverUrl) })
                        message = "已加入本地书架"
                    }) { Text("全部收藏") }
                    TextButton(enabled = !loading && !scanning && chapters.isNotEmpty(),
                        onClick = { confirm = true }) { Text("全部下载") }
                }
                if (loading || scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message)
                if (failed.isNotEmpty()) Text("查询失败 ${failed.joinToString()}", color = MaterialTheme.colorScheme.error)
            }
            items(albums.distinctBy { it.id }, key = { it.id }) { album ->
                val item = ComicSummary(album.id, album.title, album.authors, album.tags, album.coverUrl)
                SearchResultRow(item) { open(item) }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("下载 ${albums.size} 部作品，共 ${chapters.size} 章？") },
        confirmButton = { TextButton(onClick = {
            chapters.forEach(OfflineLibrary.get(context)::enqueue)
            confirm = false
            message = "已加入下载队列"
        }) { Text("下载") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}

@Composable
internal fun ComicBatchHistoryButton(
    history: BatchParseHistoryStore,
    enabled: Boolean,
    select: (String) -> Unit
) {
    var entries by remember { mutableStateOf<List<BatchParseHistoryItem>?>(null) }
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<BatchParseHistoryItem?>(null) }
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    IconButton(enabled = enabled, onClick = {
        query = ""
        entries = history.read()
    }) { Icon(Icons.Default.History, "批量解析历史") }
    val current = entries ?: return
    AlertDialog(
        onDismissRequest = { entries = null },
        title = { Text("解析历史") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (current.isNotEmpty()) OutlinedTextField(query, { query = it },
                    Modifier.fillMaxWidth(), singleLine = true, label = { Text("查找编号或文本") })
                val visible = current.filter { it.text.contains(query, ignoreCase = true) }
                if (visible.isEmpty()) Text(if (current.isEmpty()) "暂无解析记录" else "没有匹配的记录")
                else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                    items(visible, key = { it.id }) { entry ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable {
                                entries = null
                                select(entry.text)
                            }.padding(vertical = 12.dp).testTag("batch_history_${entry.id}")) {
                                Text(entry.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(dateFormat.format(Date(entry.timestamp)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { pendingDelete = entry }) {
                                Icon(Icons.Default.DeleteOutline, "删除解析记录 ${entry.id}")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { entries = null }) { Text("关闭") } },
        dismissButton = {
            if (current.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text("清空记录") }
        }
    )
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("清空所有解析记录？") },
        confirmButton = { TextButton(onClick = {
            history.clear()
            entries = emptyList()
            confirmClear = false
        }) { Text("清空") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } }
    )
    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这条解析记录？") },
            confirmButton = { TextButton(onClick = {
                history.remove(entry.id)
                entries = history.read()
                pendingDelete = null
            }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }
}
