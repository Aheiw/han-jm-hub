package app.dualdeck.hanjm.data

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

class ChapterExportTaskIntegrationTest {
    @Test
    fun interruptedExportIsRecoveredAsRetryableFailure() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runId = UUID.randomUUID().toString().replace("-", "")
        val fixture = ExportTaskContext(context, runId)
        val task = ChapterExportTask(
            id = runId,
            chapters = listOf(chapter(chapterId(runId))),
            cbz = false,
            pagesPerPart = 0,
            nameTemplate = DEFAULT_CHAPTER_EXPORT_NAME_TEMPLATE,
            status = ChapterExportStatus.RUNNING,
            createdAt = 10L
        )
        fixture.getSharedPreferences("chapter_export_tasks", 0).edit()
            .putString(task.id, task.encode()).commit()
        val library = OfflineLibrary(fixture)
        try {
            val recovered = library.chapterExportTasks.value.single()
            assertEquals(task.id, recovered.id)
            assertEquals(ChapterExportStatus.FAILED, recovered.status)
            assertTrue(recovered.error.orEmpty().contains("重新选择保存位置"))
        } finally {
            library.releaseForTests()
            fixture.clean()
        }
    }

    @Test
    fun failedExportIsPersistedAndCanRetryAtANewDestination() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runId = UUID.randomUUID().toString().replace("-", "")
        val fixture = ExportTaskContext(context, runId)
        val chapter = chapter(chapterId(runId))
        val source = fixture.filesDir.resolve("chapters/${chapter.id}/0.page").apply {
            parentFile?.mkdirs()
            writeBytes(png())
        }
        val library = OfflineLibrary(fixture)
        val brokenDestination = fixture.cacheDir.resolve("missing/retry.pdf")
        var restored: OfflineLibrary? = null
        try {
            val taskId = withContext(Dispatchers.Main) {
                library.startChapterExport(
                    ChapterExport(chapter, cbz = false, pagesPerPart = 0),
                    Uri.fromFile(brokenDestination)
                )
            }
            val failed = awaitTask(library, taskId, ChapterExportStatus.FAILED)
            assertTrue(failed.error.orEmpty().isNotBlank())
            assertFalse(brokenDestination.exists())

            library.releaseForTests()
            val restoredLibrary = OfflineLibrary(fixture)
            restored = restoredLibrary
            assertEquals(
                ChapterExportStatus.FAILED,
                restoredLibrary.chapterExportTasks.value.single { it.id == taskId }.status
            )
            val destination = fixture.cacheDir.resolve("retry.pdf")
            withContext(Dispatchers.Main) {
                assertTrue(restoredLibrary.retryChapterExport(taskId, Uri.fromFile(destination)))
            }
            assertEquals(ChapterExportStatus.COMPLETE,
                awaitTask(restoredLibrary, taskId, ChapterExportStatus.COMPLETE).status)
            assertTrue(destination.isFile)
            assertTrue(destination.readBytes().copyOfRange(0, 5).contentEquals("%PDF-".toByteArray()))
        } finally {
            restored?.releaseForTests()
            if (restored == null) library.releaseForTests()
            fixture.clean()
            source.parentFile?.deleteRecursively()
        }
    }

    @Test
    fun cancelingRunningExportRemovesPartialOutputAndKeepsCanceledRecord() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runId = UUID.randomUUID().toString().replace("-", "")
        val fixture = ExportTaskContext(context, runId)
        val chapter = chapter(chapterId(runId), total = 100)
        val source = fixture.filesDir.resolve("chapters/${chapter.id}")
        source.mkdirs()
        val page = png()
        repeat(chapter.total) { index -> File(source, "$index.page").writeBytes(page) }
        val library = OfflineLibrary(fixture)
        val destination = fixture.cacheDir.resolve("cancelled.pdf")
        try {
            val taskId = withContext(Dispatchers.Main) {
                library.startChapterExport(
                    ChapterExport(chapter, cbz = false, pagesPerPart = 0),
                    Uri.fromFile(destination)
                ).also { assertTrue(library.cancelChapterExport(it)) }
            }
            assertEquals(ChapterExportStatus.CANCELED,
                awaitTask(library, taskId, ChapterExportStatus.CANCELED).status)
            assertFalse(destination.exists())
            withContext(Dispatchers.Main) {
                assertFalse(library.cancelChapterExport(taskId))
                assertTrue(library.dismissChapterExportTask(taskId))
            }
            delay(100)
            assertFalse(destination.exists())
            assertTrue(library.chapterExportTasks.value.none { it.id == taskId })
        } finally {
            library.releaseForTests()
            fixture.clean()
            source.deleteRecursively()
        }
    }

    private suspend fun awaitTask(
        library: OfflineLibrary,
        id: String,
        status: ChapterExportStatus
    ): ChapterExportTask = withTimeout(10_000) {
        while (true) {
            library.chapterExportTasks.value.firstOrNull {
                it.id == id && it.status == status
            }?.let { return@withTimeout it }
            delay(25)
        }
        error("unreachable")
    }

    private fun chapter(id: String, total: Int = 1) =
        LocalChapter(id, "Export fixture", total, total, Transfer.COMPLETE)

    private fun chapterId(runId: String) = runId.filter { it in '0'..'9' }.ifBlank { "1" }

    private fun png(): ByteArray {
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.CYAN)
            return ByteArrayOutputStream().also {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private class ExportTaskContext(base: Context, runId: String) : ContextWrapper(base) {
        private val prefix = "export_task_$runId"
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
