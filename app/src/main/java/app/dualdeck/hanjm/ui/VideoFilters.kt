/*
 * Adapted from Han1meViewer's SearchViewModel.kt and SearchOption.kt.
 * Copyright (c) 2021 Yenaly Liew. Apache-2.0. Uses Android JSON and Compose state.
 */
package app.dualdeck.hanjm.ui

import android.content.res.AssetManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.VideoFilters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class FilterGroup(val title: String, val asset: String, val parameter: String, val multi: Boolean = false) {
    GENRE("分类", "genre", "genre"), SORT("排序", "sort_option", "sort"),
    DURATION("时长", "duration", "duration"), DATE("发布时间", "release_date", "date"),
    TAGS("标签", "tags", "tags[]", true), BRANDS("品牌", "brands", "brands[]", true);

    fun options(assets: AssetManager): Map<String, String> {
        val text = assets.open("search_options/$asset.json").bufferedReader().use { it.readText() }
        val groups = if (this == TAGS) {
            val obj = JSONObject(text)
            obj.keys().asSequence().map { obj.getJSONArray(it) }.toList()
        } else listOf(JSONArray(text))
        return buildMap {
            groups.forEach { group ->
                repeat(group.length()) { i ->
                    val entry = group.getJSONObject(i)
                    if (!entry.isNull("search_key")) {
                        val key = entry.getString("search_key")
                        val label = entry.optJSONObject("lang")?.optString("zh-rCN") ?: entry.optString("name")
                        if (key.isNotBlank() && key != "全部") put(key, label.ifBlank { key })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoFilterSheet(initial: VideoFilters, close: () -> Unit, apply: (VideoFilters) -> Unit) {
    val assets = LocalContext.current.assets
    var draft by rememberSaveable { mutableStateOf(initial) }
    var group by rememberSaveable { mutableStateOf(FilterGroup.GENRE) }
    var search by rememberSaveable(group) { mutableStateOf("") }
    val options by produceState<Map<FilterGroup, Map<String,String>>>(emptyMap(), assets) {
        value = withContext(Dispatchers.IO) { FilterGroup.entries.associateWith { it.options(assets) } }
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.82f).imePadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("高级搜索", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { draft = VideoFilters(); search = "" }) { Text("重置") }
                Button(onClick = { apply(draft) }) { Text("应用") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterGroup.entries.forEach { tab ->
                    val count = draft.terms[tab.parameter].orEmpty().size
                    FilterChip(group == tab, { group = tab }, {
                        Text(if (count > 0) "${tab.title} · $count" else tab.title)
                    })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("宽泛搜索", Modifier.weight(1f))
                Switch(draft.broad, { draft = draft.copy(broad = it) })
            }
            if (group.multi) OutlinedTextField(search, { search = it }, singleLine = true,
                placeholder = { Text("查找${group.title}") }, modifier = Modifier.fillMaxWidth())
            val selected = draft.terms[group.parameter].orEmpty()
            val values = options[group].orEmpty()
            val visible = values.keys.filter { it.contains(search, true) || values.getValue(it).contains(search, true) }
            LazyVerticalGrid(GridCells.Adaptive(126.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(selected.isEmpty(), { draft = draft.copy(terms = draft.terms - group.parameter) },
                        { Text("全部") })
                }
                items(visible, key = { it }) { key ->
                    FilterChip(key in selected, {
                        val next = when {
                            key in selected -> selected - key
                            group.multi -> selected + key
                            else -> setOf(key)
                        }
                        val changed = if (next.isEmpty()) draft.terms - group.parameter
                            else draft.terms + (group.parameter to next)
                        draft = draft.copy(terms = changed)
                    }, { Text(values.getValue(key), maxLines = 2, overflow = TextOverflow.Ellipsis) })
                }
            }
        }
    }
}
