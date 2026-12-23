package app.dualdeck.hanjm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.HanimeKeyframe
import app.dualdeck.hanjm.data.HanimeKeyframeStore
import app.dualdeck.hanjm.data.removeHanimeKeyframe
import app.dualdeck.hanjm.data.upsertHanimeKeyframe
import androidx.compose.ui.platform.LocalContext

internal data class VideoSeekRequest(
    val id: Long,
    val positionMs: Long
)

internal fun formatHanimeKeyframeTime(positionMs: Long): String {
    val totalSeconds = positionMs.coerceAtLeast(0L) / 1_000L
    val seconds = totalSeconds % 60
    val minutes = totalSeconds / 60
    return if (minutes >= 60) {
        "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "$minutes:${seconds.toString().padStart(2, '0')}"
    }
}

internal fun parseHanimeKeyframeTime(value: String): Long? {
    val parts = value.trim().split(':')
    if (parts.size !in 2..3 || parts.any { it.isEmpty() || it.any { char -> !char.isDigit() } }) return null
    if (parts.last().length != 2 || (parts.size == 3 && parts[1].length != 2)) return null
    val numbers = parts.map { it.toLongOrNull() ?: return null }
    val seconds = numbers.last()
    val minutes = numbers[numbers.lastIndex - 1]
    if (seconds !in 0L..59L || (parts.size == 3 && minutes !in 0L..59L)) return null
    val maxSeconds = Long.MAX_VALUE / 1_000L
    val totalSeconds = if (parts.size == 3) {
        val hours = numbers[0]
        val secondsWithinHour = minutes * 60L + seconds
        if (hours > (maxSeconds - secondsWithinHour) / 3_600L) return null
        hours * 3_600L + secondsWithinHour
    } else {
        if (minutes > (maxSeconds - seconds) / 60L) return null
        minutes * 60L + seconds
    }
    return totalSeconds * 1_000L
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun LocalHanimeKeyframes(
    videoCode: String,
    currentPositionMs: Long,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onEntriesChanged: (List<HanimeKeyframe>) -> Unit = {}
) {
    val context = LocalContext.current
    val store = remember(context) { HanimeKeyframeStore(context) }
    var entries by remember(videoCode) { mutableStateOf(store.read(videoCode)) }
    var sheetVisible by rememberSaveable(videoCode) { mutableStateOf(false) }
    var editingPosition by remember { mutableStateOf<Long?>(null) }
    var adding by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Long?>(null) }
    var timeDraft by remember { mutableStateOf("") }
    var promptDraft by remember { mutableStateOf("") }
    var invalidTime by remember { mutableStateOf(false) }

    LaunchedEffect(videoCode, entries) { onEntriesChanged(entries) }

    fun save(updated: List<HanimeKeyframe>) {
        entries = updated
        store.write(videoCode, updated)
    }

    fun openEditor(position: Long?, current: HanimeKeyframe?) {
        editingPosition = current?.positionMs
        adding = position != null
        timeDraft = formatHanimeKeyframeTime(position ?: current?.positionMs ?: 0L)
        promptDraft = current?.prompt.orEmpty()
        invalidTime = false
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = { sheetVisible = true }) {
            Text("关键帧 (${entries.size})")
        }
        Button(
            enabled = !isPlaying && currentPositionMs >= 0L,
            onClick = { openEditor(currentPositionMs, null) }
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Text("添加当前位置", Modifier.padding(start = 6.dp))
        }
    }

    if (sheetVisible) {
        ModalBottomSheet(onDismissRequest = { sheetVisible = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 560.dp)
                    .padding(bottom = 20.dp)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("本地关键帧", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "仅保存在本机，点击条目跳转",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        enabled = !isPlaying,
                        onClick = { openEditor(currentPositionMs, null) }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text("当前", Modifier.padding(start = 4.dp))
                    }
                }
                if (entries.isEmpty()) {
                    Text(
                        "暂无关键帧。暂停视频后可添加当前位置。",
                        Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(Modifier.fillMaxWidth()) {
                        items(entries, key = HanimeKeyframe::positionMs) { entry ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSeek(entry.positionMs)
                                        sheetVisible = false
                                    }
                                    .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "跳转")
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text(formatHanimeKeyframeTime(entry.positionMs))
                                    entry.prompt.takeIf(String::isNotBlank)?.let {
                                        Text(
                                            it,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2
                                        )
                                    }
                                }
                                IconButton(onClick = { openEditor(null, entry) }) {
                                    Icon(Icons.Default.Edit, "编辑关键帧")
                                }
                                IconButton(onClick = { pendingDelete = entry.positionMs }) {
                                    Icon(Icons.Default.DeleteOutline, "删除关键帧")
                                }
                            }
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        }
    }

    if (adding || editingPosition != null) {
        AlertDialog(
            onDismissRequest = {
                adding = false
                editingPosition = null
            },
            title = { Text(if (adding) "添加关键帧" else "编辑关键帧") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = timeDraft,
                        onValueChange = {
                            timeDraft = it.filter { character -> character.isDigit() || character == ':' }.take(12)
                            invalidTime = false
                        },
                        label = { Text("位置 (分:秒)") },
                        isError = invalidTime,
                        supportingText = { if (invalidTime) Text("请输入有效时间，例如 1:23") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = promptDraft,
                        onValueChange = { promptDraft = it.take(500) },
                        label = { Text("提示") },
                        maxLines = 3,
                        shape = RoundedCornerShape(8.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val position = parseHanimeKeyframeTime(timeDraft)
                    if (position == null) {
                        invalidTime = true
                        return@TextButton
                    }
                    save(
                        upsertHanimeKeyframe(
                            entries,
                            editingPosition,
                            HanimeKeyframe(position, promptDraft.trim())
                        )
                    )
                    adding = false
                    editingPosition = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = {
                    adding = false
                    editingPosition = null
                }) { Text("取消") }
            }
        )
    }

    pendingDelete?.let { position ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除关键帧？") },
            text = { Text(formatHanimeKeyframeTime(position)) },
            confirmButton = {
                TextButton(onClick = {
                    save(removeHanimeKeyframe(entries, position))
                    pendingDelete = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }
}
