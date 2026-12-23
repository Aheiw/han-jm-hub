/*
 * Native uploading preview adapted from Han1meViewer CreatorCenter navigation
 * at 4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122, Apache-2.0.
 */
package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.exoplayer.ExoPlayer
import app.dualdeck.hanjm.data.HanimeRepository
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.HanimeVideoSource
import kotlinx.coroutines.CancellationException

@Composable
internal fun HanimeUploadingPreview(
    repository: HanimeRepository,
    owner: String,
    item: HanimeVideoItem,
    player: ExoPlayer,
    modifier: Modifier = Modifier,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val code = "uploading:$owner:${item.videoCode}"
    var generation by remember(owner, item.videoCode) { mutableIntStateOf(0) }
    var verified by remember(owner, item.videoCode) { mutableStateOf(false) }
    var failure by remember(owner, item.videoCode) { mutableStateOf<String?>(null) }
    var mpv by remember(owner, item.videoCode) {
        mutableStateOf(context.getSharedPreferences("playback", 0).getBoolean("mpv", false))
    }
    var speed by remember(owner, item.videoCode) { mutableFloatStateOf(1f) }
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> generation++
                Lifecycle.Event.ON_PAUSE -> {
                    verified = false
                    player.pause()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.pause()
            player.clearMediaItems()
        }
    }
    LaunchedEffect(owner, item.videoCode, generation) {
        verified = false
        failure = null
        player.pause()
        player.clearMediaItems()
        try {
            check(repository.profileId() == owner) { "登录状态已变更，请返回列表" }
            check(item.remoteVideoUrl != null) { "此影片暂不可预览" }
            verified = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: "无法核对当前账号，请稍后重试"
        }
    }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回审核中列表") }
            Text(
                if (verified) item.title else "审核中预览",
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(onClick = { generation++ }) { Icon(Icons.Default.Refresh, "重新核对预览") }
        }
        if (verified) {
            val source = HanimeVideoSource("原始文件", checkNotNull(item.remoteVideoUrl), null)
            key(code, generation, mpv) {
                if (mpv) {
                    MpvPlayer(
                        source.url, code, speed,
                        onFailure = { failure = "预览播放失败，请稍后刷新列表" }
                    ) { mpv = false }
                } else {
                    HanimePlayerSurface(player, source, code, onFailure = { failure = it })
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SpeedSelector(player) { speed = it }
                TextButton(onClick = { player.pause(); mpv = !mpv }) {
                    Text(if (mpv) "备用播放" else "默认播放")
                }
            }
            Text(item.reviewStatus.orEmpty(), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        } else if (failure == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        failure?.let {
            Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        }
    }
}
