package app.dualdeck.hanjm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.ExportedChapterFile
import app.dualdeck.hanjm.data.ExportedFileAvailability
import app.dualdeck.hanjm.data.LocalChapter
import app.dualdeck.hanjm.data.OfflineLibrary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ExportedChapterFileRow(
    file: ExportedChapterFile,
    library: OfflineLibrary,
    onOpen: (LocalChapter) -> Unit
) {
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message?.take(240) ?: "文件处理失败"
            } finally {
                busy = false
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (file.cbz) Icons.Default.FolderZip else Icons.Default.PictureAsPdf,
            null, Modifier.padding(start = 8.dp).size(28.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Column(Modifier.weight(1f).clickable(enabled = !busy) {
            perform { onOpen(library.openExportedChapterFile(file.id)) }
        }.padding(8.dp)) {
            Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val status = when (file.availability) {
                ExportedFileAvailability.UNCHECKED -> "尚未检查"
                ExportedFileAvailability.AVAILABLE -> "文件正常 · ${formatFileSize(file.sizeBytes)}"
                ExportedFileAvailability.MISSING -> "文件不存在或已移动"
                ExportedFileAvailability.INACCESSIBLE -> "文件访问权限已失效"
                ExportedFileAvailability.INVALID -> "文件损坏或无法读取"
            }
            Text(
                "已导出 · ${if (file.cbz) "CBZ" else "PDF"} · ${file.pageCount} 页 · $status",
                style = MaterialTheme.typography.bodySmall,
                color = if (file.availability in setOf(ExportedFileAvailability.MISSING,
                        ExportedFileAvailability.INACCESSIBLE, ExportedFileAvailability.INVALID))
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (busy) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
        else Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "导出文件操作") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("在应用内阅读") },
                    leadingIcon = { Icon(Icons.Default.MenuBook, null) }, onClick = {
                        menu = false
                        perform { onOpen(library.openExportedChapterFile(file.id)) }
                    })
                DropdownMenuItem(text = { Text("检查导出文件") },
                    leadingIcon = { Icon(Icons.Default.FactCheck, null) }, onClick = {
                        menu = false
                        perform {
                            val checked = library.verifyExportedChapterFile(file.id)
                            if (checked.availability != ExportedFileAvailability.AVAILABLE) {
                                error = checked.error ?: "文件无法读取"
                            }
                        }
                    })
                DropdownMenuItem(text = { Text("文件信息") },
                    leadingIcon = { Icon(Icons.Default.Info, null) },
                    onClick = { menu = false; action = "info" })
                DropdownMenuItem(text = { Text("仅移除文件记录") },
                    leadingIcon = { Icon(Icons.Default.PlaylistRemove, null) },
                    onClick = { menu = false; action = "remove" })
                DropdownMenuItem(text = { Text("删除导出文件") },
                    leadingIcon = { Icon(Icons.Default.DeleteForever, null) },
                    onClick = { menu = false; action = "delete" })
            }
        }
    }
    if (action == "info") AlertDialog(
        onDismissRequest = { action = null },
        title = { Text("文件信息") },
        text = {
            SelectionContainer {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(file.name)
                    Text("${if (file.cbz) "CBZ" else "PDF"} · ${file.pageCount} 页")
                    Text(file.uri, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { action = null }) { Text("关闭") } }
    )
    if (action == "remove" || action == "delete") AlertDialog(
        onDismissRequest = { action = null },
        title = { Text(if (action == "delete") "删除导出文件？" else "仅移除文件记录？") },
        text = {
            Text(if (action == "delete")
                "将永久删除「${file.name}」。已下载章节和应用内的阅读副本不受影响。"
            else "「${file.name}」仍保留在保存目录。已下载章节和阅读副本不受影响。")
        },
        confirmButton = {
            TextButton(onClick = {
                val delete = action == "delete"
                action = null
                if (delete) perform { library.deleteExportedChapterFile(file.id) }
                else library.removeExportedChapterFileRecord(file.id)
            }) { Text(if (action == "delete") "删除文件" else "仅移除记录") }
        },
        dismissButton = { TextButton(onClick = { action = null }) { Text("取消") } }
    )
    error?.let { message ->
        AlertDialog(onDismissRequest = { error = null }, title = { Text("无法处理文件") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("确定") } })
    }
}
