/*
 * Directory permissions, app-owned folders and video naming adapted from
 * Han1meViewer SafFileManager.kt and HFileManager.kt, Apache-2.0.
 * Source revision: 4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122.
 */
package app.dualdeck.hanjm.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URI

internal enum class VideoFileSaveStatus { WAITING, SAVING, COMPLETE, FAILED }

internal const val REMOVED_VIDEO_FILE_SAVE_PREFIX = "removed:"

internal fun recoverRemovedVideoFileSaves(context: Context) {
    val preferences = context.getSharedPreferences("video_file_saves", Context.MODE_PRIVATE)
    val removed = preferences.all.filter { (key, value) ->
        key.startsWith(REMOVED_VIDEO_FILE_SAVE_PREFIX) && value == true
    }.keys
    if (removed.isEmpty()) return
    removed.forEach { key ->
        recoverRemovedVideoFileSave(context, key.removePrefix(REMOVED_VIDEO_FILE_SAVE_PREFIX))
    }
    VideoDownloadDirectory.releaseUnusedPermissions(context)
}

internal fun recoverRemovedVideoFileSave(context: Context, id: String): Boolean {
    val preferences = context.getSharedPreferences("video_file_saves", Context.MODE_PRIVATE)
    val marker = REMOVED_VIDEO_FILE_SAVE_PREFIX + id
    if (!preferences.getBoolean(marker, false)) return true
    val raw = preferences.getString(id, null)
    if (raw != null) {
        val destination = runCatching { VideoFileSave.decode(raw) }.getOrNull() ?: return false
        // Keep the destination and its permission until a killed copy's partial file is gone.
        val cleaned = runCatching {
            val root = DocumentFile.fromTreeUri(context, Uri.parse(destination.directoryUri))
                ?: throw IOException("保存目录不可用")
            check(root.isDirectory && root.canWrite())
            val appFolder = root.findFile("Hanjm") ?: return@runCatching
            check(appFolder.isDirectory)
            val folder = appFolder.findFile(videoDownloadTaskDirectory(id)) ?: return@runCatching
            check(folder.isDirectory)
            folder.listFiles().filter {
                isVideoDownloadTemporaryFile(it.name.orEmpty(), destination.fileName)
            }.forEach {
                check(it.isFile && it.delete()) { "无法清理上次保存的临时文件" }
            }
        }.isSuccess
        if (!cleaned) return false
    }
    return preferences.edit().remove(marker).remove(id).commit()
}

internal data class VideoFileSave(
    val directoryUri: String,
    val fileName: String,
    val mime: String,
    val status: VideoFileSaveStatus = VideoFileSaveStatus.WAITING,
    val outputUri: String? = null,
    val failure: String? = null
) {
    fun encode(): String = JSONObject()
        .put("directoryUri", directoryUri)
        .put("fileName", fileName)
        .put("mime", mime)
        .put("status", status.name)
        .put("outputUri", outputUri)
        .put("failure", failure)
        .toString()

    companion object {
        fun decode(value: String): VideoFileSave = JSONObject(value).run {
            val status = VideoFileSaveStatus.valueOf(getString("status"))
            VideoFileSave(
                directoryUri = getString("directoryUri"),
                fileName = getString("fileName"),
                mime = getString("mime"),
                status = if (status == VideoFileSaveStatus.SAVING) VideoFileSaveStatus.WAITING else status,
                outputUri = optString("outputUri").takeUnless { it.isBlank() || it == "null" },
                failure = optString("failure").takeUnless { it.isBlank() || it == "null" }
            )
        }
    }
}

internal object VideoDownloadDirectory {
    private const val PREFERENCES = "video_download_directory"
    private const val KEY_URI = "tree_uri"
    private const val OWNED_PERMISSION_PREFIX = "owned_permission:"
    private const val PERMISSION_FLAGS =
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    fun read(context: Context): Uri? =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(KEY_URI, null)
            ?.let(Uri::parse)

    @Synchronized
    fun select(context: Context, uri: Uri) {
        require(uri.scheme == "content" && DocumentsContract.isTreeUri(uri))
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val permissionKey = OWNED_PERMISSION_PREFIX + uri
        val before = persistedFlags(context, uri)
        context.contentResolver.takePersistableUriPermission(uri, PERMISSION_FLAGS)
        // Pre-existing access may belong to another feature.
        val owned = videoDirectoryOwnedPermissionFlags(
            preferences.getInt(permissionKey, 0), before, PERMISSION_FLAGS
        )
        preferences.edit().putInt(permissionKey, owned).apply()
        try {
            val folder = checkNotNull(DocumentFile.fromTreeUri(context, uri))
            check(folder.isDirectory && folder.canWrite())
            preferences.edit().putString(KEY_URI, uri.toString()).apply()
        } finally {
            releaseUnusedPermissions(context)
        }
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().remove(KEY_URI).apply()
        releaseUnusedPermissions(context)
    }

    @Synchronized
    fun releaseUnusedPermissions(context: Context) {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val selected = preferences.getString(KEY_URI, null)
        val fileSaves = context.getSharedPreferences("video_file_saves", Context.MODE_PRIVATE).all
        val pending = fileSaves.mapNotNull { (id, raw) ->
                (raw as? String)?.let { runCatching { VideoFileSave.decode(it) }.getOrNull() }
                    ?.takeIf {
                        it.status != VideoFileSaveStatus.COMPLETE ||
                            fileSaves[REMOVED_VIDEO_FILE_SAVE_PREFIX + id] == true
                    }
            }
            .map { it.directoryUri }.toSet()
        preferences.all.filterKeys { it.startsWith(OWNED_PERMISSION_PREFIX) }.forEach { (key, raw) ->
            val uriString = key.removePrefix(OWNED_PERMISSION_PREFIX)
            val uri = Uri.parse(uriString)
            val owned = raw as? Int ?: return@forEach
            val persisted = persistedFlags(context, uri)
            val release = videoDirectoryPermissionReleaseFlags(
                owned, persisted, uriString == selected, uriString in pending
            )
            if (release != 0) {
                try {
                    context.contentResolver.releasePersistableUriPermission(uri, release)
                } catch (_: SecurityException) {
                    return@forEach
                }
            }
            if (release != 0 || owned and persisted == 0) {
                preferences.edit().remove(key).apply()
            }
        }
    }

    private fun persistedFlags(context: Context, uri: Uri): Int =
        context.contentResolver.persistedUriPermissions.firstOrNull { it.uri == uri }?.let {
            (if (it.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                (if (it.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        } ?: 0

    suspend fun name(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        runCatching { DocumentFile.fromTreeUri(context, uri)?.name }.getOrNull()
            ?: uri.lastPathSegment.orEmpty()
    }
}

internal fun videoDirectoryOwnedPermissionFlags(
    alreadyOwned: Int, previouslyPersisted: Int, requested: Int
): Int = alreadyOwned or (requested and previouslyPersisted.inv())

internal fun videoDirectoryPermissionReleaseFlags(
    owned: Int, persisted: Int, selected: Boolean, usedByPendingSave: Boolean
): Int = if (selected || usedByPendingSave) 0 else owned and persisted

internal fun isSegmentedVideo(mime: String?, url: String): Boolean {
    val contentType = mime.orEmpty().substringBefore(';').lowercase()
    val path = runCatching { URI(url).path.orEmpty() }.getOrDefault("")
    return contentType.contains("mpegurl") || contentType == "application/dash+xml" ||
        path.endsWith(".m3u8", ignoreCase = true) || path.endsWith(".mpd", ignoreCase = true)
}

internal fun videoDownloadFileName(title: String, quality: String, mime: String): String {
    val extension = when (mime.substringBefore(';').lowercase()) {
        "video/mpeg" -> "mpeg"
        "video/x-msvideo" -> "avi"
        "video/3gpp" -> "3gp"
        "video/3gpp2" -> "3g2"
        "video/ogg" -> "ogv"
        "video/mp2t" -> "ts"
        "video/webm" -> "webm"
        else -> "mp4"
    }
    val illegalCharacters = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    val cleanTitle = title.replace(illegalCharacters, "_").trim().take(150).ifBlank { "Video" }
    val cleanQuality = quality.replace(illegalCharacters, "_").trim().take(24)
    return "$cleanTitle${if (cleanQuality.isBlank()) "" else "_$cleanQuality"}.$extension"
}

internal fun isVideoDownloadTemporaryFile(name: String, fileName: String): Boolean {
    val temporaryName = "$fileName.part"
    return name == temporaryName || name.startsWith("$temporaryName.")
}

private fun videoDownloadTaskDirectory(id: String): String =
    id.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(100).also { check(it.isNotBlank()) }

internal fun availableVideoDownloadFileName(fileName: String, existingNames: Set<String>): String {
    fun exists(value: String) = existingNames.any { it.equals(value, ignoreCase = true) }
    if (!exists(fileName)) return fileName
    val extensionIndex = fileName.lastIndexOf('.').takeIf { it > 0 } ?: fileName.length
    val title = fileName.substring(0, extensionIndex)
    val extension = fileName.substring(extensionIndex)
    var number = 2
    while (true) {
        val candidate = "$title ($number)$extension"
        if (!exists(candidate)) return candidate
        number++
    }
}

internal suspend fun copyCachedVideo(
    context: Context,
    source: DataSource.Factory,
    download: Download,
    outputUri: Uri
): Long = withContext(Dispatchers.IO) {
    check(download.state == Download.STATE_COMPLETED)
    check(!isSegmentedVideo(download.request.mimeType, download.request.uri.toString()))
    val dataSource = source.createDataSource()
    try {
        val expected = dataSource.open(
            DataSpec.Builder().setUri(download.request.uri)
                .setKey(download.request.customCacheKey).build()
        )
        val output = context.contentResolver.openOutputStream(outputUri, "wt")
            ?: throw IOException("无法写入所选目录")
        val written = output.use { stream ->
            val buffer = ByteArray(64 * 1024)
            var length = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = dataSource.read(buffer, 0, buffer.size)
                if (count == C.RESULT_END_OF_INPUT) break
                if (count > 0) {
                    stream.write(buffer, 0, count)
                    length += count
                }
            }
            stream.flush()
            length
        }
        check(written > 0L && (expected == C.LENGTH_UNSET.toLong() || expected == written)) {
            "离线视频文件不完整"
        }
        written
    } finally {
        dataSource.close()
    }
}

internal suspend fun saveCachedVideoToDirectory(
    context: Context,
    source: DataSource.Factory,
    download: Download,
    destination: VideoFileSave
): Uri = withContext(Dispatchers.IO) {
    val root = DocumentFile.fromTreeUri(context, Uri.parse(destination.directoryUri))
        ?: throw IOException("保存目录不可用，请重新选择")
    check(root.isDirectory && root.canWrite()) { "没有保存目录的写入权限" }
    val appFolder = root.findFile("Hanjm") ?: root.createDirectory("Hanjm")
    checkNotNull(appFolder).also { check(it.isDirectory) }
    val id = videoDownloadTaskDirectory(download.request.id)
    val folder = appFolder.findFile(id) ?: appFolder.createDirectory(id)
    checkNotNull(folder).also { check(it.isDirectory) }
    if (appFolder.findFile(".nomedia") == null) {
        appFolder.createFile("application/octet-stream", ".nomedia")
    }
    folder.listFiles().filter {
        isVideoDownloadTemporaryFile(it.name.orEmpty(), destination.fileName)
    }.forEach { check(it.delete()) { "无法清理上次保存的临时文件" } }
    val document = folder.createFile(destination.mime, "${destination.fileName}.part")
        ?: throw IOException("无法创建视频文件")
    var complete = false
    try {
        copyCachedVideo(context, source, download, document.uri)
        currentCoroutineContext().ensureActive()
        val fileName = availableVideoDownloadFileName(
            destination.fileName,
            folder.listFiles().mapNotNull { it.name }.toSet()
        )
        check(document.renameTo(fileName)) { "视频已复制，但重命名失败" }
        check(document.exists() && !document.name.isNullOrBlank()) { "视频已复制，但无法读取保存结果" }
        complete = true
        document.uri
    } finally {
        if (!complete) runCatching { document.delete() }
    }
}
