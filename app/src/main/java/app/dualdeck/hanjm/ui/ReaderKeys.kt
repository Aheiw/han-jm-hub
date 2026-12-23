package app.dualdeck.hanjm.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import app.dualdeck.hanjm.MainActivity
import kotlinx.coroutines.launch

@Composable
internal fun ReaderKeys(paged: Boolean, count: Int, pager: PagerState, list: LazyListState) {
    val activity = LocalContext.current as? MainActivity ?: return
    if (count < 1 || !activity.getSharedPreferences("reader_settings", 0).getBoolean("volume", false)) return
    val scope = rememberCoroutineScope()
    DisposableEffect(activity, paged, count, pager, list) {
        activity.turnPage = { direction ->
            val current = if (paged) pager.currentPage else list.firstVisibleItemIndex
            val target = (current + direction).coerceIn(0, count - 1)
            scope.launch {
                if (paged) pager.animateScrollToPage(target) else list.animateScrollToItem(target)
            }
        }
        onDispose { activity.turnPage = null }
    }
}
