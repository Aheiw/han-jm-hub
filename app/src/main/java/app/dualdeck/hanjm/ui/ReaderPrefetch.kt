package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal const val DEFAULT_READER_PREFETCH_PAGES = 2
internal const val MAX_READER_PREFETCH_PAGES = 6
internal const val READER_PREFETCH_PAGES_KEY = "reader_prefetch_pages"

internal fun readerPrefetchPageIndices(
    currentPageIndex: Int,
    pageCount: Int,
    previousPageIndex: Int?,
    requestedPages: Int
): List<Int> {
    if (pageCount <= 0 || requestedPages <= 0) return emptyList()

    val current = currentPageIndex.coerceIn(0, pageCount - 1)
    val direction = when {
        previousPageIndex != null && current < previousPageIndex -> -1
        previousPageIndex == null && current == pageCount - 1 -> -1
        else -> 1
    }
    val pageLimit = requestedPages.coerceAtMost(MAX_READER_PREFETCH_PAGES)
    return (1..pageLimit).mapNotNull { offset ->
        (current + direction * offset).takeIf { it in 0 until pageCount }
    }
}

@Composable
internal fun ReaderPrefetchButton(
    pages: Int,
    onPagesChanged: (Int) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.Layers, contentDescription = "漫画页面预载")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.width(264.dp).padding(horizontal = 16.dp)) {
                Text(
                    text = if (pages == 0) "预载已关闭" else "预载 $pages 页",
                    style = MaterialTheme.typography.titleMedium
                )
                Slider(
                    value = pages.coerceIn(0, MAX_READER_PREFETCH_PAGES).toFloat(),
                    valueRange = 0f..MAX_READER_PREFETCH_PAGES.toFloat(),
                    steps = MAX_READER_PREFETCH_PAGES - 1,
                    onValueChange = { onPagesChanged(it.roundToInt()) }
                )
                Row {
                    Text("关闭")
                    Text(
                        text = "最多 $MAX_READER_PREFETCH_PAGES 页",
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End
                    )
                }
            }
        }
    }
}
