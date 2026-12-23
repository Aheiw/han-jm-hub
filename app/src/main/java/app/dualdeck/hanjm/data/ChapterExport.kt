package app.dualdeck.hanjm.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import io.github.jukomu.feature.export.archive.ArchiveExportPlanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun normalizeChapterExportSelection(selected: List<LocalChapter>): List<LocalChapter> {
    require(selected.isNotEmpty())
    require(selected.all { it.state == Transfer.COMPLETE && it.total > 0 })
    require(selected.map { it.id }.distinct().size == selected.size)
    if (selected.size == 1) return selected

    val albumId = selected.first().albumId?.takeIf(String::isNotBlank)
        ?: throw IllegalArgumentException("合并导出只能选择同一作品的已下载章节")
    require(selected.all { it.albumId == albumId }) {
        "合并导出只能选择同一作品的已下载章节"
    }

    // JQ-Viewer ExportService.normalizeExportChapters (MIT): keep unknown orders in place.
    val numeric = selected.filter { it.sortOrder > 0 }.sortedBy(LocalChapter::sortOrder).iterator()
    return selected.map { if (it.sortOrder > 0) numeric.next() else it }
}

internal class ChapterExport(
    selected: List<LocalChapter>,
    val cbz: Boolean,
    pagesPerPart: Int
) {
    constructor(chapter: LocalChapter, cbz: Boolean, pagesPerPart: Int) :
        this(listOf(chapter), cbz, pagesPerPart)

    val chapters = normalizeChapterExportSelection(selected)
    val totalPages = chapters.sumOf(LocalChapter::total)

    init {
        require(pagesPerPart >= 0)
    }

    private val size = if (pagesPerPart == 0) totalPages else pagesPerPart.coerceAtMost(totalPages)
    val parts = (totalPages - 1) / size + 1
    val mime = if (cbz) "application/vnd.comicbook+zip" else "application/pdf"

    fun name(part: Int = 0): String {
        val first = chapters.first()
        val title = if (chapters.size == 1) {
            first.title
        } else {
            val album = first.albumTitle.orEmpty().ifBlank { "漫画" }
            val firstChapter = first.chapterTitle ?: first.title
            val lastChapter = chapters.last().chapterTitle ?: chapters.last().title
            "$album ${firstChapter}-${lastChapter}"
        }
        val base = title.removeSuffix(".pdf")
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            .trim().take(64).ifBlank { first.id }
        val suffix = if (parts == 1) "" else "-${(part + 1).toString().padStart(3, '0')}"
        return base + suffix + if (cbz) ".cbz" else ".pdf"
    }

    suspend fun write(context: Context, library: OfflineLibrary, destination: Uri) = withContext(Dispatchers.IO) {
        val folder = if (parts == 1) null else checkNotNull(DocumentFile.fromTreeUri(context, destination))
        val files = chapters.flatMap { chapter -> List(chapter.total) { library.file(chapter, it) } }
        check(files.all(File::isFile)) { "章节下载文件不完整" }
        val images = if (cbz) files.map { file ->
            ensureActive()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            check(bounds.outWidth > 0 && bounds.outHeight > 0)
            File("${file.path}.${bounds.outMimeType.substringAfter('/').replace("jpeg", "jpg")}")
        } else emptyList()
        val createdParts = ArrayList<DocumentFile>(parts)
        try {
            repeat(parts) { part ->
                ensureActive()
                val created = folder?.let { checkNotNull(it.createFile(mime, name(part))) }
                if (created != null) createdParts += created
                val uri = created?.uri ?: destination
                checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).buffered().use {
                    writePart(part, it, files, images)
                }
            }
        } catch (e: Exception) {
            // A split export is one user action. If a later volume cannot be
            // created or written, remove every volume created by this action;
            // never touch a pre-existing document with the same name.
            createdParts.asReversed().forEach { document ->
                runCatching { if (document.exists()) document.delete() }
            }
            throw e
        }
    }

    internal suspend fun writePart(part: Int, output: OutputStream, files: List<File>, images: List<File>) {
        require(part in 0 until parts)
        val start = part * size
        val end = minOf(start + size, totalPages)
        if (!cbz) return ChapterPdf.write(end - start, output) { files[start + it] }

        val plannerChapters = chapters.map {
            ArchiveExportPlanner.Chapter(
                it.id,
                it.chapterTitle ?: it.title,
                it.sortOrder,
                it.total
            )
        }
        val first = chapters.first()
        val plan = ArchiveExportPlanner.plan(
            "cbz",
            if (chapters.size > 1) "merged" else "single",
            first.albumId.orEmpty(),
            first.albumTitle.orEmpty(),
            "",
            plannerChapters,
            images,
            start,
            end,
            part + 1,
            parts
        )
        ZipOutputStream(output).use { archive ->
            archive.setLevel(0)
            plan.entries.forEachIndexed { index, entry ->
                currentCoroutineContext().ensureActive()
                archive.putNextEntry(ZipEntry(entry.name))
                files[start + index].inputStream().use { it.copyTo(archive) }
                archive.closeEntry()
            }
            archive.putNextEntry(ZipEntry("ComicInfo.xml"))
            archive.write(plan.comicInfo)
            archive.closeEntry()
        }
    }
}
