/*
 * Reading interactions adapted from JQ-Viewer's HorizontalPageView and
 * VerticalScrollView at 6caecd109aa9c0bfdc47ff4c08a2351015ee376d (MIT).
 */
package app.dualdeck.hanjm.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

internal const val MAX_READER_ZOOM = 5f
internal const val READER_DOUBLE_TAP_ZOOM = 2.5f

internal fun readerZoomOffset(offset: Offset, scale: Float, size: IntSize): Offset {
    val zoom = scale.coerceIn(1f, MAX_READER_ZOOM)
    val maxX = size.width.coerceAtLeast(0) * (zoom - 1f) / 2f
    val maxY = size.height.coerceAtLeast(0) * (zoom - 1f) / 2f
    return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
}

internal fun readerDoubleTapOffset(position: Offset, size: IntSize): Offset =
    readerZoomOffset(
        Offset(
            (size.width / 2f - position.x) * (READER_DOUBLE_TAP_ZOOM - 1f),
            (size.height / 2f - position.y) * (READER_DOUBLE_TAP_ZOOM - 1f)
        ),
        READER_DOUBLE_TAP_ZOOM,
        size
    )

internal fun readerPinchOffset(
    currentOffset: Offset,
    currentScale: Float,
    nextScale: Float,
    centroid: Offset,
    pan: Offset,
    size: IntSize
): Offset {
    val ratio = nextScale / currentScale
    val fromCenter = centroid - Offset(size.width / 2f, size.height / 2f)
    return readerZoomOffset(
        currentOffset * ratio + fromCenter * (1f - ratio) + pan,
        nextScale,
        size
    )
}

@Composable
internal fun ReaderZoom(
    modifier: Modifier = Modifier,
    resetKey: Any? = Unit,
    onTap: (Offset, IntSize) -> Unit,
    content: @Composable (Modifier) -> Unit
) {
    var scale by remember(resetKey) { mutableFloatStateOf(1f) }
    var offset by remember(resetKey) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var gestureCentroid by remember { mutableStateOf(Offset.Zero) }
    val currentOnTap by rememberUpdatedState(onTap)
    val transform = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, MAX_READER_ZOOM)
        offset = readerPinchOffset(
            currentOffset = offset,
            currentScale = scale,
            nextScale = nextScale,
            centroid = gestureCentroid,
            pan = panChange,
            size = size
        )
        scale = nextScale
    }
    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }
    Box(
        modifier
            .clipToBounds()
            .onSizeChanged {
                size = it
                offset = readerZoomOffset(offset, scale, it)
            }
            .pointerInput(resetKey) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isNotEmpty()) {
                            gestureCentroid = Offset(
                                pressed.sumOf { it.position.x.toDouble() }.toFloat() / pressed.size,
                                pressed.sumOf { it.position.y.toDouble() }.toFloat() / pressed.size
                            )
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .transformable(transform, canPan = { scale > 1f })
            .pointerInput(resetKey) {
                detectTapGestures(
                    onDoubleTap = { position ->
                        if (scale > 1f) {
                            reset()
                        } else {
                            offset = readerDoubleTapOffset(position, size)
                            scale = READER_DOUBLE_TAP_ZOOM
                        }
                    },
                    onTap = { position ->
                        val tap = if (scale > 1f) {
                            Offset(size.width / 2f, size.height / 2f)
                        } else {
                            position
                        }
                        currentOnTap(tap, size)
                    }
                )
            }
            .semantics {
                stateDescription = "缩放 ${(scale * 100).roundToInt()}%"
                customActions = listOf(
                    CustomAccessibilityAction("放大页面") {
                        scale = (scale + 0.5f).coerceAtMost(MAX_READER_ZOOM)
                        true
                    },
                    CustomAccessibilityAction("缩小页面") {
                        scale = (scale - 0.5f).coerceAtLeast(1f)
                        offset = readerZoomOffset(offset, scale, size)
                        true
                    },
                    CustomAccessibilityAction("还原页面大小") {
                        reset()
                        true
                    }
                )
            }
    ) {
        content(Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y
        })
    }
}
