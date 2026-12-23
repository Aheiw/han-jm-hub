/*
 * Automatic reading and end-of-chapter controls adapted from JQ-Viewer's
 * useReaderAutoPlay and ReaderPage at 6caecd109aa9c0bfdc47ff4c08a2351015ee376d (MIT).
 */
package app.dualdeck.hanjm.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal const val DEFAULT_READER_AUTO_INTERVAL_SECONDS = 10f

internal fun readerAutoInterval(seconds: Float): Float = when {
    !seconds.isFinite() || seconds == 0f -> DEFAULT_READER_AUTO_INTERVAL_SECONDS
    seconds < 0f -> -abs(seconds).coerceIn(0.1f, 30f)
    else -> seconds.coerceIn(0.1f, 30f)
}

internal fun readerAutoNextPage(pageIndex: Int, pageCount: Int, seconds: Float): Int? {
    if (pageCount <= 0 || pageIndex !in 0 until pageCount) return null
    val target = pageIndex + if (readerAutoInterval(seconds) < 0f) -1 else 1
    return target.takeIf { it in 0 until pageCount }
}

internal fun readerAutoIntervalForVolume(seconds: Float, direction: Int): Float {
    val current = readerAutoInterval(seconds)
    if (direction == 0) return current
    val adjustment = max(0.1f, abs(current) * 0.1f)
    val next = when {
        direction < 0 && current < 0f -> min(-0.1f, current + adjustment)
        direction < 0 -> (current + adjustment).let { if (it > 30f) -30f else it }
        current > 0f -> max(0.1f, current - adjustment)
        else -> (current - adjustment).let { if (it < -30f) 30f else it }
    }
    return (next * 100f).roundToInt() / 100f
}

internal data class ReaderEndPosition(val page: Int, val offset: Int, val atEnd: Boolean)

internal fun readerMovedToEnd(
    previous: ReaderEndPosition?,
    current: ReaderEndPosition,
    hasMoved: Boolean = false
): Boolean =
    previous != null && current.atEnd &&
        (previous.page != current.page || previous.offset != current.offset ||
            hasMoved && !previous.atEnd)

@Stable
internal class ReaderAutoPlayState(
    seconds: Float,
    showControlsAtEnd: Boolean,
    private val saveInterval: (Float) -> Unit,
    private val saveShowControlsAtEnd: (Boolean) -> Unit
) {
    var playing by mutableStateOf(false)
        private set
    var intervalSeconds by mutableFloatStateOf(readerAutoInterval(seconds))
        private set
    var showControlsAtEnd by mutableStateOf(showControlsAtEnd)
        private set
    var interacting by mutableStateOf(false)
        private set
    private var countdownPage: Int? = null
    private var remainingPageDelayNanos = fullPageDelayNanos()

    private fun fullPageDelayNanos(): Long =
        (abs(intervalSeconds) * 1_000f).toLong() * 1_000_000L

    internal fun resetPageDelay() {
        countdownPage = null
        remainingPageDelayNanos = fullPageDelayNanos()
    }

    internal fun preparePageDelay(pageIndex: Int) {
        if (countdownPage != pageIndex) {
            resetPageDelay()
            countdownPage = pageIndex
        }
    }

    internal fun advancePageDelay(elapsedNanos: Long): Boolean {
        if (!playing || interacting) return false
        remainingPageDelayNanos =
            (remainingPageDelayNanos - elapsedNanos.coerceAtLeast(0L)).coerceAtLeast(0L)
        return remainingPageDelayNanos == 0L
    }

    fun toggle() {
        if (playing) {
            stop()
        } else {
            resetPageDelay()
            playing = true
        }
    }

    fun stop() {
        playing = false
        interacting = false
        resetPageDelay()
    }

    fun updateInterval(seconds: Float) {
        intervalSeconds = readerAutoInterval(seconds)
        resetPageDelay()
        saveInterval(intervalSeconds)
    }

    fun handleVolumeDirection(direction: Int): Boolean {
        if (!playing || direction == 0) return false
        updateInterval(readerAutoIntervalForVolume(intervalSeconds, direction))
        return true
    }

    fun handleSpaceKey(): Boolean {
        if (!playing) return false
        stop()
        return true
    }

    fun updateShowControlsAtEnd(show: Boolean) {
        showControlsAtEnd = show
        saveShowControlsAtEnd(show)
    }

    fun pauseForInteraction() {
        interacting = true
    }

    fun resumeAfterInteraction() {
        interacting = false
        if (playing && remainingPageDelayNanos <= 0L) resetPageDelay()
    }
}

@Composable
internal fun rememberReaderAutoPlay(
    chapterKey: Any,
    paged: Boolean,
    pageCount: Int,
    pager: PagerState,
    list: LazyListState,
    enabled: Boolean = true
): ReaderAutoPlayState {
    val context = LocalContext.current
    val settings = remember(context) { context.getSharedPreferences("reader_settings", 0) }
    val state = remember(chapterKey) {
        ReaderAutoPlayState(
            seconds = settings.getFloat("auto_interval_seconds", DEFAULT_READER_AUTO_INTERVAL_SECONDS),
            showControlsAtEnd = settings.getBoolean("auto_show_controls_at_end", true),
            saveInterval = { settings.edit().putFloat("auto_interval_seconds", it).apply() },
            saveShowControlsAtEnd = { settings.edit().putBoolean("auto_show_controls_at_end", it).apply() }
        )
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, state) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) state.stop()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            state.stop()
        }
    }
    val settledPage = if (paged) pager.settledPage else -1
    LaunchedEffect(
        state, state.playing, state.intervalSeconds, state.interacting,
        enabled, pageCount, paged, settledPage
    ) {
        if (!enabled || pageCount <= 0) {
            state.stop()
            return@LaunchedEffect
        }
        if (!state.playing || state.interacting) return@LaunchedEffect
        if (paged) {
            state.preparePageDelay(pager.settledPage)
            var previousFrame = withFrameNanos { it }
            while (currentCoroutineContext().isActive) {
                val frame = withFrameNanos { it }
                if (!state.playing || state.interacting) return@LaunchedEffect
                val elapsedNanos = (frame - previousFrame).coerceAtLeast(0L)
                previousFrame = frame
                if (state.advancePageDelay(elapsedNanos)) break
            }
            val nextPage = readerAutoNextPage(pager.currentPage, pageCount, state.intervalSeconds)
            if (nextPage == null) state.stop() else pager.animateScrollToPage(nextPage)
        } else {
            state.resetPageDelay()
            var previousFrame = withFrameNanos { it }
            while (currentCoroutineContext().isActive) {
                val frame = withFrameNanos { it }
                val elapsedSeconds = ((frame - previousFrame) / 1_000_000_000f).coerceIn(0f, 0.1f)
                previousFrame = frame
                val viewport = list.layoutInfo.viewportSize.height
                if (viewport <= 0 || list.layoutInfo.totalItemsCount != pageCount) continue
                val forward = state.intervalSeconds > 0f
                if (if (forward) !list.canScrollForward else !list.canScrollBackward) {
                    state.stop()
                    break
                }
                list.scrollBy(viewport * elapsedSeconds / state.intervalSeconds)
            }
        }
    }
    return state
}

internal fun Modifier.readerAutoInteraction(state: ReaderAutoPlayState): Modifier =
    pointerInput(state) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            state.pauseForInteraction()
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
            } finally {
                state.resumeAfterInteraction()
            }
        }
    }

@Composable
internal fun ReaderEndControlsEffect(
    chapterKey: Any,
    paged: Boolean,
    pageCount: Int,
    pager: PagerState,
    list: LazyListState,
    enabled: Boolean,
    controlsVisible: Boolean,
    onShowControls: () -> Unit
) {
    val currentVisible by rememberUpdatedState(controlsVisible)
    val currentShowControls by rememberUpdatedState(onShowControls)
    LaunchedEffect(chapterKey, paged, pageCount, enabled) {
        if (!enabled || pageCount <= 0) return@LaunchedEffect
        var previous: ReaderEndPosition? = null
        var hasMoved = false
        snapshotFlow {
            if (paged) {
                ReaderEndPosition(
                    pager.settledPage, 0,
                    pager.settledPage == pageCount - 1 && !pager.isScrollInProgress
                )
            } else {
                ReaderEndPosition(
                    list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset,
                    list.layoutInfo.totalItemsCount == pageCount && !list.canScrollForward
                )
            }
        }.collectLatest { position ->
            previous?.let {
                if (it.page != position.page || it.offset != position.offset) hasMoved = true
            }
            val reachedEnd = readerMovedToEnd(previous, position, hasMoved)
            previous = position
            if (reachedEnd && !currentVisible) {
                delay(1_000)
                if (!currentVisible) currentShowControls()
            }
        }
    }
}

@Composable
internal fun ReaderAutoSettingsDialog(
    state: ReaderAutoPlayState,
    onDismiss: () -> Unit
) {
    var intervalDraft by remember(state) {
        mutableFloatStateOf(abs(state.intervalSeconds))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自动阅读") },
        text = {
            Column {
                val seconds = intervalDraft
                val displaySeconds = (seconds * 10).roundToInt() / 10f
                Text("每页 / 每屏 $displaySeconds 秒", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = intervalDraft,
                    onValueChange = { intervalDraft = it },
                    onValueChangeFinished = {
                        state.updateInterval(
                            if (state.intervalSeconds < 0f) -intervalDraft else intervalDraft
                        )
                    },
                    valueRange = 0.1f..30f,
                    modifier = Modifier.semantics { contentDescription = "自动阅读间隔" }
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("反向阅读", Modifier.weight(1f))
                    Switch(
                        checked = state.intervalSeconds < 0f,
                        onCheckedChange = { reverse ->
                            state.updateInterval(if (reverse) -intervalDraft else intervalDraft)
                        },
                        modifier = Modifier.semantics { contentDescription = "反向自动阅读" }
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("读到末尾显示操作栏", Modifier.weight(1f))
                    Switch(
                        checked = state.showControlsAtEnd,
                        onCheckedChange = state::updateShowControlsAtEnd,
                        modifier = Modifier.semantics { contentDescription = "读到末尾显示操作栏" }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )
}
