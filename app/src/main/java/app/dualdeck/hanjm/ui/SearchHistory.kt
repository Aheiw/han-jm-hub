package app.dualdeck.hanjm.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray

internal enum class SearchArea { DISCOVER, VIDEO, COMIC }

internal class SearchHistory(private val store: SharedPreferences) {
    var enabled by mutableStateOf(store.getBoolean("enabled", false))
        private set

    fun setRecording(value: Boolean) {
        store.edit().apply { if (!value) clear() }.putBoolean("enabled", value).apply()
        enabled = value
    }

    fun read(area: SearchArea): List<String> {
        if (!enabled) return emptyList()
        val array = runCatching { JSONArray(store.getString(area.name, "[]")) }.getOrNull() ?: return emptyList()
        return List(array.length()) { array.optString(it) }.filter(String::isNotBlank).distinct()
    }

    fun record(area: SearchArea, text: String) {
        val term = text.trim()
        if (enabled && term.isNotEmpty() && term.length <= 256) {
            write(area, (listOf(term) + read(area)).distinct().take(30))
        }
    }

    fun write(area: SearchArea, entries: List<String>) {
        if (enabled) store.edit().putString(area.name, JSONArray(entries).toString()).apply()
    }
}

@Composable
internal fun rememberSearchHistory(): SearchHistory {
    val context = LocalContext.current.applicationContext
    return remember(context) { SearchHistory(context.getSharedPreferences("search_history", Context.MODE_PRIVATE)) }
}

@Composable
internal fun SearchHistorySetting() {
    val history = rememberSearchHistory()
    var confirm by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("在本机保存搜索历史", Modifier.weight(1f))
        Switch(history.enabled, { if (it) history.setRecording(true) else confirm = true })
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("关闭并清空搜索历史？") },
        text = { Text("发现、视频和漫画的本机搜索记录都会被删除。") },
        confirmButton = { TextButton(onClick = { history.setRecording(false); confirm = false }) { Text("清空并关闭") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } }
    )
}

@Composable
internal fun SearchHistoryButton(history: SearchHistory, area: SearchArea, select: (String) -> Unit) {
    var entries by remember { mutableStateOf<List<String>?>(null) }
    IconButton(onClick = { entries = history.read(area) }) {
        Icon(Icons.Default.History, "搜索历史")
    }
    val current = entries ?: return
    AlertDialog(
        onDismissRequest = { entries = null },
        title = { Text("搜索历史") },
        text = {
            if (current.isEmpty()) Text("暂无搜索记录")
            else LazyColumn {
                items(current, key = { it }) { term ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).clickable { entries = null; select(term) }.padding(vertical = 12.dp)) {
                            Text(term, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = {
                            entries = (current - term).also { history.write(area, it) }
                        }) { Icon(Icons.Default.Close, "删除记录 $term") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { entries = null }) { Text("完成") } },
        dismissButton = {
            if (current.isNotEmpty()) TextButton(onClick = {
                history.write(area, emptyList())
                entries = null
            }) { Text("清空本页历史") }
        }
    )
}
