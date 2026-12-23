/*
 * Reading navigation adapted from JQ-Viewer's ReaderBottomToolbar and
 * HorizontalPageView at 6caecd109aa9c0bfdc47ff4c08a2351015ee376d (MIT).
 */
package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.ChapterSummary
import kotlin.math.roundToInt

internal enum class ReaderTapAction {
    PREVIOUS_PAGE, NEXT_PAGE, TOGGLE_CONTROLS
}

internal fun readerTapAction(paged: Boolean, position: Offset, size: IntSize): ReaderTapAction =
    when {
        !paged || size.width <= 0 -> ReaderTapAction.TOGGLE_CONTROLS
        position.x < size.width * 0.2f -> ReaderTapAction.PREVIOUS_PAGE
        position.x > size.width * 0.8f -> ReaderTapAction.NEXT_PAGE
        else -> ReaderTapAction.TOGGLE_CONTROLS
    }

@Composable
internal fun ReaderPageNavigation(
    pageIndex: Int,
    pageCount: Int,
    onJumpToPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
    autoPlay: ReaderAutoPlayState? = null,
    onOpenThumbnails: (() -> Unit)? = null
) {
    if (pageCount <= 0) return
    val current = pageIndex.coerceIn(0, pageCount - 1) + 1
    var pendingPage by remember(pageCount) { mutableStateOf<Float?>(null) }
    var showPageInput by remember(pageCount) { mutableStateOf(false) }
    var pageInput by remember(current) { mutableStateOf(current.toString()) }
    var showAutoSettings by remember { mutableStateOf(false) }
    val displayed = pendingPage?.roundToInt() ?: current

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (pageCount > 1) {
            Slider(
                value = pendingPage ?: current.toFloat(),
                valueRange = 1f..pageCount.toFloat(),
                steps = (pageCount - 2).coerceIn(0, 1000),
                onValueChange = { pendingPage = it },
                onValueChangeFinished = {
                    pendingPage?.let { onJumpToPage((it.roundToInt() - 1).coerceIn(0, pageCount - 1)) }
                    pendingPage = null
                },
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        contentDescription = "阅读进度"
                        stateDescription = "第 $displayed 页，共 $pageCount 页"
                        setProgress { requested ->
                            if (!requested.isFinite()) return@setProgress false
                            pendingPage = null
                            onJumpToPage((requested.roundToInt() - 1).coerceIn(0, pageCount - 1))
                            true
                        }
                    }
            )
            TextButton(
                onClick = {
                    pageInput = current.toString()
                    showPageInput = true
                },
                modifier = Modifier.semantics { contentDescription = "按页码跳转" }
            ) {
                Text("$displayed / $pageCount", style = MaterialTheme.typography.labelMedium)
            }
        } else {
            Text(
                "1 / 1",
                modifier = if (autoPlay != null || onOpenThumbnails != null) Modifier.weight(1f) else Modifier,
                style = MaterialTheme.typography.labelSmall
            )
        }
        if (onOpenThumbnails != null) {
            ReaderActionIcon(Icons.Default.GridView, "页面预览", onOpenThumbnails)
        }
        if (autoPlay != null) {
            ReaderActionIcon(
                if (autoPlay.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (autoPlay.playing) "停止自动阅读" else "开始自动阅读"
            ) { autoPlay.toggle() }
            ReaderActionIcon(Icons.Default.Tune, "自动阅读设置", { showAutoSettings = true })
        }
    }
    if (showAutoSettings && autoPlay != null) {
        ReaderAutoSettingsDialog(autoPlay, onDismiss = { showAutoSettings = false })
    }

    if (showPageInput) {
        val requested = pageInput.toIntOrNull()?.takeIf { it in 1..pageCount }
        fun submit() {
            if (requested != null) {
                showPageInput = false
                onJumpToPage(requested - 1)
            }
        }
        AlertDialog(
            onDismissRequest = { showPageInput = false },
            title = { Text("跳到第几页") },
            text = {
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { text ->
                        if (text.length <= 9 && text.all { it in '0'..'9' }) pageInput = text
                    },
                    singleLine = true,
                    label = { Text("页码") },
                    supportingText = { Text("1 - $pageCount") },
                    isError = requested == null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    modifier = Modifier.semantics { contentDescription = "跳转页码" }
                )
            },
            confirmButton = {
                TextButton(onClick = ::submit, enabled = requested != null) { Text("跳转") }
            },
            dismissButton = {
                TextButton(onClick = { showPageInput = false }) { Text("取消") }
            }
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ReaderActionIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState()
    ) {
        IconButton(onClick = onClick) { Icon(icon, contentDescription = label) }
    }
}

@Composable
internal fun ReaderChapterNavigation(
    chapters: List<ChapterSummary>,
    currentChapterId: String,
    onSelectChapter: (ChapterSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val current = chapters.indexOfFirst { it.id == currentChapterId }
    if (current < 0) return
    var showChapters by remember(currentChapterId) { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = { chapters.getOrNull(current - 1)?.let(onSelectChapter) },
            enabled = current > 0
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            Text("上一章")
        }
        TextButton(
            onClick = { showChapters = true },
            modifier = Modifier.weight(1f).semantics { contentDescription = "章节目录" }
        ) {
            Text(
                "第 ${current + 1} / ${chapters.size} 章",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(Icons.Default.ExpandLess, contentDescription = null)
        }
        TextButton(
            onClick = { chapters.getOrNull(current + 1)?.let(onSelectChapter) },
            enabled = current < chapters.lastIndex
        ) {
            Text("下一章")
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
        }
    }
    if (showChapters) {
        AlertDialog(
            onDismissRequest = { showChapters = false },
            title = { Text("章节") },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                    itemsIndexed(chapters, key = { _, chapter -> chapter.id }) { index, chapter ->
                        TextButton(
                            onClick = {
                                showChapters = false
                                if (chapter.id != currentChapterId) onSelectChapter(chapter)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    chapter.title.ifBlank { "第 ${chapter.sortOrder} 章" },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "第 ${index + 1} / ${chapters.size} 章",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (chapter.id == currentChapterId) {
                                Icon(Icons.Default.Check, contentDescription = "当前章节")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChapters = false }) { Text("关闭") }
            }
        )
    }
}
