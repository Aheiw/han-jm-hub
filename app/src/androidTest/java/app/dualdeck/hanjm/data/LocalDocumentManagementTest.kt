package app.dualdeck.hanjm.data

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.media3.database.DatabaseProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalDocumentManagementTest {
    @Test
    fun failedArchiveImportLeavesNoLocalDocumentRecordOrPages() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runId = UUID.randomUUID().toString().replace("-", "")
        val fixture = DocumentContext(context, runId)
        val archive = File(fixture.cacheDir, "no-pages.cbz")
        ZipOutputStream(archive.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("notes.txt"))
            zip.write("not a comic".toByteArray())
            zip.closeEntry()
        }
        val databaseName = "local-doc-import-$runId.db"
        val library = OfflineLibrary(fixture, videoCacheDirectory = File(fixture.cacheDir, "videos"),
            databaseProvider = DocumentDatabase(context, databaseName))
        try {
            assertNotNull(runCatching {
                library.importArchive(Uri.fromFile(archive), "No pages")
            }.exceptionOrNull())
            assertTrue(library.localDocuments.value.isEmpty())
            assertTrue(library.chapters.value.isEmpty())
            assertTrue(fixture.getSharedPreferences("offline_task_times", 0).all.isEmpty())
            assertTrue(File(fixture.filesDir, "chapters").listFiles().orEmpty().isEmpty())
        } finally {
            library.releaseForTests()
            fixture.clean()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun verifyingRemovingFromShelfRestoringAndDeletingAreSeparate() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runId = UUID.randomUUID().toString().replace("-", "")
        val fixture = DocumentContext(context, runId)
        val id = "pdf-$runId"
        val chapter = LocalChapter(id, "Imported fixture", 2, 2, Transfer.COMPLETE,
            localDocument = true)
        val first = File(fixture.filesDir, "chapters/$id/0.page")
        val second = File(fixture.filesDir, "chapters/$id/1.page")
        first.parentFile?.mkdirs()
        first.writeBytes(png(Color.RED))
        second.writeBytes(png(Color.BLUE))
        fixture.getSharedPreferences("offline_chapters", 0).edit().putString(id, chapter.encode()).commit()
        fixture.getSharedPreferences("offline_local_documents", 0).edit().putString(id, chapter.encode()).commit()
        val databaseName = "local-doc-$runId.db"
        val library = OfflineLibrary(fixture, videoCacheDirectory = File(fixture.cacheDir, "videos"),
            databaseProvider = DocumentDatabase(context, databaseName))
        try {
            assertTrue(library.verifyLocalDocument(chapter).valid)
            assertTrue(library.verifyLocalDocument(chapter).sizeBytes > 0L)
            library.removeLocalDocumentFromShelf(chapter)
            assertTrue(library.chapters.value.none { it.id == id })
            assertEquals(chapter, library.localDocuments.value.single())
            assertTrue(first.exists() && second.exists())
            assertTrue(library.restoreLocalDocumentToShelf(chapter))
            assertTrue(library.chapters.value.any { it.id == id })
            second.writeText("not an image")
            val damaged = library.verifyLocalDocument(chapter)
            assertFalse(damaged.valid)
            assertEquals(1, damaged.invalidPages)
            assertFalse(library.restoreLocalDocumentToShelf(chapter.copy(count = 1)))
            library.deleteLocalDocument(chapter)
            assertTrue(library.localDocuments.value.isEmpty())
            assertTrue(library.chapters.value.none { it.id == id })
            withTimeout(5_000) { while (first.exists()) delay(25) }
        } finally {
            library.releaseForTests()
            fixture.clean()
            context.deleteDatabase(databaseName)
        }
    }

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        return ByteArrayOutputStream().also {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            bitmap.recycle()
        }.toByteArray()
    }

    private class DocumentContext(base: Context, runId: String) : ContextWrapper(base) {
        private val prefix = "local_docs_$runId"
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

    private class DocumentDatabase(context: Context, name: String) :
        SQLiteOpenHelper(context, name, null, 1), DatabaseProvider {
        override fun onCreate(db: SQLiteDatabase) = Unit
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
