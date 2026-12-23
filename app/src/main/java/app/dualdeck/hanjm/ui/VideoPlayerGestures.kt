/*
 * Gesture behavior adapted from Han1meViewer PlayerGestureLayer.kt, Apache-2.0.
 * Baseline: 4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122.
 */
package app.dualdeck.hanjm.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.abs

internal enum class VideoGestureType { SEEK, VOLUME, BRIGHTNESS }

internal data class VideoGestureIndicator(
    val type: VideoGestureType,
    val fraction: Float,
    val value: String,
    val subtitle: String? = null
)

internal fun playerVideoAspectRatio(width: Int, height: Int, pixelRatio: Float = 1f): Float? {
    if (width <= 0 || height <= 0 || !pixelRatio.isFinite() || pixelRatio <= 0f) return null
    return (width.toFloat() / height * pixelRatio).takeIf { it.isFinite() && it > 0f }
}

@Composable
internal fun VideoGestureLockControl(
    fullscreen: Boolean,
    locked: Boolean,
    visible: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!fullscreen || !visible) return
    IconButton(
        onClick = onToggle,
        modifier = modifier
            .padding(end = 16.dp)
            .size(48.dp)
            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
    ) {
        Icon(
            imageVector = if (locked) Icons.Default.Lock else Icons.Default.LockOpen,
            contentDescription = if (locked) "解锁手势" else "锁定手势",
            tint = Color.White
        )
    }
}

internal fun videoSeekTarget(
    startPositionMs: Long,
    deltaX: Float,
    durationMs: Long,
    widthPx: Float,
    sensitivity: Int = 3
): Long? {
    if (durationMs <= 0L || !deltaX.isFinite() || !widthPx.isFinite() ||
        widthPx <= 0f || sensitivity <= 0
    ) return null
    val delta = deltaX.toDouble() * durationMs / (widthPx.toDouble() * sensitivity)
    return (startPositionMs.coerceIn(0L, durationMs) + delta)
        .coerceIn(0.0, durationMs.toDouble()).toLong()
}

internal fun videoVolumeTarget(startVolume: Int, maxVolume: Int, deltaY: Float, heightPx: Float): Int? {
    if (maxVolume <= 0 || !deltaY.isFinite() || !heightPx.isFinite() || heightPx <= 0f) return null
    val change = -deltaY.toDouble() * maxVolume * 3.0 / heightPx
    return (startVolume.coerceIn(0, maxVolume) + change).coerceIn(0.0, maxVolume.toDouble()).toInt()
}

internal fun videoBrightnessTarget(startFraction: Float, deltaY: Float, heightPx: Float): Float? {
    if (!startFraction.isFinite() || !deltaY.isFinite() || !heightPx.isFinite() || heightPx <= 0f) return null
    return (startFraction - deltaY * 3f / heightPx).coerceIn(0.01f, 1f)
}

internal fun videoResumePosition(positionMs: Long, durationMs: Long): Long {
    val position = positionMs.coerceAtLeast(0L)
    if (durationMs <= 0L) return position
    val endMargin = minOf(3_000L, durationMs / 20L)
    return if (position >= durationMs - endMargin) 0L else position
}

@Composable
internal fun Modifier.videoPlayerGestures(
    enabled: Boolean,
    dragEnabled: Boolean,
    durationMs: () -> Long,
    positionMs: () -> Long,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
    onLongPressStart: () -> Unit,
    onLongPressEnd: () -> Unit,
    onSeek: (Long) -> Unit,
    onIndicator: (VideoGestureIndicator?) -> Unit,
    slideSensitivity: Int = 3
): Modifier {
    val view = LocalView.current
    val window = remember(view) {
        (view.parent as? DialogWindowProvider)?.window ?: view.context.playerActivity()?.window
    }
    val originalBrightness = remember(window) { window?.attributes?.screenBrightness }
    var changedBrightness by remember(window) { mutableStateOf(false) }
    val audio = remember(view) {
        view.context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnLongPressStart by rememberUpdatedState(onLongPressStart)
    val currentOnLongPressEnd by rememberUpdatedState(onLongPressEnd)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentOnIndicator by rememberUpdatedState(onIndicator)
    val currentDuration by rememberUpdatedState(durationMs)
    val currentPosition by rememberUpdatedState(positionMs)
    val currentSensitivity by rememberUpdatedState(slideSensitivity)

    DisposableEffect(window) {
        onDispose {
            if (changedBrightness && originalBrightness != null) {
                window?.let { target ->
                    target.attributes = target.attributes.apply { screenBrightness = originalBrightness }
                }
            }
        }
    }

    return pointerInput(enabled) {
        if (!enabled) return@pointerInput
        detectTapGestures(
            onTap = { currentOnTap() },
            onDoubleTap = { currentOnDoubleTap() },
            onLongPress = { currentOnLongPressStart() },
            onPress = {
                try {
                    tryAwaitRelease()
                } finally {
                    currentOnLongPressEnd()
                }
            }
        )
    }.pointerInput(enabled, dragEnabled) {
        if (!enabled || !dragEnabled) return@pointerInput
        val threshold = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val downX = down.position.x
            val downY = down.position.y
            var dragging = false
            var horizontal = false
            var startPosition = 0L
            var targetPosition: Long? = null
            var startVolume = 0
            var startBrightness = 0.5f

            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        if (horizontal) {
                            targetPosition = videoSeekTarget(
                                startPosition,
                                change.position.x - downX,
                                currentDuration(),
                                size.width.toFloat(),
                                currentSensitivity
                            ) ?: targetPosition
                        }
                        break
                    }
                    if (change.isConsumed) return@awaitEachGesture

                    val dx = change.position.x - downX
                    val dy = change.position.y - downY
                    if (!dragging && (abs(dx) > threshold || abs(dy) > threshold)) {
                        horizontal = abs(dx) >= abs(dy)
                        dragging = true
                        if (horizontal) {
                            startPosition = currentPosition()
                        } else if (downX < size.width * 0.5f) {
                            startBrightness = readWindowBrightness(window)
                        } else {
                            startVolume = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                        }
                    }

                    if (dragging) {
                        if (horizontal) {
                            val duration = currentDuration()
                            targetPosition = videoSeekTarget(
                                startPosition,
                                dx,
                                duration,
                                size.width.toFloat(),
                                currentSensitivity
                            )
                            targetPosition?.let { target ->
                                currentOnIndicator(
                                    VideoGestureIndicator(
                                        VideoGestureType.SEEK,
                                        target.toFloat() / duration,
                                        playerTime(target),
                                        playerTime(duration)
                                    )
                                )
                            }
                        } else if (downX < size.width * 0.5f) {
                            videoBrightnessTarget(
                                startBrightness,
                                dy,
                                size.height.toFloat()
                            )?.let { value ->
                                window?.let { targetWindow ->
                                    targetWindow.attributes = targetWindow.attributes.apply {
                                        screenBrightness = value
                                    }
                                    changedBrightness = true
                                }
                                currentOnIndicator(
                                    VideoGestureIndicator(
                                        VideoGestureType.BRIGHTNESS,
                                        value,
                                        "${(value * 100).toInt()}%"
                                    )
                                )
                            }
                        } else {
                            val maxVolume =
                                audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
                            videoVolumeTarget(
                                startVolume,
                                maxVolume,
                                dy,
                                size.height.toFloat()
                            )?.let { value ->
                                runCatching {
                                    audio?.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
                                }
                                currentOnIndicator(
                                    VideoGestureIndicator(
                                        VideoGestureType.VOLUME,
                                        value.toFloat() / maxVolume,
                                        "${(value * 100) / maxVolume}%"
                                    )
                                )
                            }
                        }
                        change.consume()
                    }
                }

                if (horizontal) targetPosition?.let(currentOnSeek)
            } finally {
                if (dragging) currentOnIndicator(null)
            }
        }
    }
}

private fun Context.playerActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        val base = context.baseContext
        if (base === context) return null
        context = base
    }
    return context as? Activity
}

private fun readWindowBrightness(window: android.view.Window?): Float {
    val value = window?.attributes?.screenBrightness ?: -1f
    if (value >= 0f) return value.coerceIn(0.01f, 1f)
    return runCatching {
        Settings.System.getInt(
            window?.context?.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS
        ) / 255f
    }.getOrDefault(0.5f).coerceIn(0.01f, 1f)
}

private fun playerTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = totalSeconds / 60L % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(totalSeconds / 60L, seconds)
    }
}
