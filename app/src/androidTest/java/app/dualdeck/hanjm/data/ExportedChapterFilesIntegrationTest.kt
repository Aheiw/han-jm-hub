package app.dualdeck.hanjm.data

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jukomu.feature.cbz.CbzDocumentService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class ExportedChapterFilesIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun singleExportLocationPersistsAndRecordRemovalDoesNotDeleteOutputOrDownloads() = runBlocking {
        withLibrary { fixture, library, chapter ->
            val output = File(fixture.cacheDir, "single.pdf")
            val taskId = withContext(Dispatchers.Main) {
                library.startChapterExport(ChapterExport(chapter, false, 0), Uri.fromFile(output))
            }
            val completed = awaitExport(library, taskId)
            assertEquals(listOf(Uri.fromFile(output).toString()), completed.outputUris)
            val file = library.exportedChapterFiles.value.single()
            assertEquals(2, file.pageCount)
            assertEquals(output.name, file.name)
            assertEquals(ExportedFileAvailability.AVAILABLE,
                library.verifyExportedChapterFile(file.id).availability)
            assertEquals(file.uri, ExportedChapterFiles(fixture).files.value.single().uri)

            withContext(Dispatchers.Main) { assertTrue(library.dismissChapterExportTask(taskId)) }
            assertEquals(file.uri, library.exportedChapterFiles.value.single().uri)
            assertTrue(library.removeExportedChapterFileRecord(file.id))
            assertTrue(ExportedChapterFiles(fixture).files.value.isEmpty())
            assertTrue(output.isFile)
            assertTrue(library.file(chapter, 0).isFile)
            assertTrue(fixture.cacheSentinel.isFile)
        }
    }

    @Test
    fun deletedExportDoesNotDeleteDownloadedPagesOrItsIndependentNativeReadingCopy() = runBlocking {
        withLibrary { fixture, library, chapter ->
            val output = File(fixture.cacheDir, "readable.cbz")
            val taskId = withContext(Dispatchers.Main) {
                library.startChapterExport(ChapterExport(chapter, true, 0), Uri.fromFile(output))
            }
            awaitExport(library, taskId)
            val file = library.exportedChapterFiles.value.single()
            val readingCopy = library.openExportedChapterFile(file.id)
            assertTrue(readingCopy.localDocument)
            assertEquals(readingCopy.id, library.openExportedChapterFile(file.id).id)
            assertEquals(readingCopy.id,
                ExportedChapterFiles(fixture).files.value.single().importedChapterId)
            assertTrue(library.deleteExportedChapterFile(file.id))
            assertFalse(output.exists())
            assertTrue(library.exportedChapterFiles.value.isEmpty())
            assertTrue(library.verifyLocalDocument(readingCopy).valid)
            assertTrue(library.file(chapter, 0).isFile)
            assertTrue(fixture.cacheSentinel.isFile)
        }
    }

    @Test
    fun missingCorruptAndProtectedDownloadFilesAreNotSilentlyRemoved() = runBlocking {
        withLibrary { fixture, library, chapter ->
            val output = File(fixture.cacheDir, "state.pdf")
            val taskId = withContext(Dispatchers.Main) {
                library.startChapterExport(ChapterExport(chapter, false, 0), Uri.fromFile(output))
            }
            awaitExport(library, taskId)
            val file = library.exportedChapterFiles.value.single()
            output.writeText("not a PDF")
            assertEquals(ExportedFileAvailability.INVALID,
                library.verifyExportedChapterFile(file.id).availability)
            assertTrue(output.delete())
            assertEquals(ExportedFileAvailability.MISSING,
                library.verifyExportedChapterFile(file.id).availability)
            assertTrue(library.exportedChapterFiles.value.any { it.id == file.id })

            val downloadedPage = library.file(chapter, 0)
            assertNotNull(runCatching {
                deleteExportedChapterDocument(fixture, Uri.fromFile(downloadedPage))
            }.exceptionOrNull())
            assertTrue(downloadedPage.isFile)
            assertNotNull(runCatching {
                deleteExportedChapterDocument(fixture, Uri.fromFile(fixture.cacheSentinel))
            }.exceptionOrNull())
            assertTrue(fixture.cacheSentinel.isFile)
            assertTrue(library.deleteExportedChapterFile(file.id))
        }
    }

    @Test
    fun splitVolumesKeepTheirExactUrisAndLostPermissionDoesNotRemoveTheirRecords() = runBlocking {
        val session = "session-${UUID.randomUUID()}"
        treeCommand(session)
        val tree = DocumentsContract.buildTreeDocumentUri(
            VideoExportDocumentsProvider.AUTHORITY, "Hanjm/$session"
        )
        try {
            withLibrary { fixture, library, chapter ->
                val taskId = withContext(Dispatchers.Main) {
                    library.startChapterExport(ChapterExport(chapter, true, 1), tree)
                }
                val completed = awaitExport(library, taskId)
                assertEquals(2, completed.outputUris.size)
                assertEquals(completed.outputUris.toSet(),
                    library.exportedChapterFiles.value.map { it.uri }.toSet())
                library.exportedChapterFiles.value.forEach {
                    assertEquals(ExportedFileAvailability.AVAILABLE,
                        library.verifyExportedChapterFile(it.id).availability)
                }
                val file = library.exportedChapterFiles.value.first()
                treeCommand(session, revokeOnly = true)
                assertEquals(ExportedFileAvailability.INACCESSIBLE,
                    library.verifyExportedChapterFile(file.id).availability)
                assertNotNull(runCatching { library.deleteExportedChapterFile(file.id) }.exceptionOrNull())
                assertTrue(library.exportedChapterFiles.value.any { it.id == file.id })
                treeCommand(session, grantOnly = true)
                assertEquals(ExportedFileAvailability.AVAILABLE,
                    library.verifyExportedChapterFile(file.id).availability)
                assertTrue(library.deleteExportedChapterFile(file.id))
                assertEquals(1, library.exportedChapterFiles.value.size)
                assertEquals(1, DocumentFile.fromTreeUri(fixture, tree)!!.listFiles().size)
                assertTrue(library.file(chapter, 0).isFile)
            }
        } finally {
            treeCommand(session, cleanup = true)
        }
    }

    private suspend fun awaitExport(library: OfflineLibrary, id: String): ChapterExportTask =
        withTimeout(15_000) {
            while (true) {
                library.chapterExportTasks.value.firstOrNull {
                    it.id == id && it.status != ChapterExportStatus.RUNNING
                }?.let {
                    assertEquals(it.error, ChapterExportStatus.COMPLETE, it.status)
                    return@withTimeout it
                }
                delay(25)
            }
            error("unreachable")
        }

    private suspend fun withLibrary(
        action: suspend (ExportFileContext, OfflineLibrary, LocalChapter) -> Unit
    ) {
        val runId = UUID.randomUUID().toString().replace("-", "")
        val fixture = ExportFileContext(context, runId)
        CbzDocumentService.clearInstanceForTest()
        fixture.cacheSentinel.apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2, 3)) }
        val chapter = LocalChapter(runId.filter(Char::isDigit).ifBlank { "1" },
            "Export file fixture", 2, 2, Transfer.COMPLETE)
        repeat(chapter.total) { index ->
            File(fixture.filesDir, "chapters/${chapter.id}/$index.page").apply {
                parentFile!!.mkdirs()
                writeBytes(png(if (index == 0) Color.RED else Color.BLUE))
            }
        }
        val library = OfflineLibrary(fixture)
        try {
            action(fixture, library, chapter)
        } finally {
            library.releaseForTests()
            CbzDocumentService.clearInstanceForTest()
            fixture.clean()
        }
    }

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(color)
            return ByteArrayOutputStream().also {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun treeCommand(
        session: String,
        cleanup: Boolean = false,
        revokeOnly: Boolean = false,
        grantOnly: Boolean = false
    ) {
        val latch = CountDownLatch(1)
        val result = AtomicReference<Pair<Int, String?>>()
        val intent = Intent().apply {
            component = ComponentName(instrumentation.context.packageName,
                VideoExportTreeReceiver::class.java.name)
            putExtra("session", session)
            putExtra("targetPackage", context.packageName)
            putExtra("cleanup", cleanup)
            putExtra("revokeOnly", revokeOnly)
            putExtra("grantOnly", grantOnly)
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        }
        context.sendOrderedBroadcast(intent, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                result.set(resultCode to resultData)
                latch.countDown()
            }
        }, Handler(Looper.getMainLooper()), Activity.RESULT_CANCELED, null, null)
        check(latch.await(15, TimeUnit.SECONDS)) { "Export-test permission command timed out" }
        val (code, message) = checkNotNull(result.get())
        check(code == Activity.RESULT_OK) { message.orEmpty() }
    }

    private class ExportFileContext(base: Context, runId: String) : ContextWrapper(base) {
        private val prefix = "export_files_$runId"
        private val root = File(base.cacheDir, prefix)
        private val preferenceNames = mutableSetOf<String>()
        override fun getApplicationContext(): Context = this
        override fun getFilesDir() = File(root, "files").apply { mkdirs() }
        override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        val cacheSentinel get() = File(cacheDir, "jm-reader-pages/fixture.page")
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
