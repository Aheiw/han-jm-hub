package app.dualdeck.hanjm.data

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import io.github.jukomu.feature.cbz.CbzDocumentService
import io.github.jukomu.feature.localfile.data.LocalFileRef
import io.github.jukomu.feature.localfile.data.LocalFileRefResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

internal enum class ExportedFileAvailability { UNCHECKED, AVAILABLE, MISSING, INACCESSIBLE, INVALID }

internal data class ExportedChapterFile(
    val id: String,
    val taskId: String,
    val uri: String,
    val name: String,
    val cbz: Boolean,
    val pageCount: Int,
    val createdAt: Long,
    val sizeBytes: Long = 0,
    val availability: ExportedFileAvailability = ExportedFileAvailability.UNCHECKED,
    val checkedAt: Long = 0,
    val error: String? = null,
    val importedChapterId: String? = null
) {
    fun encode(): String = JSONObject()
        .put("id", id).put("taskId", taskId).put("uri", uri).put("name", name)
        .put("cbz", cbz).put("pageCount", pageCount).put("createdAt", createdAt)
        .put("sizeBytes", sizeBytes).put("availability", availability.name)
        .put("checkedAt", checkedAt).put("error", error)
        .put("importedChapterId", importedChapterId).toString()

    companion object {
        fun decode(raw: String): ExportedChapterFile = JSONObject(raw).run {
            ExportedChapterFile(
                getString("id"), getString("taskId"), getString("uri"), getString("name"),
                getBoolean("cbz"), getInt("pageCount"), getLong("createdAt"),
                optLong("sizeBytes"),
                ExportedFileAvailability.valueOf(optString("availability", "UNCHECKED")),
                optLong("checkedAt"),
                optString("error").takeIf { it.isNotBlank() && it != "null" },
                optString("importedChapterId").takeIf { it.isNotBlank() && it != "null" }
            )
        }
    }
}

internal fun retainChapterExportPermission(context: Context, uri: Uri) {
    if (uri.scheme != "content") return
    try {
        context.contentResolver.takePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    } catch (_: SecurityException) {
        // Some providers grant only temporary access; later checks report an expired grant.
    } catch (_: IllegalArgumentException) {
        // The picker/provider may not have granted persistable access for this document.
    } catch (_: UnsupportedOperationException) {
        // Keep the usable transient grant for providers without persistent permissions.
    }
}

internal fun exportedDocumentName(context: Context, uri: Uri, fallback: String): String {
    if (uri.scheme == "file") return uri.path?.let(::File)?.name ?: fallback
    return runCatching {
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf(String::isNotBlank) else null
        }
    }.getOrNull() ?: fallback
}

internal class ExportedChapterFiles(private val context: Context) {
    private val preferences = context.getSharedPreferences("chapter_export_files", 0)
    private val entries = MutableStateFlow(preferences.all.mapNotNull { (id, value) ->
        (value as? String)?.let { runCatching { ExportedChapterFile.decode(it) }.getOrNull() }
            ?.takeIf { it.id == id }
    }.sortedByDescending(ExportedChapterFile::createdAt))
    val files = entries.asStateFlow()

    @Synchronized
    fun record(task: ChapterExportTask, outputs: List<ChapterExportOutput>) {
        outputs.forEachIndexed { index, output ->
            val id = "${task.id}-$index"
            save(ExportedChapterFile(
                id, task.id, output.uri, output.name, task.cbz, output.pageCount, task.createdAt
            ))
        }
    }

    fun get(id: String): ExportedChapterFile? = entries.value.firstOrNull { it.id == id }

    @Synchronized
    fun removeRecord(id: String): Boolean {
        if (get(id) == null) return false
        preferences.edit().remove(id).apply()
        entries.value = entries.value.filterNot { it.id == id }
        return true
    }

    @Synchronized
    fun rememberReadingCopy(id: String, chapterId: String) {
        get(id)?.let { save(it.copy(importedChapterId = chapterId)) }
    }

    suspend fun verify(id: String): ExportedChapterFile {
        val original = checkNotNull(get(id)) { "文件记录不存在" }
        val checked = withContext(Dispatchers.IO) { verifyFile(original) }
        synchronized(this) {
            get(id)?.takeIf { it.uri == original.uri }?.let {
                save(checked.copy(importedChapterId = it.importedChapterId))
            }
        }
        return checked
    }

    suspend fun deleteFile(id: String): Boolean {
        val item = get(id) ?: return false
        withContext(Dispatchers.IO) { deleteExportedChapterDocument(context, Uri.parse(item.uri)) }
        return removeRecord(id)
    }

    @Synchronized
    private fun save(item: ExportedChapterFile) {
        preferences.edit().putString(item.id, item.encode()).apply()
        entries.value = (entries.value.filterNot { it.id == item.id } + item)
            .sortedByDescending(ExportedChapterFile::createdAt)
    }

    private suspend fun verifyFile(item: ExportedChapterFile): ExportedChapterFile {
        currentCoroutineContext().ensureActive()
        val reference = exportedFileReference(Uri.parse(item.uri))
        val checkedAt = System.currentTimeMillis()
        return try {
            val (bytes, pages) = if (item.cbz) {
                val service = CbzDocumentService.getInstance(context)
                try {
                    service.validate(reference, item.pageCount).let { it.fileSize to it.pageCount }
                } finally {
                    service.releaseIndex(reference)
                }
            } else {
                validateExportedPdf(reference, item.pageCount)
            }
            item.copy(sizeBytes = bytes, availability = ExportedFileAvailability.AVAILABLE,
                checkedAt = checkedAt, error = null, pageCount = pages)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val availability = when {
                e is SecurityException -> ExportedFileAvailability.INACCESSIBLE
                e is FileNotFoundException -> ExportedFileAvailability.MISSING
                e is CbzDocumentService.CbzException && e.code == "CBZ_INACCESSIBLE" ->
                    ExportedFileAvailability.INACCESSIBLE
                e is CbzDocumentService.CbzException && e.code == "CBZ_MISSING" ->
                    ExportedFileAvailability.MISSING
                else -> ExportedFileAvailability.INVALID
            }
            item.copy(availability = availability, checkedAt = checkedAt,
                error = when (availability) {
                    ExportedFileAvailability.MISSING -> "文件不存在或已移动"
                    ExportedFileAvailability.INACCESSIBLE -> "文件访问权限已失效，请重新选择文件"
                    else -> e.message?.take(160)?.takeIf(String::isNotBlank) ?: "文件无法读取"
                })
        }
    }

    // JQ-Viewer PdfFileValidator (MIT): validate page count and open every page.
    // Hanjm's minimum Android version already supports PdfRenderer.
    private suspend fun validateExportedPdf(reference: String, expectedPages: Int): Pair<Long, Int> =
        LocalFileRefResolver.openReadDescriptor(context, reference).use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                check(renderer.pageCount > 0) { "PDF 没有可读取页面" }
                check(renderer.pageCount == expectedPages) { "PDF 页数与文件记录不一致" }
                repeat(renderer.pageCount) { index ->
                    currentCoroutineContext().ensureActive()
                    renderer.openPage(index).use { }
                }
                descriptor.statSize.coerceAtLeast(0L) to renderer.pageCount
            }
        }
}

private fun exportedFileReference(uri: Uri): String = when (uri.scheme) {
    "content" -> LocalFileRef.createSafFileRef(uri.toString())
    "file" -> LocalFileRef.createPathFileRef(checkNotNull(uri.path))
    else -> throw IllegalArgumentException("文件位置无效")
}

internal fun deleteExportedChapterDocument(context: Context, uri: Uri) {
    val reference = exportedFileReference(uri)
    if (uri.scheme == "content") {
        // As in JQ's LocalFileManagementService, query failure is not proof of absence.
        LocalFileRefResolver.queryDocument(
            context, uri, DocumentsContract.Document.COLUMN_MIME_TYPE
        ).use { cursor ->
            if (!cursor.moveToFirst()) return
            val mime = cursor.getString(0)
            check(!mime.isNullOrBlank() && mime != DocumentsContract.Document.MIME_TYPE_DIR) {
                "引用指向目录而非文件，不能删除"
            }
        }
        if (!DocumentsContract.deleteDocument(context.contentResolver, uri) &&
            LocalFileRefResolver.exists(context, reference)) {
            throw IOException("文件提供方拒绝删除文件")
        }
        return
    }
    val file = checkNotNull(LocalFileRefResolver.pathFile(reference)).absoluteFile
    val canonical = file.canonicalFile
    val protectedFolders = listOf(
        File(context.filesDir, "chapters"), File(context.filesDir, "videos"),
        File(context.cacheDir, "jm-reader-pages"), File(context.cacheDir, "jm-reader-chapters")
    )
    check(protectedFolders.none { folder ->
        val protected = folder.canonicalFile
        canonical == protected || canonical.path.startsWith(protected.path + File.separator)
    }) { "不能从导出文件列表删除下载或阅读缓存" }
    try {
        check(OsConstants.S_ISREG(LocalFileRefResolver.lstat(file).st_mode)) { "引用不是普通文件" }
        Os.remove(file.absolutePath)
    } catch (_: FileNotFoundException) {
        // Removing a missing file still permits removing its stale record.
    } catch (error: ErrnoException) {
        if (error.errno != OsConstants.ENOENT && error.errno != OsConstants.ENOTDIR) throw error
    }
}
