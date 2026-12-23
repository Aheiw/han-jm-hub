/*
 * Page previews adapted from JQ-Viewer's PreviewAllPage and usePreviewBatches at
 * 6caecd109aa9c0bfdc47ff4c08a2351015ee376d (MIT).
 */
package app.dualdeck.hanjm.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

private val readerThumbnailPermits = Semaphore(2)

internal suspend fun readerOfflineThumbnail(file: File, requestedWidth: Int): Bitmap =
    withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val width = requestedWidth.coerceAtLeast(1)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width ||
            bounds.outHeight.toLong() / sample * (bounds.outWidth / sample) > 2_000_000
        ) {
            sample *= 2
        }
        checkNotNull(BitmapFactory.decodeFile(
            file.path, BitmapFactory.Options().apply { inSampleSize = sample }
        )) { "Page thumbnail unavailable" }
    }

@Composable
internal fun ReaderThumbnailDialog(
    chapterKey: Any,
    pageCount: Int,
    currentPage: Int,
    loadPage: suspend (Int, Int) -> Bitmap,
    onJumpToPage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("页面预览") },
        text = {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(80.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(pageCount, key = { it }) { index ->
                    Surface(
                        onClick = {
                            onJumpToPage(index)
                            onDismiss()
                        },
                        border = if (index == currentPage) {
                            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                        } else null,
                        modifier = Modifier.semantics {
                            contentDescription = "预览第 ${index + 1} 页"
                        }
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            ReaderThumbnail(chapterKey, index, loadPage)
                            Text(
                                "${index + 1}",
                                Modifier.padding(4.dp),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun ReaderThumbnail(
    chapterKey: Any,
    index: Int,
    loadPage: suspend (Int, Int) -> Bitmap
) {
    val currentLoadPage by rememberUpdatedState(loadPage)
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().aspectRatio(0.65f),
        contentAlignment = Alignment.Center
    ) {
        val requestedWidth = with(LocalDensity.current) { maxWidth.roundToPx() }.coerceIn(1, 360)
        var bitmap by remember(chapterKey, index, requestedWidth) { mutableStateOf<Bitmap?>(null) }
        var failed by remember(chapterKey, index, requestedWidth) { mutableStateOf(false) }
        LaunchedEffect(chapterKey, index, requestedWidth) {
            try {
                bitmap = readerThumbnailPermits.withPermit { currentLoadPage(index, requestedWidth) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
        when {
            bitmap != null -> Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
            failed -> Text("暂无预览", style = MaterialTheme.typography.labelSmall)
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
}
