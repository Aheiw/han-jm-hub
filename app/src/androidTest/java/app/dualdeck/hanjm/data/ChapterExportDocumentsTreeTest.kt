package app.dualdeck.hanjm.data

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jukomu.feature.export.archive.ComicInfoCodec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipInputStream

class ChapterExportDocumentsTreeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun cbzVolumesAreWrittenAndReadableInTheSelectedDocumentsTree() = runBlocking {
        withTree { tree, session ->
            withChapter("SAF fixture", listOf(Color.RED, Color.GREEN, Color.BLUE)) { library, chapter, pages ->
                val export = ChapterExport(chapter, cbz = true, pagesPerPart = 1)
                assertEquals(3, export.parts)
                export.write(context, library, tree)

                val folder = checkNotNull(DocumentFile.fromTreeUri(context, tree))
                val files = folder.listFiles().associateBy { it.name }
                assertEquals(export.parts, files.size)
                repeat(export.parts) { part ->
                    val name = export.name(part)
                    val file = checkNotNull(files[name]) { "Missing SAF volume $name" }
                    assertTrue(file.isFile)
                    val entries = context.contentResolver.openInputStream(file.uri)!!.use {
                        zipEntries(it.readBytes())
                    }
                    val expectedPage = pages[part]
                    assertEquals(setOf("0001.png", "ComicInfo.xml"), entries.keys)
                    assertArrayEquals(expectedPage, entries.getValue("0001.png"))
                    val metadata = ComicInfoCodec.parse(entries.getValue("ComicInfo.xml"))
                    assertEquals(part + 1, metadata.volume)
                    assertEquals(1, metadata.pageCount)
                }
            }
        }
    }

    @Test
    fun anExistingVolumeNameIsNeverOverwritten() = runBlocking {
        withTree { tree, session ->
            withChapter("SAF collision", listOf(Color.MAGENTA, Color.CYAN)) { library, chapter, _ ->
                val export = ChapterExport(chapter, cbz = true, pagesPerPart = 1)
                val folder = checkNotNull(DocumentFile.fromTreeUri(context, tree))
                val existing = checkNotNull(
                    folder.createFile("application/vnd.comicbook+zip", export.name(0))
                )
                val originalBytes = byteArrayOf(3, 1, 4, 1, 5)
                context.contentResolver.openOutputStream(existing.uri, "wt")!!.use { it.write(originalBytes) }

                assertTrue(runCatching { export.write(context, library, tree) }.isFailure)
                assertArrayEquals(
                    originalBytes,
                    context.contentResolver.openInputStream(existing.uri)!!.use { it.readBytes() }
                )
                assertEquals(listOf(export.name(0)), folder.listFiles().mapNotNull { it.name })
            }
        }
    }

    @Test
    fun aLaterVolumeFailureRollsBackEarlierVolumesWithoutTouchingTheCollision() = runBlocking {
        withTree { tree, session ->
            withChapter("SAF rollback", listOf(Color.RED, Color.BLUE)) { library, chapter, _ ->
                val export = ChapterExport(chapter, cbz = true, pagesPerPart = 1)
                val folder = checkNotNull(DocumentFile.fromTreeUri(context, tree))
                val collision = checkNotNull(
                    folder.createFile("application/vnd.comicbook+zip", export.name(1))
                )
                val originalBytes = byteArrayOf(8, 6, 7, 5, 3)
                context.contentResolver.openOutputStream(collision.uri, "wt")!!.use {
                    it.write(originalBytes)
                }

                assertTrue(runCatching { export.write(context, library, tree) }.isFailure)
                assertEquals(
                    listOf(export.name(1)),
                    folder.listFiles().mapNotNull { it.name }
                )
                assertArrayEquals(
                    originalBytes,
                    context.contentResolver.openInputStream(collision.uri)!!.use { it.readBytes() }
                )
            }
        }
    }

    private suspend fun withChapter(
        title: String,
        colors: List<Int>,
        action: suspend (OfflineLibrary, LocalChapter, List<ByteArray>) -> Unit
    ) {
        val id = "96${System.currentTimeMillis()}"
        val chapter = LocalChapter(id, title, colors.size, colors.size, Transfer.COMPLETE)
        val library = OfflineLibrary(context)
        val files = List(chapter.total) { library.file(chapter, it) }
        val pageBytes = colors.map(::png)
        try {
            files.forEachIndexed { index, file ->
                check(file.parentFile!!.mkdirs() || file.parentFile!!.isDirectory)
                file.writeBytes(pageBytes[index])
            }
            action(library, chapter, pageBytes)
        } finally {
            files.mapNotNull(File::getParentFile).distinct().forEach { it.deleteRecursively() }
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

    private fun zipEntries(bytes: ByteArray): Map<String, ByteArray> =
        ZipInputStream(bytes.inputStream()).use { archive ->
            buildMap {
                while (true) {
                    val entry = archive.nextEntry ?: break
                    put(entry.name, archive.readBytes())
                }
            }
        }

    private suspend fun withTree(action: suspend (Uri, String) -> Unit) {
        val session = "session-${UUID.randomUUID()}"
        treeCommand(session, cleanup = false)
        val tree = DocumentsContract.buildTreeDocumentUri(
            VideoExportDocumentsProvider.AUTHORITY,
            "Hanjm/$session"
        )
        try {
            action(tree, session)
        } finally {
            treeCommand(session, cleanup = true)
        }
    }

    private fun treeCommand(session: String, cleanup: Boolean): Uri {
        val latch = CountDownLatch(1)
        val result = AtomicReference<Pair<Int, String?>>()
        val intent = Intent().apply {
            component = ComponentName(
                instrumentation.context.packageName,
                VideoExportTreeReceiver::class.java.name
            )
            putExtra("session", session)
            putExtra("targetPackage", context.packageName)
            putExtra("cleanup", cleanup)
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        }
        context.sendOrderedBroadcast(intent, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                result.set(resultCode to resultData)
                latch.countDown()
            }
        }, Handler(Looper.getMainLooper()), Activity.RESULT_CANCELED, null, null)
        check(latch.await(15, TimeUnit.SECONDS)) { "Test documents tree did not respond" }
        val (code, uri) = checkNotNull(result.get())
        check(code == Activity.RESULT_OK) { "Could not prepare test tree: $uri" }
        return Uri.parse(checkNotNull(uri))
    }
}
