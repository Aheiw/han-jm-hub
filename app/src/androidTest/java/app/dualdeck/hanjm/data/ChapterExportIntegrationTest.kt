package app.dualdeck.hanjm.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jukomu.feature.export.archive.ComicInfoCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.math.abs

class ChapterExportIntegrationTest {
    @Test
    fun mergesChaptersInSourceOrderAndKeepsCbzBookmarksAcrossVolumes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val base = "96${System.currentTimeMillis()}"
        val first = LocalChapter(
            "${base}1", "Fixture - Chapter 1", 2, 2, Transfer.COMPLETE,
            base, "Fixture", "Chapter 1", 1
        )
        val second = LocalChapter(
            "${base}2", "Fixture - Chapter 2", 2, 2, Transfer.COMPLETE,
            base, "Fixture", "Chapter 2", 2
        )
        val library = OfflineLibrary(context)
        val chapters = listOf(first, second)
        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        val bytes = colors.map(::png)
        val files = chapters.flatMap { chapter ->
            List(chapter.total) { index -> library.file(chapter, index) }
        }
        val archive = File.createTempFile("hanjm-merged-", ".cbz", context.cacheDir)
        val pdf = File.createTempFile("hanjm-merged-", ".pdf", context.cacheDir)
        try {
            files.forEachIndexed { index, file ->
                check(file.parentFile!!.mkdirs() || file.parentFile!!.isDirectory)
                file.writeBytes(bytes[index])
            }
            val export = ChapterExport(listOf(second, first), true, 0)
            assertEquals(chapters, export.chapters)
            assertEquals(4, export.totalPages)
            export.write(context, library, Uri.fromFile(archive))
            val entries = archive.inputStream().use { archiveEntries(it.readBytes()) }
            assertEquals(5, entries.size)
            bytes.forEachIndexed { index, expected ->
                assertArrayEquals(expected, entries["${(index + 1).toString().padStart(4, '0')}.png"])
            }
            val info = ComicInfoCodec.parse(entries.getValue("ComicInfo.xml"))
            assertEquals("Fixture", info.series)
            assertEquals("1 - 2", info.number)
            assertEquals(4, info.pageCount)
            assertEquals(listOf("Chapter 1", null, "Chapter 2", null), info.pages.map { it.bookmark })

            val split = ChapterExport(listOf(second, first), true, 3)
            assertEquals(2, split.parts)
            val images = files.map { File("${it.path}.png") }
            repeat(split.parts) { part ->
                val stream = ByteArrayOutputStream()
                split.writePart(part, stream, files, images)
                val volume = archiveEntries(stream.toByteArray())
                val volumeInfo = ComicInfoCodec.parse(volume.getValue("ComicInfo.xml"))
                assertEquals(part + 1, volumeInfo.volume)
                assertEquals(2, volumeInfo.count)
                if (part == 0) {
                    assertEquals(3, volumeInfo.pageCount)
                    assertEquals(listOf("Chapter 1", null, "Chapter 2"), volumeInfo.pages.map { it.bookmark })
                    assertArrayEquals(bytes[2], volume["0003.png"])
                } else {
                    assertEquals(1, volumeInfo.pageCount)
                    assertEquals("2", volumeInfo.number)
                    assertEquals(listOf<String?>(null), volumeInfo.pages.map { it.bookmark })
                    assertArrayEquals(bytes[3], volume["0001.png"])
                }
            }

            ChapterExport(listOf(second, first), false, 0)
                .write(context, library, Uri.fromFile(pdf))
            assertPdfColors(pdf, colors)
            val splitPdf = ChapterExport(listOf(second, first), false, 3)
            repeat(splitPdf.parts) { part ->
                pdf.outputStream().use { splitPdf.writePart(part, it, files, emptyList()) }
                assertPdfColors(pdf, if (part == 0) colors.take(3) else colors.takeLast(1))
            }
        } finally {
            archive.delete()
            pdf.delete()
            files.mapNotNull { it.parentFile }.distinct().forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun existingDownloadsKeepFilesAndGainMetadataWithoutDownloadingAgain() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "95${System.currentTimeMillis()}"
        val legacy = LocalChapter.decode(
            """{"id":"$id","title":"Downloaded fixture","total":2,"count":2,"state":"COMPLETE"}"""
        )
        assertNull(legacy.albumId)
        assertEquals(0, legacy.sortOrder)
        val prefs = context.getSharedPreferences("offline_chapters", 0)
        check(prefs.edit().putString(id, legacy.encode()).commit())
        val library = OfflineLibrary(context, pages = { throw AssertionError("Must not download again") })
        val file = library.file(legacy, 0)
        val bytes = png(Color.MAGENTA)
        try {
            check(file.parentFile!!.mkdirs() || file.parentFile!!.isDirectory)
            file.writeBytes(bytes)
            val enriched = legacy.copy(
                albumId = "12345", albumTitle = "Fixture", chapterTitle = "Chapter 3", sortOrder = 3
            )
            withContext(Dispatchers.Main) { library.enqueue(enriched) }
            assertEquals(enriched, library.chapters.value.single { it.id == id })
            assertEquals(enriched, OfflineLibrary(context).chapters.value.single { it.id == id })
            assertArrayEquals(bytes, file.readBytes())
        } finally {
            check(prefs.edit().remove(id).commit())
            file.parentFile?.deleteRecursively()
        }
    }

    private fun archiveEntries(bytes: ByteArray): Map<String, ByteArray> =
        ZipInputStream(bytes.inputStream()).use { archive ->
            buildMap {
                while (true) {
                    val entry = archive.nextEntry ?: break
                    put(entry.name, archive.readBytes())
                }
            }
        }

    private fun assertPdfColors(file: File, colors: List<Int>) {
        PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
            assertEquals(colors.size, renderer.pageCount)
            colors.forEachIndexed { index, color ->
                renderer.openPage(index).use { page ->
                    val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                    try {
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val actual = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
                        assertTrue(abs(Color.red(color) - Color.red(actual)) <= 5)
                        assertTrue(abs(Color.green(color) - Color.green(actual)) <= 5)
                        assertTrue(abs(Color.blue(color) - Color.blue(actual)) <= 5)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(100, 120, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(color)
            return ByteArrayOutputStream().also {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }
}
