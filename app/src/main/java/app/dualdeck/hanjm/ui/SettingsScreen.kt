package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.JmRepository
import app.dualdeck.hanjm.data.PageByteCacheStats
import kotlinx.coroutines.launch

@Composable
internal fun SettingsScreen(
    modifier: Modifier = Modifier,
    theme: Appearance, dynamic: Boolean, size: FeedSize,
    onTheme: (Appearance) -> Unit, onDynamic: (Boolean) -> Unit, onSize: (FeedSize) -> Unit,
    onClearSiteData: () -> Unit,
    onResetAcknowledgement: () -> Unit
) {
    var confirmClear by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmClearComicCache by remember { mutableStateOf(false) }
    var clearingComicCache by remember { mutableStateOf(false) }
    var comicCacheStats by remember { mutableStateOf<PageByteCacheStats?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(context) {
        comicCacheStats = JmRepository.readerPageCacheStats(context)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Top
    ) {
        Text("设置", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(24.dp))
        Text("外观", style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Appearance.entries.forEachIndexed { index, option ->
                SegmentedButton(theme == option, { onTheme(option) },
                    SegmentedButtonDefaults.itemShape(index, Appearance.entries.size)) { Text(option.title) }
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("系统动态配色", Modifier.weight(1f))
                Switch(dynamic, onDynamic)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("发现与视频卡片大小", style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            FeedSize.entries.forEachIndexed { index, option ->
                SegmentedButton(size == option, { onSize(option) },
                    SegmentedButtonDefaults.itemShape(index, FeedSize.entries.size)) { Text(option.title) }
            }
        }
        Spacer(Modifier.height(16.dp))
        val settings = LocalContext.current.getSharedPreferences("reader_settings", 0)
        var personal by remember { mutableStateOf(settings.getBoolean("personal", true)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("登录后个性化推荐", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(personal, {
                personal = it
                settings.edit().putBoolean("personal", it).apply()
            }, Modifier.testTag("personal-discovery"))
        }
        if (personal) InterestSettings()
        val playbackSettings = remember(context) { context.getSharedPreferences("playback", 0) }
        var autoNextEpisode by remember(context) {
            mutableStateOf(playbackSettings.getBoolean("auto_next_episode", true))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("视频自动播放下一集", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(autoNextEpisode, {
                autoNextEpisode = it
                playbackSettings.edit().putBoolean("auto_next_episode", it).apply()
            })
        }
        var autoPictureInPicture by remember(context) {
            mutableStateOf(playbackSettings.getBoolean(KEY_ALLOW_PIP_MODE, true))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("播放时自动进入画中画", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(
                autoPictureInPicture,
                {
                    autoPictureInPicture = it
                    playbackSettings.edit().putBoolean(KEY_ALLOW_PIP_MODE, it).apply()
                },
                Modifier.testTag("allow-pip-mode")
            )
        }
        HanimePlayerSettingsContent()
        VideoDownloadLocationSetting()
        HanimeDownloadSettingsContent()
        var volume by remember { mutableStateOf(settings.getBoolean("volume", false)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("阅读时用音量键翻页", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(checked = volume, onCheckedChange = {
                volume = it
                settings.edit().putBoolean("volume", it).apply()
            })
        }
        SearchHistorySetting()
        Spacer(Modifier.height(24.dp))
        Text("漫画阅读缓存", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            comicCacheStats?.let {
                "自动缓存 ${formatPageCacheBytes(it.usedBytes)} / ${formatPageCacheBytes(it.maxBytes)}"
            } ?: "正在读取缓存用量…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "只清理自动缓存的阅读页面，不影响已下载章节。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = { confirmClearComicCache = true },
            enabled = !clearingComicCache && (comicCacheStats?.usedBytes ?: 0L) > 0L
        ) {
            Text(if (clearingComicCache) "正在清理…" else "清理漫画阅读缓存")
        }
        Spacer(Modifier.height(24.dp))
        Text("Hanime 网站数据", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "清除视频播放进度、网页缓存、Cookie、历史记录和网页存储。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = { confirmClear = true }) {
            Text("清除网站数据")
        }
        Spacer(Modifier.height(28.dp))
        Text("内容访问声明", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "自我声明仅存于本机，可在此重置。应用不会验证身份或年龄。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = { confirmReset = true }) {
            Text("重置成年声明")
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清除网站数据？") },
            text = { Text("这会退出网站登录状态，但不会影响系统浏览器中的数据。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearSiteData()
                        confirmClear = false
                    }
                ) { Text("清除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            }
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("重置成年声明？") },
            text = { Text("重置后将返回内容访问提示页。") },
            confirmButton = {
                TextButton(onClick = onResetAcknowledgement) { Text("重置") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("取消") }
            }
        )
    }

    if (confirmClearComicCache) {
        AlertDialog(
            onDismissRequest = { confirmClearComicCache = false },
            title = { Text("清理漫画阅读缓存？") },
            text = { Text("清理后，已缓存页面会在下次阅读时重新下载。已下载的章节不会受影响。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearComicCache = false
                        clearingComicCache = true
                        scope.launch {
                            JmRepository.clearReaderPageCache(context)
                            comicCacheStats = JmRepository.readerPageCacheStats(context)
                            clearingComicCache = false
                        }
                    }
                ) { Text("清理") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearComicCache = false }) { Text("取消") }
            }
        )
    }
}

private fun formatPageCacheBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
