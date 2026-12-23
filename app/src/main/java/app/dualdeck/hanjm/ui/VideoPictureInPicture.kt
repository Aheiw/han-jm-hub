package app.dualdeck.hanjm.ui

import kotlin.math.roundToInt

/**
 * Activity-level PiP state shared by the native Media3 video surface and
 * MainActivity. The surface updates these fields during recomposition and
 * unregisters the instance when its route is disposed.
 */
internal class VideoPictureInPictureHost(
    val player: androidx.media3.exoplayer.ExoPlayer,
    var aspectRatio: Float? = null,
    var eligible: Boolean = false,
    var playing: Boolean = false,
    var onTogglePlayPause: () -> Unit = {}
)

internal const val KEY_ALLOW_PIP_MODE = "allow_pip_mode"
internal const val ACTION_PIP_TOGGLE_PLAY = "app.dualdeck.hanjm.PIP_TOGGLE_PLAY"

internal fun pictureInPictureRatio(
    width: Int,
    height: Int,
    pixelWidthHeightRatio: Float = 1f
): Float {
    if (width <= 0 || height <= 0 || !pixelWidthHeightRatio.isFinite() ||
        pixelWidthHeightRatio <= 0f
    ) return 16f / 9f
    return (width.toFloat() / height * pixelWidthHeightRatio)
        .takeIf { it.isFinite() && it > 0f }
        ?.coerceIn(0.42f, 2.39f)
        ?: (16f / 9f)
}

internal fun pictureInPictureRational(ratio: Float): Pair<Int, Int> {
    val safe = ratio.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.42f, 2.39f)
        ?: (16f / 9f)
    val denominator = 1_000
    return (safe * denominator).roundToInt().coerceAtLeast(1) to denominator
}

internal fun shouldAutoEnterPictureInPicture(enabled: Boolean, isPlaying: Boolean): Boolean =
    enabled && isPlaying
