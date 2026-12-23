package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.HANIME_DOWNLOAD_SPEED_LIMITS
import app.dualdeck.hanjm.data.OfflineLibrary
import app.dualdeck.hanjm.data.videoDownloadSpeedLabel
import kotlin.math.roundToInt

@Composable
internal fun HanimeDownloadSettingsContent() {
    val context = LocalContext.current
    val library = remember(context) { OfflineLibrary.get(context) }
    var settings by remember(library) { mutableStateOf(library.videoDownloadSettings()) }

    fun update(transform: (app.dualdeck.hanjm.data.HanimeDownloadSettings) ->
        app.dualdeck.hanjm.data.HanimeDownloadSettings) {
        settings = transform(settings).normalized()
        library.updateVideoDownloadSettings(settings)
    }

    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(20.dp))
        Text("视频下载", style = MaterialTheme.typography.titleMedium)
        Text("同时下载数量：${settings.maxParallelVideos}", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = settings.maxParallelVideos.toFloat(),
            onValueChange = { value -> update { it.copy(maxParallelVideos = value.roundToInt()) } },
            valueRange = 1f..10f,
            steps = 8,
            modifier = Modifier.testTag("video-download-parallelism")
        )
        Text("速度上限：${videoDownloadSpeedLabel(settings.speedLimitIndex)}",
            style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = settings.speedLimitIndex.toFloat(),
            onValueChange = { value -> update { it.copy(speedLimitIndex = value.roundToInt()) } },
            valueRange = 0f..(HANIME_DOWNLOAD_SPEED_LIMITS.lastIndex).toFloat(),
            steps = HANIME_DOWNLOAD_SPEED_LIMITS.size - 2,
            modifier = Modifier.testTag("video-download-speed-limit")
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("按剧集自动分组", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(
                settings.autoGroupBySeries,
                { enabled -> update { it.copy(autoGroupBySeries = enabled) } },
                Modifier.testTag("video-download-auto-group")
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("新建下载分组时折叠", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(
                settings.collapseNewGroups,
                { enabled -> update { it.copy(collapseNewGroups = enabled) } },
                Modifier.testTag("video-download-collapse-groups")
            )
        }
    }
}
