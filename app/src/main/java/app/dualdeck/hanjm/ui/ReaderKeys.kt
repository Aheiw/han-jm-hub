package app.dualdeck.hanjm.ui

import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import app.dualdeck.hanjm.MainActivity
import kotlinx.coroutines.launch

internal enum class ReaderAutoKeyCommand { UP, DOWN, STOP }

internal fun readerAutoKeyCommand(keyCode: Int): ReaderAutoKeyCommand? = when (keyCode) {
    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT ->
        ReaderAutoKeyCommand.UP
    KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT ->
        ReaderAutoKeyCommand.DOWN
    KeyEvent.KEYCODE_SPACE -> ReaderAutoKeyCommand.STOP
    else -> null
}

private fun isReaderVolumeKey(keyCode: Int): Boolean =
    keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN

private class ReaderAutoKeyHandler(private val autoPlay: ReaderAutoPlayState) {
    private val pressedKeys = mutableSetOf<Int>()

    fun handle(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) return pressedKeys.remove(event.keyCode)
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (!autoPlay.playing) return event.keyCode in pressedKeys
        if (event.isAltPressed || event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed) {
            return false
        }
        val command = readerAutoKeyCommand(event.keyCode) ?: return false
        pressedKeys.add(event.keyCode)
        return when (command) {
            ReaderAutoKeyCommand.UP -> autoPlay.handleVolumeDirection(-1)
            ReaderAutoKeyCommand.DOWN -> autoPlay.handleVolumeDirection(1)
            ReaderAutoKeyCommand.STOP -> autoPlay.handleSpaceKey()
        }
    }
}

@Composable
internal fun ReaderKeys(
    paged: Boolean,
    count: Int,
    pager: PagerState,
    list: LazyListState,
    autoPlay: ReaderAutoPlayState? = null
): Modifier {
    if (count < 1) return Modifier
    val context = LocalContext.current
    val activity = context as? MainActivity
    val volumeEnabled = context.getSharedPreferences("reader_settings", 0).getBoolean("volume", false)
    val scope = rememberCoroutineScope()
    val autoKeys = remember(autoPlay) { autoPlay?.let(::ReaderAutoKeyHandler) }
    DisposableEffect(activity, paged, count, pager, list, volumeEnabled, autoKeys) {
        val turnPage: ((Int) -> Unit)? = if (volumeEnabled) {
            { direction ->
                val current = if (paged) pager.currentPage else list.firstVisibleItemIndex
                val target = (current + direction).coerceIn(0, count - 1)
                scope.launch {
                    if (paged) pager.animateScrollToPage(target) else list.animateScrollToItem(target)
                }
            }
        } else null
        val autoKeyEvent: ((KeyEvent) -> Boolean)? = autoKeys?.let { keys ->
            { event -> isReaderVolumeKey(event.keyCode) && keys.handle(event) }
        }
        activity?.turnPage = turnPage
        activity?.readerAutoKeyEvent = autoKeyEvent
        onDispose {
            if (activity?.turnPage === turnPage) activity?.turnPage = null
            if (activity?.readerAutoKeyEvent === autoKeyEvent) activity?.readerAutoKeyEvent = null
        }
    }
    if (autoKeys == null) return Modifier
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(autoKeys) { focusRequester.requestFocus() }
    // Keep keyboard shortcuts in the reading surface, away from inputs and controls.
    return Modifier
        .focusRequester(focusRequester)
        .onKeyEvent { event ->
            !isReaderVolumeKey(event.nativeKeyEvent.keyCode) && autoKeys.handle(event.nativeKeyEvent)
        }
        .focusable()
}
