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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal const val DEFAULT_CHAPTER_EXPORT_NAME_TEMPLATE = "{title}_{id} {chapterRange}"

private val chapterTemplateVariable = Regex("""\{([A-Za-z]+)\}""")
private val chapterTagCondition = Regex("""\{tag=([^}]+)\}""")
private val invalidExportNameCharacters = Regex("""[\\/:*?"<>|\p{Cntrl}]""")
private val repeatedExportNameSeparators = Regex("""_+""")
private val exportNameExtension = Regex("""\.(pdf|cbz|zip)$""", RegexOption.IGNORE_CASE)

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

internal fun exportChapterRange(chapters: List<LocalChapter>): String {
    val orderCounts = chapters.filter { it.sortOrder > 0 }.groupingBy { it.sortOrder }.eachCount()
    val segments = mutableListOf<String>()
    var rangeStart: Int? = null
    var rangeEnd: Int? = null

    fun flushRange() {
        val start = rangeStart ?: return
        val end = rangeEnd ?: return
        segments += if (start == end) "第${start}话" else "第${start}-${end}话"
        rangeStart = null
        rangeEnd = null
    }

    chapters.forEach { chapter ->
        val order = chapter.sortOrder
        if (order <= 0 || orderCounts[order] != 1) {
            flushRange()
            segments += chapter.chapterTitle?.takeIf(String::isNotBlank)
                ?: chapter.id.ifBlank { "章节" }
        } else if (rangeEnd?.let { order == it + 1 } == true) {
            rangeEnd = order
        } else {
            flushRange()
            rangeStart = order
            rangeEnd = order
        }
    }
    flushRange()
    return segments.joinToString("+")
}

internal fun renderChapterExportNameTemplate(
    template: String,
    chapters: List<LocalChapter>
): String {
    require(chapters.isNotEmpty())
    val first = chapters.first()
    val authors = first.authors.filter(String::isNotBlank)
    val tags = first.tags.filter(String::isNotBlank)
    val title = first.albumTitle?.takeIf(String::isNotBlank)
        ?: first.title.substringBefore(" · ").ifBlank { first.title }
    val chapterName = when {
        first.sortOrder > 0 -> "第${first.sortOrder}话"
        !first.chapterTitle.isNullOrBlank() -> first.chapterTitle
        else -> first.id
    }
    val variables = mapOf(
        "id" to (first.albumId?.takeIf(String::isNotBlank) ?: first.id),
        "title" to title,
        "chapterId" to first.id,
        "chapterName" to chapterName,
        "chapterRange" to exportChapterRange(chapters),
        "index" to first.sortOrder.takeIf { it > 0 }?.toString().orEmpty(),
        "chapterTitle" to first.chapterTitle.orEmpty(),
        "pageCount" to chapters.sumOf(LocalChapter::total).toString(),
        "author" to authors.firstOrNull().orEmpty(),
        "authors" to authors.joinToString("、"),
        "tags" to tags.joinToString("、")
    )
    val withVariables = chapterTemplateVariable.replace(template) { match ->
        variables[match.groupValues[1]] ?: match.value
    }
    return chapterTagCondition.replace(withVariables) { match ->
        val expression = match.groupValues[1].trim()
        val hasOr = '|' in expression
        val hasAnd = '&' in expression
        when {
            expression.isEmpty() || (hasOr && hasAnd) -> ""
            hasOr -> expression.split('|').map(String::trim)
                .filter { it in tags }.joinToString("、")
            hasAnd -> expression.split('&').map(String::trim).let { required ->
                if (required.all { it in tags }) required.joinToString("、") else ""
            }
            expression in tags -> expression
            else -> ""
        }
    }
}

internal fun sanitizeChapterExportBaseName(
    value: String,
    fallback: String,
    maxLength: Int = 64
): String {
    val length = maxLength.coerceAtLeast(1)
    val sanitized = value.trim().replace(exportNameExtension, "")
        .replace(invalidExportNameCharacters, "_")
        .replace(repeatedExportNameSeparators, "_")
        .trim('.', '_', ' ')
        .take(length)
        .trimEnd('.', '_', ' ')
    return sanitized.ifBlank { fallback.take(length) }
}

internal class ChapterExport(
    selected: List<LocalChapter>,
    val cbz: Boolean,
    val pagesPerPart: Int,
    val nameTemplate: String = DEFAULT_CHAPTER_EXPORT_NAME_TEMPLATE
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
        require(part in 0 until parts)
        val suffix = if (parts == 1) "" else "-${(part + 1).toString().padStart(3, '0')}"
        val base = sanitizeChapterExportBaseName(
            renderChapterExportNameTemplate(nameTemplate, chapters),
            chapters.first().id,
            64 - suffix.length
        )
        return base + suffix + if (cbz) ".cbz" else ".pdf"
    }

    internal fun deleteSingleDestination(context: Context, destination: Uri) {
        if (parts != 1) return
        runCatching {
            when (destination.scheme) {
                "content" -> DocumentFile.fromSingleUri(context, destination)?.delete()
                "file" -> destination.path?.let(::File)?.delete()
            }
        }
    }

    suspend fun write(
        context: Context,
        library: OfflineLibrary,
        destination: Uri,
        onWritten: (List<ChapterExportOutput>) -> Unit = {}
    ): List<ChapterExportOutput> = withContext(Dispatchers.IO) {
        val createdParts = ArrayList<DocumentFile>(parts)
        val outputs = ArrayList<ChapterExportOutput>(parts)
        try {
            val folder = if (parts == 1) null
                else checkNotNull(DocumentFile.fromTreeUri(context, destination))
            val files = chapters.flatMap { chapter -> List(chapter.total) { library.file(chapter, it) } }
            check(files.all(File::isFile)) { "章节下载文件不完整" }
            val images = if (cbz) files.map { file ->
                ensureActive()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                check(bounds.outWidth > 0 && bounds.outHeight > 0)
                File("${file.path}.${bounds.outMimeType.substringAfter('/').replace("jpeg", "jpg")}")
            } else emptyList()
            repeat(parts) { part ->
                ensureActive()
                val created = folder?.let { checkNotNull(it.createFile(mime, name(part))) }
                if (created != null) createdParts += created
                val uri = created?.uri ?: destination
                checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).buffered().use {
                    writePart(part, it, files, images)
                }
                outputs += ChapterExportOutput(
                    uri.toString(),
                    created?.name ?: exportedDocumentName(context, uri, name(part)),
                    minOf(size, totalPages - part * size)
                )
            }
            ensureActive()
            onWritten(outputs.toList())
            outputs.toList()
        } catch (e: Exception) {
            // A split export is one user action. If a later volume cannot be
            // created or written, remove every volume created by this action;
            // never touch a pre-existing document with the same name.
            createdParts.asReversed().forEach { document ->
                runCatching { if (document.exists()) document.delete() }
            }
            deleteSingleDestination(context, destination)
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

internal enum class ChapterExportStatus { RUNNING, COMPLETE, FAILED, CANCELED }

internal data class ChapterExportOutput(val uri: String, val name: String, val pageCount: Int)

internal data class ChapterExportTask(
    val id: String,
    val chapters: List<LocalChapter>,
    val cbz: Boolean,
    val pagesPerPart: Int,
    val nameTemplate: String,
    val status: ChapterExportStatus,
    val createdAt: Long,
    val error: String? = null,
    val outputUris: List<String> = emptyList()
) {
    val export: ChapterExport
        get() = ChapterExport(chapters, cbz, pagesPerPart, nameTemplate)

    fun encode(): String = JSONObject()
        .put("id", id)
        .put("chapters", JSONArray().apply { chapters.forEach { put(it.encode()) } })
        .put("cbz", cbz)
        .put("pagesPerPart", pagesPerPart)
        .put("nameTemplate", nameTemplate)
        .put("status", status.name)
        .put("createdAt", createdAt)
        .put("error", error)
        .put("outputUris", JSONArray().apply { outputUris.forEach { put(it) } })
        .toString()

    companion object {
        fun decode(value: String): ChapterExportTask = JSONObject(value).run {
            ChapterExportTask(
                getString("id"),
                getJSONArray("chapters").let { array ->
                    (0 until array.length()).map { LocalChapter.decode(array.getString(it)) }
                },
                getBoolean("cbz"),
                getInt("pagesPerPart"),
                getString("nameTemplate"),
                ChapterExportStatus.valueOf(getString("status")),
                getLong("createdAt"),
                optString("error").takeIf { it.isNotBlank() && it != "null" },
                optJSONArray("outputUris")?.let { uris ->
                    (0 until uris.length()).map { uris.getString(it) }
                }.orEmpty()
            ).also { it.export }
        }
    }
}
