/*
 * Crop interaction adapted from Han1meViewer AvatarCropScreen at
 * 4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122, Apache-2.0.
 */
package app.dualdeck.hanjm.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.exifinterface.media.ExifInterface
import cn.mucute.compose.avatar.cropper.AvatarCropper
import cn.mucute.compose.avatar.cropper.CropShape
import cn.mucute.compose.avatar.cropper.CropState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.ceil
import kotlin.math.sqrt

private const val MAX_AVATAR_EDGE = 4096
private const val MAX_AVATAR_PIXELS = 12_000_000L

@Composable
internal fun HanimeAvatarCrop(
    source: Uri,
    onDismiss: () -> Unit,
    onCropped: (ByteArray) -> Unit,
    initialImage: ImageBitmap? = null
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val cropState = remember(source) { CropState(CropShape.Square) }
    var image by remember(source, initialImage) { mutableStateOf(initialImage) }
    var loadError by remember(source) { mutableStateOf<String?>(null) }
    var processing by remember(source) { mutableStateOf(false) }

    LaunchedEffect(source, initialImage) {
        if (initialImage != null) return@LaunchedEffect
        try {
            image = withContext(Dispatchers.IO) { decodeAvatar(context, source) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadError = "无法读取这张图片"
        }
    }

    Dialog(
        onDismissRequest = { if (!processing) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .testTag("hanime-avatar-crop-screen")
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("裁剪头像", style = MaterialTheme.typography.titleLarge)
                Text("双指缩放并拖动", style = MaterialTheme.typography.bodySmall)
            }
            Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                when {
                    image != null -> AvatarCropper(
                        imageBitmap = checkNotNull(image),
                        state = cropState,
                        shape = CropShape.Square,
                        modifier = Modifier.aspectRatio(1f).fillMaxSize().testTag("hanime-avatar-cropper"),
                        backgroundColor = MaterialTheme.colorScheme.surface
                    )
                    loadError != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(loadError!!, color = MaterialTheme.colorScheme.error)
                    }
                    else -> CircularProgressIndicator()
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    enabled = !processing,
                    modifier = Modifier.testTag("hanime-avatar-crop-cancel"),
                    onClick = onDismiss
                ) { Text("取消裁剪") }
                Button(
                    enabled = image != null && !processing,
                    modifier = Modifier.testTag("hanime-avatar-crop-confirm"),
                    onClick = {
                        val bitmap = image ?: return@Button
                        processing = true
                        scope.launch {
                            try {
                                val cropped = cropState.crop(bitmap)
                                    ?: error("裁剪区域尚未准备好")
                                val bytes = withContext(Dispatchers.Default) {
                                    val output = ByteArrayOutputStream()
                                    check(cropped.asAndroidBitmap().compress(
                                        Bitmap.CompressFormat.JPEG, 90, output
                                    ))
                                    output.toByteArray()
                                }
                                onCropped(bytes)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                loadError = "裁剪失败，请重试"
                                processing = false
                            }
                        }
                    }
                ) { Text(if (processing) "处理中" else "确认裁剪") }
            }
        }
    }
}

internal fun avatarDecodeSampleSize(width: Int, height: Int): Int {
    require(width > 0 && height > 0)
    val edgeRatio = maxOf(width.toDouble() / MAX_AVATAR_EDGE, height.toDouble() / MAX_AVATAR_EDGE)
    val pixelRatio = sqrt(width.toDouble() * height / MAX_AVATAR_PIXELS)
    val required = ceil(maxOf(1.0, edgeRatio, pixelRatio)).toInt()
    var sample = 1
    while (sample < required && sample <= Int.MAX_VALUE / 2) sample *= 2
    return sample
}

internal fun decodeAvatar(
    context: Context,
    uri: Uri,
    openInputStream: () -> InputStream? = { context.contentResolver.openInputStream(uri) }
): ImageBitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val boundsStream = openInputStream() ?: error("无法打开图片")
    boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "图片格式无法识别" }

    val options = BitmapFactory.Options().apply {
        inSampleSize = avatarDecodeSampleSize(bounds.outWidth, bounds.outHeight)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bitmap = openInputStream()?.use {
        BitmapFactory.decodeStream(it, null, options)
    } ?: error("图片解码失败")
    val orientation = openInputStream()?.use {
        ExifInterface(it).let { exif -> exif.rotationDegrees to exif.isFlipped }
    } ?: (0 to false)
    if (orientation.first == 0 && !orientation.second) return bitmap.asImageBitmap()

    val matrix = Matrix().apply {
        if (orientation.first != 0) postRotate(orientation.first.toFloat())
        if (orientation.second) postScale(-1f, 1f)
    }
    val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (oriented !== bitmap) bitmap.recycle()
    return oriented.asImageBitmap()
}
