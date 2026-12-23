/*
 * Licensed under the Apache License, Version 2.0.
 * Settings adapted from Han1meViewer's PlayerSettingsScreen and MpvPlayerSettingsScreen.
 */
package app.dualdeck.hanjm.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal data class HanimeMpvSettings(
    val profile: String = "fast",
    val gpuNextRenderer: Boolean = false,
    val interpolation: Boolean = false,
    val deband: Boolean = true,
    val frameDrop: Boolean = true,
    val hardwareDecoder: String = "auto",
    val cacheSeconds: Int = 60,
    val networkTimeoutSeconds: Int = 15,
    val customParameters: String = "",
    val countdownSeconds: Int = 10,
    val showCountdownPrompt: Boolean = false,
    val defaultSpeed: Float = 1f,
    val longPressSpeedMultiplier: Float = 2.5f,
    val slideSensitivity: Int = 5,
    val showBottomProgress: Boolean = true,
    val anime4kMode: HanimeAnime4kMode = HanimeAnime4kMode.OFF
)

private const val PLAYBACK_PREFERENCES = "playback"
private const val KEY_MPV_PROFILE = "mpv_profile"
private const val KEY_MPV_GPU_NEXT = "mpv_gpu_next"
private const val KEY_MPV_INTERPOLATION = "mpv_interpolation"
private const val KEY_MPV_DEBAND = "mpv_deband"
private const val KEY_MPV_FRAME_DROP = "mpv_frame_drop"
private const val KEY_MPV_HWDEC = "mpv_hwdec"
private const val KEY_MPV_CACHE_SECONDS = "mpv_cache_seconds"
private const val KEY_MPV_NETWORK_TIMEOUT = "mpv_network_timeout_seconds"
private const val KEY_MPV_CUSTOM_PARAMETERS = "mpv_custom_parameters"
private const val KEY_KEYFRAME_COUNTDOWN_SECONDS = "keyframe_countdown_seconds"
private const val KEY_KEYFRAME_COUNTDOWN_PROMPT = "keyframe_countdown_prompt"
private const val KEY_DEFAULT_SPEED = "default_speed"
private const val KEY_LONG_PRESS_SPEED = "long_press_speed_multiplier"
private const val KEY_SLIDE_SENSITIVITY = "slide_sensitivity"
private const val KEY_BOTTOM_PROGRESS = "show_bottom_progress"
internal const val KEY_MPV_ANIME4K_MODE = "mpv_anime4k_mode"

internal fun readHanimeMpvSettings(context: Context): HanimeMpvSettings {
    val preferences = context.getSharedPreferences(PLAYBACK_PREFERENCES, Context.MODE_PRIVATE)
    val profile = preferences.getString(KEY_MPV_PROFILE, "fast")
        ?.takeIf { it in setOf("fast", "gpu-hq") } ?: "fast"
    val hardwareDecoder = preferences.getString(KEY_MPV_HWDEC, "auto")
        ?.takeIf { it in HANIME_MPV_DECODERS } ?: "auto"
    return HanimeMpvSettings(
        profile = profile,
        gpuNextRenderer = preferences.getBoolean(KEY_MPV_GPU_NEXT, false),
        interpolation = preferences.getBoolean(KEY_MPV_INTERPOLATION, false),
        deband = preferences.getBoolean(KEY_MPV_DEBAND, true),
        frameDrop = preferences.getBoolean(KEY_MPV_FRAME_DROP, true),
        hardwareDecoder = hardwareDecoder,
        cacheSeconds = preferences.getInt(KEY_MPV_CACHE_SECONDS, 60).coerceIn(10, 120),
        networkTimeoutSeconds = preferences.getInt(KEY_MPV_NETWORK_TIMEOUT, 15).coerceIn(5, 30),
        customParameters = preferences.getString(KEY_MPV_CUSTOM_PARAMETERS, "").orEmpty(),
        countdownSeconds = preferences.getInt(KEY_KEYFRAME_COUNTDOWN_SECONDS, 10).coerceIn(5, 30),
        showCountdownPrompt = preferences.getBoolean(KEY_KEYFRAME_COUNTDOWN_PROMPT, false),
        defaultSpeed = preferences.getFloat(KEY_DEFAULT_SPEED, 1f)
            .takeIf { it in HANIME_PLAYBACK_SPEEDS } ?: 1f,
        longPressSpeedMultiplier = preferences.getFloat(KEY_LONG_PRESS_SPEED, 2.5f)
            .takeIf { it in HANIME_LONG_PRESS_SPEEDS } ?: 2.5f,
        slideSensitivity = preferences.getInt(KEY_SLIDE_SENSITIVITY, 5).coerceIn(1, 9),
        showBottomProgress = preferences.getBoolean(KEY_BOTTOM_PROGRESS, true),
        anime4kMode = HanimeAnime4kMode.fromPreference(preferences.getInt(KEY_MPV_ANIME4K_MODE, 0))
    )
}

internal fun writeHanimeAnime4kMode(context: Context, mode: HanimeAnime4kMode) {
    context.getSharedPreferences(PLAYBACK_PREFERENCES, Context.MODE_PRIVATE).edit()
        .putInt(KEY_MPV_ANIME4K_MODE, mode.preferenceValue)
        .apply()
}

internal val HANIME_PLAYBACK_SPEEDS = listOf(
    0.1f, 0.3f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f,
    2f, 2.25f, 2.5f, 2.75f, 3f
)
internal val HANIME_LONG_PRESS_SPEEDS = listOf(1.5f, 2f, 2.5f, 3f, 4f, 5f)

internal fun hanimeRealSlideSensitivity(value: Int): Int = when (value) {
    in 1..5 -> value
    6 -> 7
    7 -> 10
    8 -> 20
    9 -> 40
    else -> 5
}

internal val HANIME_MPV_DECODERS = listOf(
    "auto",
    "mediacodec-copy",
    "mediacodec",
    "vulkan-copy",
    "vulkan",
    "no"
)

internal fun parseHanimeMpvCustomParameters(value: String): Map<String, String> =
    value.split(';').mapNotNull { entry ->
        val trimmed = entry.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return@mapNotNull null
        val parts = trimmed.split(',', limit = 2)
        val key = parts.firstOrNull()?.trim().orEmpty()
        val optionValue = parts.getOrNull(1)?.trim().orEmpty()
        if (key.isEmpty() || optionValue.isEmpty()) null else key to optionValue
    }.toMap(LinkedHashMap())

internal fun hanimeMpvOptionValues(settings: HanimeMpvSettings): Map<String, String> =
    buildMap {
        put("vo", if (settings.gpuNextRenderer) "gpu-next" else "gpu")
        put("profile", settings.profile)
        put("hwdec", settings.hardwareDecoder)
        put("interpolation", if (settings.interpolation) "yes" else "no")
        put("tscale", if (settings.interpolation) "oversample" else "linear")
        put("video-sync", if (settings.interpolation) "display-resample" else "audio")
        put("cache", "yes")
        put("cache-secs", settings.cacheSeconds.toString())
        put("cache-pause", "no")
        put("vd-lavc-threads", Runtime.getRuntime().availableProcessors().toString())
        put("deband", if (settings.deband) "yes" else "no")
        put("framedrop", if (settings.frameDrop) "vo" else "no")
        put("network-timeout", settings.networkTimeoutSeconds.toString())
        putAll(parseHanimeMpvCustomParameters(settings.customParameters))
        put("tls-verify", "yes")
    }

@Composable
internal fun HanimePlayerSettingsContent() {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences(PLAYBACK_PREFERENCES, Context.MODE_PRIVATE)
    }
    var settings by remember(preferences) { mutableStateOf(readHanimeMpvSettings(context)) }

    fun update(next: HanimeMpvSettings) {
        settings = next
        preferences.edit()
            .putString(KEY_MPV_PROFILE, next.profile)
            .putBoolean(KEY_MPV_GPU_NEXT, next.gpuNextRenderer)
            .putBoolean(KEY_MPV_INTERPOLATION, next.interpolation)
            .putBoolean(KEY_MPV_DEBAND, next.deband)
            .putBoolean(KEY_MPV_FRAME_DROP, next.frameDrop)
            .putString(KEY_MPV_HWDEC, next.hardwareDecoder)
            .putInt(KEY_MPV_CACHE_SECONDS, next.cacheSeconds)
            .putInt(KEY_MPV_NETWORK_TIMEOUT, next.networkTimeoutSeconds)
            .putString(KEY_MPV_CUSTOM_PARAMETERS, next.customParameters)
            .putInt(KEY_KEYFRAME_COUNTDOWN_SECONDS, next.countdownSeconds)
            .putBoolean(KEY_KEYFRAME_COUNTDOWN_PROMPT, next.showCountdownPrompt)
            .putFloat(KEY_DEFAULT_SPEED, next.defaultSpeed)
            .putFloat(KEY_LONG_PRESS_SPEED, next.longPressSpeedMultiplier)
            .putInt(KEY_SLIDE_SENSITIVITY, next.slideSensitivity)
            .putBoolean(KEY_BOTTOM_PROGRESS, next.showBottomProgress)
            .putInt(KEY_MPV_ANIME4K_MODE, next.anime4kMode.preferenceValue)
            .apply()
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(12.dp))
        Text("播放器", style = MaterialTheme.typography.titleMedium)
        HanimePlayerChoice(
            title = "默认播放速度",
            value = settings.defaultSpeed,
            choices = HANIME_PLAYBACK_SPEEDS,
            label = { "${it}x" }
        ) { update(settings.copy(defaultSpeed = it)) }
        HanimePlayerChoice(
            title = "长按加速倍数",
            value = settings.longPressSpeedMultiplier,
            choices = HANIME_LONG_PRESS_SPEEDS,
            label = { "${it}倍" }
        ) { update(settings.copy(longPressSpeedMultiplier = it)) }
        HanimePlayerSlider(
            title = "进度滑动精细度",
            value = settings.slideSensitivity,
            valueRange = 1..9,
            step = 1,
            unit = ""
        ) { update(settings.copy(slideSensitivity = it)) }
        HanimePlayerSwitch("始终显示底部进度", settings.showBottomProgress) {
            update(settings.copy(showBottomProgress = it))
        }
        Text("MPV 画质与解码", style = MaterialTheme.typography.titleSmall)
        val profiles = listOf("fast" to "性能优先", "gpu-hq" to "画质优先")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            profiles.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = settings.profile == value,
                    onClick = { update(settings.copy(profile = value)) },
                    shape = SegmentedButtonDefaults.itemShape(index, profiles.size),
                    label = { Text(label) }
                )
            }
        }
        HanimePlayerChoice(
            title = "Anime4K 画质增强",
            value = settings.anime4kMode,
            choices = HanimeAnime4kMode.entries,
            label = { it.label }
        ) { update(settings.copy(anime4kMode = it)) }
        HanimePlayerChoice(
            title = "硬件解码",
            value = settings.hardwareDecoder,
            choices = HANIME_MPV_DECODERS,
            label = ::hanimeDecoderLabel
        ) { update(settings.copy(hardwareDecoder = it)) }
        HanimePlayerSwitch("GPU Next 渲染", settings.gpuNextRenderer) {
            update(settings.copy(gpuNextRenderer = it))
        }
        HanimePlayerSwitch("插帧", settings.interpolation) {
            update(settings.copy(interpolation = it))
        }
        HanimePlayerSwitch("去色带", settings.deband) {
            update(settings.copy(deband = it))
        }
        HanimePlayerSwitch("允许丢帧以保持音画同步", settings.frameDrop) {
            update(settings.copy(frameDrop = it))
        }
        HanimePlayerSlider(
            title = "预缓存时长",
            value = settings.cacheSeconds,
            valueRange = 10..120,
            step = 5,
            unit = "秒"
        ) { update(settings.copy(cacheSeconds = it)) }
        HanimePlayerSlider(
            title = "网络超时",
            value = settings.networkTimeoutSeconds,
            valueRange = 5..30,
            step = 1,
            unit = "秒"
        ) { update(settings.copy(networkTimeoutSeconds = it)) }
        OutlinedTextField(
            value = settings.customParameters,
            onValueChange = { update(settings.copy(customParameters = it.take(2_000))) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("MPV 自定义参数") },
            placeholder = { Text("scale,bilinear;deband,yes") },
            minLines = 1,
            maxLines = 3
        )

        Spacer(Modifier.height(8.dp))
        Text("关键帧提醒", style = MaterialTheme.typography.titleSmall)
        HanimePlayerSwitch("倒计时显示关键帧提示", settings.showCountdownPrompt) {
            update(settings.copy(showCountdownPrompt = it))
        }
        HanimePlayerSlider(
            title = "提醒提前时间",
            value = settings.countdownSeconds,
            valueRange = 5..30,
            step = 1,
            unit = "秒"
        ) { update(settings.copy(countdownSeconds = it)) }
    }
}

@Composable
private fun <T> HanimePlayerChoice(
    title: String,
    value: T,
    choices: List<T>,
    label: (T) -> String,
    onValueChange: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Column(horizontalAlignment = Alignment.End) {
            OutlinedButton(onClick = { expanded = true }) { Text(label(value)) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(label(option)) },
                        onClick = { expanded = false; onValueChange(option) }
                    )
                }
            }
        }
    }
}

@Composable
private fun HanimePlayerSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = title }
        )
    }
}

@Composable
private fun HanimePlayerSlider(
    title: String,
    value: Int,
    valueRange: IntRange,
    step: Int,
    unit: String,
    onValueChange: (Int) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("$value $unit", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = {
                val offset = (it - valueRange.first).coerceAtLeast(0f)
                onValueChange(
                    (offset / step).roundToInt().times(step).plus(valueRange.first)
                        .coerceAtMost(valueRange.last)
                )
            },
            valueRange = valueRange.first.toFloat()..valueRange.last.toFloat(),
            steps = (valueRange.last - valueRange.first) / step - 1
        )
    }
}

private fun hanimeDecoderLabel(value: String): String = when (value) {
    "auto" -> "自动"
    "mediacodec-copy" -> "硬件解码（兼容）"
    "mediacodec" -> "硬件解码"
    "vulkan-copy" -> "Vulkan 复制"
    "vulkan" -> "Vulkan"
    else -> "软件解码"
}
