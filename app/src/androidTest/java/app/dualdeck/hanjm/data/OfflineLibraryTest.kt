package app.dualdeck.hanjm.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class OfflineLibraryTest {
    @get:Rule val compose = createComposeRule()
    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(100, 120, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        return ByteArrayOutputStream().also {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            bitmap.recycle()
        }.toByteArray()
    }

    @Test
    fun pauseResumePdfRoundTripAndCacheOnlyPlayback() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val fixture = instrumentation.context.assets.open("fixture.mp4").use { it.readBytes() }
        val runId = UUID.randomUUID().toString().replace("-", "")
        val videoId = "offline-test-$runId"
        val directorySettings = context.getSharedPreferences("video_download_directory", 0)
        val originalDirectory = directorySettings.getString("tree_uri", null)
        VideoDownloadDirectory.clear(context)
        val firstPageRequests = AtomicInteger()
        val release = CompletableDeferred<Unit>()
        val videoCacheDirectory = File(context.cacheDir, "offline-library-test-$runId")
        val databaseName = "offline-library-test-$runId.db"
        val library = OfflineLibrary(
            context,
            upstream = DataSource.Factory { ByteArrayDataSource(fixture) },
            videoCacheDirectory = videoCacheDirectory,
            databaseProvider = TestDatabaseProvider(context, databaseName),
            pages = {
                listOf(suspend { firstPageRequests.incrementAndGet(); png(Color.RED) },
                    suspend { release.await(); png(Color.BLUE) })
            },
            downloadRequirements = Requirements(0)
        )
        val chapter = LocalChapter("97${System.currentTimeMillis()}", "Fixture $runId")
        val pdf = File.createTempFile("hanjm-offline-$runId-", ".pdf", context.cacheDir)
        val source = HanimeVideoSource("90p", "https://example.invalid/fixture.mp4", 90)
        val detail = HanimeVideoDetail(videoId, "Fixture $runId", null, null, null, null, emptyList(), listOf(source))
        var imported: LocalChapter? = null
        suspend fun waitChapter(state: Transfer, count: Int) = withTimeout(10000) {
            library.chapters.first { entries ->
                entries.any { it.id == chapter.id && it.state == state && it.count == count }
            }.first { it.id == chapter.id }
        }
        fun getPage(entry: LocalChapter, index: Int) =
            BitmapFactory.decodeFile(library.file(entry, index).absolutePath).getPixel(50, 50)
        try {
            withContext(Dispatchers.Main) { library.resume(); library.enqueue(chapter) }
            val partial = waitChapter(Transfer.ACTIVE, 1)
            withTimeout(5000) { while (!TransferService.running) delay(50) }
            assertEquals(TransferProgress(1, 50), withContext(Dispatchers.Main) { library.progress() })
            withContext(Dispatchers.Main) { library.pause(partial) }
            val paused = waitChapter(Transfer.PAUSED, 1)
            withTimeout(5000) { while (TransferService.running) delay(50) }
            release.complete(Unit)
            withContext(Dispatchers.Main) { library.enqueue(paused) }
            val done = waitChapter(Transfer.COMPLETE, 2)
            assertEquals(1, firstPageRequests.get())
            ChapterExport(done, false, 0).write(context, library, Uri.fromFile(pdf))
            val archive = File.createTempFile("hanjm-offline-$runId-", ".cbz", context.cacheDir)
            try {
                ChapterExport(done, true, 0).write(context, library, Uri.fromFile(archive))
                java.util.zip.ZipFile(archive).use { zip ->
                    assertEquals(3, zip.size())
                    assertArrayEquals(png(Color.RED), zip.getInputStream(zip.getEntry("0001.png")).readBytes())
                    assertArrayEquals(png(Color.BLUE), zip.getInputStream(zip.getEntry("0002.png")).readBytes())
                    assertTrue(zip.getInputStream(zip.getEntry("ComicInfo.xml")).reader().readText()
                        .contains("<PageCount>2</PageCount>"))
                }
                val split = ChapterExport(done, true, 1)
                assertEquals(2, split.parts)
                assertTrue(split.name(1).startsWith("Fixture ${runId}_${done.id} "))
                assertTrue(split.name(1).endsWith("-002.cbz"))
                val stream = ByteArrayOutputStream()
                split.writePart(1, stream, List(2) { library.file(done, it) }, List(2) { File("$it.png") })
                java.util.zip.ZipInputStream(stream.toByteArray().inputStream()).use {
                    assertEquals("0001.png", it.nextEntry.name)
                    assertArrayEquals(png(Color.BLUE), it.readBytes())
                    assertEquals("ComicInfo.xml", it.nextEntry.name)
                    assertTrue(it.readBytes().decodeToString().contains("<Volume>2</Volume>"))
                }
            } finally { archive.delete() }

            val chapterBeforeClear = library.chapters.value.single { it.id == chapter.id }
            assertEquals(Transfer.COMPLETE, chapterBeforeClear.state)
            assertEquals(2, chapterBeforeClear.count)
            val downloadedPages = List(chapterBeforeClear.count) {
                library.file(chapterBeforeClear, it).readBytes()
            }
            JmRepository.clearReaderPageCache(context)
            val chapterAfterClear = library.chapters.value.single { it.id == chapter.id }
            assertEquals(chapterBeforeClear, chapterAfterClear)
            downloadedPages.forEachIndexed { index, bytes ->
                assertArrayEquals(bytes, library.file(chapterAfterClear, index).readBytes())
            }

            val pdfAfterClear = File.createTempFile("hanjm-offline-$runId-clear-", ".pdf", context.cacheDir)
            val archiveAfterClear = File.createTempFile("hanjm-offline-$runId-clear-", ".cbz", context.cacheDir)
            try {
                ChapterExport(chapterAfterClear, false, 0)
                    .write(context, library, Uri.fromFile(pdfAfterClear))
                ChapterExport(chapterAfterClear, true, 0)
                    .write(context, library, Uri.fromFile(archiveAfterClear))
                assertTrue(pdfAfterClear.length() > 0)
                java.util.zip.ZipFile(archiveAfterClear).use { zip ->
                    assertArrayEquals(downloadedPages[0], zip.getInputStream(zip.getEntry("0001.png")).readBytes())
                    assertArrayEquals(downloadedPages[1], zip.getInputStream(zip.getEntry("0002.png")).readBytes())
                }
            } finally {
                pdfAfterClear.delete()
                archiveAfterClear.delete()
            }

            val book = library.importPdf(Uri.fromFile(pdf), "Test PDF")
            imported = book
            assertEquals(2, book.total)
            assertTrue(Color.red(getPage(book, 0)) > 240 && Color.blue(getPage(book, 0)) < 15)
            assertTrue(Color.blue(getPage(book, 1)) > 240 && Color.red(getPage(book, 1)) < 15)
            withContext(Dispatchers.Main) {
                library.downloadVideo(detail.copy(seriesName = "Series"), source)
                assertEquals("Series", library.videoGroups.value[detail.videoCode])
                library.moveVideo(detail.videoCode, "  Collection  ")
                assertEquals("Collection", context.getSharedPreferences("offline_video_groups", 0)
                    .getString(detail.videoCode, null))
            }
            withTimeout(20000) {
                while (library.videos().none { it.request.id == videoId && it.state == Download.STATE_COMPLETED }) {
                    delay(100)
                }
            }
            val savedFile = File.createTempFile("hanjm-video-save-", ".mp4", context.cacheDir)
            try {
                val completed = library.videos().single { it.request.id == videoId }
                val copied = copyCachedVideo(context, library.offlineVideoSource(), completed, Uri.fromFile(savedFile))
                assertEquals(fixture.size.toLong(), copied)
                assertArrayEquals(fixture, savedFile.readBytes())
            } finally {
                savedFile.delete()
            }
            withContext(Dispatchers.Main) {
                val player = ExoPlayer.Builder(context)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(library.offlineVideoSource())).build()
                try {
                    player.setMediaItem(MediaItem.fromUri(source.url))
                    player.prepare()
                    withTimeout(10000) {
                        while (player.playbackState != Player.STATE_READY) {
                            player.playerError?.let { throw it }
                            delay(50)
                        }
                    }
                    assertTrue(player.duration > 1000)
                    player.play()
                    withTimeout(10000) { while (player.currentPosition < 300) delay(50) }
                } finally {
                    player.release()
                }
            }

            val completed = library.videos().single { it.request.id == videoId }
            directorySettings.edit().putString(
                "tree_uri", "content://unavailable.hanjm.test/tree/fixture"
            ).apply()
            withContext(Dispatchers.Main) {
                assertTrue(library.saveCompletedVideoToSelectedDirectory(completed))
            }
            withTimeout(10_000) {
                library.videoFileSaves.first { it[videoId]?.status == VideoFileSaveStatus.FAILED }
            }
            withContext(Dispatchers.Main) { library.removeVideo(completed) }
            withTimeout(10_000) {
                while (library.videos().any { it.request.id == videoId }) delay(50)
            }
            VideoDownloadDirectory.clear(context)
            withContext(Dispatchers.Main) {
                assertFalse(library.downloadVideo(detail, source))
                assertFalse(videoId in library.videoFileSaves.value)
            }
            withTimeout(10_000) {
                while (library.videos().none {
                    it.request.id == videoId && it.state == Download.STATE_COMPLETED
                }) delay(50)
            }
            directorySettings.edit().putString(
                "tree_uri", "content://unavailable.hanjm.test/tree/fixture"
            ).apply()
            val repeated = library.videos().single { it.request.id == videoId }
            withContext(Dispatchers.Main) {
                assertTrue(library.saveCompletedVideoToSelectedDirectory(repeated))
                library.removeVideo(repeated)
            }
            delay(300)
            assertFalse(videoId in library.videoFileSaves.value)
        } finally {
            try {
                val video = library.videos().find { it.request.id == videoId }
                withContext(Dispatchers.Main) {
                    library.remove(chapter)
                    imported?.let(library::remove)
                    video?.let(library::removeVideo)
                    assertTrue(detail.videoCode !in library.videoGroups.value)
                    library.pauseAll()
                }
                pdf.delete()
                withTimeout(10000) {
                    while (TransferService.running || library.file(chapter, 0).exists() ||
                        library.videos().any { it.request.id == videoId }) delay(100)
                }
            } finally {
                directorySettings.edit().apply {
                    if (originalDirectory == null) remove("tree_uri")
                    else putString("tree_uri", originalDirectory)
                }.apply()
                withContext(Dispatchers.Main) { library.releaseForTests() }
                videoCacheDirectory.deleteRecursively()
                context.deleteDatabase(databaseName)
            }
        }
        Unit
    }

    @Test
    fun savedVideoFileStateRecoversAnInterruptedCopy() {
        val queued = VideoFileSave("content://tree", "Title.mp4", "video/mp4")
        assertEquals(queued, VideoFileSave.decode(queued.encode()))
        assertEquals(queued, VideoFileSave.decode(queued.copy(status = VideoFileSaveStatus.SAVING).encode()))
    }
}

private class TestDatabaseProvider(context: Context, name: String) :
    SQLiteOpenHelper(context, name, null, 1), DatabaseProvider {
    override fun onCreate(db: SQLiteDatabase) = Unit
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
}
