package app.dualdeck.hanjm.data

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ChapterArchiveTest {
    @Test
    fun importsCbzPagesInNaturalOrderAndReadsComicInfo() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "archive-test-${System.nanoTime()}")
        val archive = File(root, "fixture.cbz")
        val pages = File(root, "pages")
        check(root.mkdirs())
        val first = png(Color.RED)
        val second = png(Color.BLUE)
        try {
            ZipOutputStream(archive.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("10.png"))
                zip.write(second)
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("2.png"))
                zip.write(first)
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("ComicInfo.xml"))
                zip.write(
                    """<?xml version="1.0"?><ComicInfo><Title>Fixture</Title><Series>Series</Series><PageCount>2</PageCount></ComicInfo>"""
                        .toByteArray()
                )
                zip.closeEntry()
            }
            val result = ChapterArchive.read(context, archive, pages)
            assertEquals(2, result.pageCount)
            assertEquals("Fixture", result.title)
            assertEquals("Series", result.series)
            assertTrue(pages.resolve("0.page").readBytes().contentEquals(first))
            assertTrue(pages.resolve("1.page").readBytes().contentEquals(second))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsArchiveWithoutReadableImagePages() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "archive-test-${System.nanoTime()}")
        val archive = File(root, "empty.cbz")
        val pages = File(root, "pages")
        check(root.mkdirs())
        try {
            ZipOutputStream(archive.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("notes.txt"))
                zip.write("not a comic".toByteArray())
                zip.closeEntry()
            }
            val failure = runCatching { ChapterArchive.read(context, archive, pages) }.exceptionOrNull()
            assertTrue(failure is java.io.IOException)
            assertTrue(pages.listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(12, 14, Bitmap.Config.ARGB_8888)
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
