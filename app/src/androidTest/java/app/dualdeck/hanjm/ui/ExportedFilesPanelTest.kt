package app.dualdeck.hanjm.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

class ExportedFilesPanelTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun exportedFilesAreSearchableReadNativelyAndDistinguishRecordRemovalFromDeletingFiles() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = ExportFilesUiContext(context)
        val chapter = LocalChapter("9123456789", "Fixture", 1, 1, Transfer.COMPLETE)
        val source = File(fixture.filesDir, "chapters/${chapter.id}/0.page").apply {
            parentFile!!.mkdirs()
            writeBytes(png())
        }
        val library = OfflineLibrary(fixture)
        val opened = AtomicReference<LocalChapter?>()
        val readable = File(fixture.cacheDir, "Readable.pdf")
        val deletable = File(fixture.cacheDir, "Delete.pdf")
        try {
            for (file in listOf(readable, deletable)) {
                val taskId = withContext(Dispatchers.Main) {
                    library.startChapterExport(ChapterExport(chapter, false, 0), Uri.fromFile(file))
                }
                withTimeout(10_000) {
                    while (library.chapterExportTasks.value.none {
                        it.id == taskId && it.status == ChapterExportStatus.COMPLETE
                    }) delay(25)
                }
            }
            compose.setContent {
                MaterialTheme {
                    DownloadQueue(library, emptyList(), emptyList(), emptyMap(),
                        openComic = { opened.set(it) }, openVideo = {},
                        requestDelete = {}, extraControls = {})
                }
            }
            compose.onNodeWithText("本地文件 2").performClick()
            compose.onNodeWithText("已导出", substring = false).performClick()
            compose.onNodeWithContentDescription("搜索本地文件").performClick()
            compose.onNodeWithText("搜索本地文件").performTextReplacement("No match")
            compose.onNodeWithText("Readable.pdf").assertDoesNotExist()
            compose.onNodeWithText("没有匹配的文件").assertExists()
            compose.onNodeWithText("搜索本地文件").performTextReplacement("Readable")
            compose.onNodeWithText("Readable.pdf").performClick()
            compose.waitUntil(10_000) { opened.get() != null }
            val readingCopy = checkNotNull(opened.get())
            assertTrue(readingCopy.localDocument)
            assertTrue(library.verifyLocalDocument(readingCopy).valid)
            compose.onNodeWithContentDescription("导出文件操作").performClick()
            compose.onNodeWithText("仅移除文件记录", substring = false).performClick()
            compose.onNodeWithText("仅移除记录", substring = false).performClick()
            compose.onNodeWithText("Readable.pdf").assertDoesNotExist()
            assertTrue(readable.isFile)
            assertTrue(source.isFile)

            compose.onNodeWithText("搜索本地文件").performTextReplacement("Delete")
            compose.onNodeWithText("Delete.pdf").assertExists()
            compose.onNodeWithContentDescription("导出文件操作").performClick()
            compose.onNodeWithText("删除导出文件", substring = false).performClick()
            compose.onNodeWithText("删除文件", substring = false).performClick()
            compose.waitUntil(10_000) { library.exportedChapterFiles.value.isEmpty() }
            assertFalse(deletable.exists())
            assertTrue(readable.exists())
            assertTrue(source.exists())
            assertTrue(library.verifyLocalDocument(readingCopy).valid)
        } finally {
            library.releaseForTests()
            fixture.clean()
        }
    }

    private fun png(): ByteArray {
        val bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.CYAN)
            return ByteArrayOutputStream().also {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private class ExportFilesUiContext(base: Context) : ContextWrapper(base) {
        private val prefix = "export_files_ui_${UUID.randomUUID()}"
        private val root = File(base.cacheDir, prefix)
        private val preferenceNames = mutableSetOf<String>()
        override fun getApplicationContext(): Context = this
        override fun getFilesDir() = File(root, "files").apply { mkdirs() }
        override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences {
            val key = "${prefix}_$name"
            preferenceNames += key
            return baseContext.getSharedPreferences(key, mode)
        }
        fun clean() {
            preferenceNames.forEach { baseContext.deleteSharedPreferences(it) }
            root.deleteRecursively()
        }
    }
}
