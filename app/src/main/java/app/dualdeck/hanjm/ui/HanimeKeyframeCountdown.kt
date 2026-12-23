/*
 * Licensed under the Apache License, Version 2.0.
 * Adapted from Han1meViewer ui/player/video/KeyframeCountdown.kt.
 */
package app.dualdeck.hanjm.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dualdeck.hanjm.data.HanimeKeyframe
import java.util.Locale

internal data class HanimeCountdown(
    val keyframeLabel: String,
    val prompt: String,
    val timeText: String
)

internal fun hanimeKeyframeCountdown(
    positionMs: Long,
    keyframes: List<HanimeKeyframe>,
    remindAheadMs: Int
): HanimeCountdown? {
    if (remindAheadMs <= 0) return null
    keyframes.forEachIndexed { index, keyframe ->
        val interval = keyframe.positionMs - positionMs
        if (interval in 0 until remindAheadMs.toLong()) {
            val timeText = if (interval / 1_000L >= 1L) {
                (interval / 1_000L + 1L).toString()
            } else {
                String.format(Locale.US, "%.1f", interval / 1_000f)
            }
            return HanimeCountdown(
                keyframeLabel = "#${index + 1}",
                prompt = keyframe.prompt,
                timeText = timeText
            )
        }
    }
    return null
}

@Composable
internal fun HanimeKeyframeCountdownOverlay(
    positionMs: Long,
    keyframes: List<HanimeKeyframe>,
    remindAheadMs: Int,
    showPrompt: Boolean,
    modifier: Modifier = Modifier
) {
    val countdown = remember(positionMs, keyframes, remindAheadMs) {
        hanimeKeyframeCountdown(positionMs, keyframes, remindAheadMs)
    }

    AnimatedVisibility(visible = countdown != null, modifier = modifier) {
        val current = countdown ?: return@AnimatedVisibility
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.18f)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (showPrompt) {
                    val label = buildString {
                        append(current.keyframeLabel)
                        current.prompt.takeIf(String::isNotBlank)?.let { append(" $it") }
                    }
                    Text(
                        text = label,
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }
                Text(
                    text = current.timeText,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
