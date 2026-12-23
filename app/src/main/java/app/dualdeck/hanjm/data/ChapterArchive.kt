package app.dualdeck.hanjm.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import io.github.jukomu.feature.cbz.CbzDocumentService
import io.github.jukomu.feature.localfile.data.LocalFileRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal data class ArchiveReadResult(
    val pageCount: Int,
    val title: String?,
    val series: String?,
    val authors: String?,
    val metadataWarning: String?
)

internal suspend fun importChapterArchive(context: Context, uri: Uri, folder: File): ArchiveReadResult =
    withContext(Dispatchers.IO) {
        check(folder.isDirectory || folder.mkdirs()) { "无法创建漫画目录" }
        val archive = File.createTempFile("comic-archive-", ".cbz", context.cacheDir)
        try {
            checkNotNull(context.contentResolver.openInputStream(uri)) { "无法打开漫画文件" }.use { input ->
                archive.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 1024L * 1024 * 1024) throw IOException("漫画文件超过 1 GB")
                        output.write(buffer, 0, count)
                    }
                }
            }
            ChapterArchive.read(context, archive, folder)
        } finally {
            archive.delete()
        }
    }

internal object ChapterArchive {
    suspend fun read(context: Context, archive: File, folder: File): ArchiveReadResult =
        withContext(Dispatchers.IO) {
            check(folder.isDirectory || folder.mkdirs())
            val service = CbzDocumentService.getInstance(context)
            val reference = LocalFileRef.createPathFileRef(archive.absolutePath)
            try {
                val info = runInterruptible { service.getInfo(reference) }
                if (info.pageCount <= 0) throw IOException("漫画压缩包中没有可读取的图片")
                repeat(info.pageCount) { page ->
                    currentCoroutineContext().ensureActive()
                    val resource = service.openPage(reference, page + 1)
                    val target = File(folder, "$page.page")
                    resource.input.use { input ->
                        target.outputStream().buffered().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var count = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                count += read
                                check(count <= 64L * 1024 * 1024) { "漫画页面超过大小限制" }
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(target.absolutePath, bounds)
                    check(bounds.outWidth > 0 && bounds.outHeight > 0) { "漫画第 ${page + 1} 页不是有效图片" }
                }
                ArchiveReadResult(info.pageCount, info.title, info.series, info.authors, info.metadataWarning)
            } finally {
                service.releaseIndex(reference)
            }
        }
}
