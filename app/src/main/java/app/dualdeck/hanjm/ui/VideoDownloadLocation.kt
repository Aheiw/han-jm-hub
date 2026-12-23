package app.dualdeck.hanjm.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.VideoDownloadDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun VideoDownloadLocationSetting() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember(context) { mutableStateOf(VideoDownloadDirectory.read(context)) }
    var name by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scope.launch {
                failure = null
                runCatching {
                    withContext(Dispatchers.IO) { VideoDownloadDirectory.select(context, uri) }
                }.onSuccess {
                    selected = uri
                }.onFailure {
                    failure = "无法使用这个目录，请重新选择"
                }
            }
        }
    }
    LaunchedEffect(selected) {
        name = selected?.let { VideoDownloadDirectory.name(context, it) }.orEmpty()
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("视频保存位置", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (selected == null) "应用内离线库" else "$name / Hanjm",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { picker.launch(selected) },
                modifier = Modifier.testTag("video-download-directory")
            ) { Icon(Icons.Default.FolderOpen, "选择视频保存目录") }
            if (selected != null) {
                IconButton(onClick = {
                    VideoDownloadDirectory.clear(context)
                    selected = null
                    failure = null
                }) { Icon(Icons.Default.Restore, "恢复应用内保存") }
            }
        }
        failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
