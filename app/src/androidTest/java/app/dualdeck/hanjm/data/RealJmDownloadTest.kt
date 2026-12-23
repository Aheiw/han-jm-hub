package app.dualdeck.hanjm.data

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import android.util.Xml
import androidx.media3.database.DatabaseProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jukomu.jmcomic.api.model.JmImage
import io.github.jukomu.jmcomic.core.client.impl.JmApiClient
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.xmlpull.v1.XmlPullParser

/**
 * Opt-in, private-data-only live test. It never launches a reader or emits media.
 * The foreground service is deliberately suppressed, so this is not evidence
 * for real background execution, notifications, or the complete reader UI.
 */
class RealJmDownloadTest {
    @Test
    fun realChapterPauseResumeThenOfflineExportAcrossProcesses() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(
            arguments.getString("network") == "yes" &&
                arguments.containsKey("jmDownloadPhase")
        )
        val phase = arguments.getString("jmDownloadPhase")
        require(phase in setOf("prepare", "pause", "resume", "verify", "cleanup"))
        val run = checkNotNull(arguments.getString("jmDownloadRun")) {
            "An explicit unique jmDownloadRun is required"
        }
        require(run.matches(Regex("[A-Za-z0-9][A-Za-z0-9_-]{7,47}")))
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val parent = File(base.noBackupFilesDir, "jm-live-download-tests").canonicalFile
        val root = File(parent, run).canonicalFile
        check(root.parentFile == parent)
        assertFreshProcess()
        when (phase) {
            "prepare" -> prepare(base, root, run, arguments.getString("jmDownloadAlbum"))
            "pause" -> prepare(base, root, run, arguments.getString("jmDownloadAlbum"), stopAfterPause = true)
            "resume" -> resumeAcrossProcesses(base, root, run)
            "verify" -> verify(base, root, run)
            "cleanup" -> cleanup(base, root, run)
        }
    }

    private suspend fun prepare(
        base: Context,
        root: File,
        run: String,
        album: String?,
        stopAfterPause: Boolean = false
    ) {
        check(hasPhysicalInternet(base)) { "Prepare requires validated internet" }
        require(!root.exists()) { "Run already exists; choose a fresh jmDownloadRun" }
        require(album == null || album.matches(Regex("[0-9]{1,32}")))
        val context = IsolatedContext(base, root, run)
        check(PREFERENCES.all { context.getSharedPreferences(it, 0).all.isEmpty() }) {
            "This run's isolated preferences already contain data"
        }
        check(root.mkdirs())
        val evidence = Properties().apply {
            setProperty("owner", OWNER)
            setProperty("run", run)
            setProperty("stage", "preparing")
            setProperty("preparePid", Process.myPid().toString())
            setProperty("foregroundServiceBypassed", "true")
            setProperty("restartMode", if (stopAfterPause) "paused-process" else "library-recreation")
        }
        saveEvidence(root, evidence)
        val client = withContext(Dispatchers.IO) {
            JmRepository.createClient().get(45, TimeUnit.SECONDS)
        }
        var library: OfflineLibrary? = null
        var chapterId: String? = null
        try {
            val selection = selectChapter(client, album)
            chapterId = selection.chapterId
            val chapter = LocalChapter(
                id = selection.chapterId,
                title = "JM ${selection.chapterId}",
                albumId = selection.albumId,
                albumTitle = "JM ${selection.albumId}",
                chapterTitle = "JM ${selection.chapterId}",
                sortOrder = selection.order
            )
            val attempts = AtomicIntegerArray(selection.images.size)
            val secondPageWaiting = CompletableDeferred<Unit>()
            val firstAttemptExited = CompletableDeferred<Unit>()
            var pauseGateEnabled = true
            val pages: suspend (String) -> List<suspend () -> ByteArray> = { requested ->
                check(requested == chapter.id)
                selection.images.mapIndexed { index, image ->
                    suspend {
                        if (index == 1 && pauseGateEnabled) {
                            secondPageWaiting.complete(Unit)
                            try {
                                CompletableDeferred<Unit>().await()
                            } finally {
                                firstAttemptExited.complete(Unit)
                            }
                        }
                        attempts.incrementAndGet(index)
                        withContext(Dispatchers.IO) { client.fetchImageBytes(image) }
                    }
                }
            }
            evidence.setProperty("albumId", selection.albumId)
            evidence.setProperty("chapterId", chapter.id)
            evidence.setProperty("pageCount", selection.images.size.toString())
            if (stopAfterPause) {
                val manifest = File(root, "chapter-images.bin")
                manifest.writeBytes(ReaderChapterManifest.encode(chapter.id, selection.images))
                evidence.setProperty("pausedManifestSha256", sha256(manifest))
            }
            saveEvidence(root, evidence)

            var current = newLibrary(context, pages)
            library = current
            withContext(Dispatchers.Main) { current.enqueue(chapter) }
            withTimeout(DOWNLOAD_TIMEOUT) { secondPageWaiting.await() }
            val partial = awaitChapter(current, chapter.id) {
                it.state == Transfer.ACTIVE && it.count == 1
            }
            withContext(Dispatchers.Main) { current.pause(partial) }
            withTimeout(10_000) { firstAttemptExited.await() }
            val paused = awaitChapter(current, chapter.id) { it.state == Transfer.PAUSED }
            assertEquals(1, paused.count)
            assertEquals(selection.images.size, paused.total)
            assertEquals(1, attempts.get(0))
            for (index in 1 until attempts.length()) assertEquals(0, attempts.get(index))
            val firstPage = current.file(paused, 0)
            assertDecodes(firstPage)
            val pausedHash = sha256(firstPage)
            val pausedModified = firstPage.lastModified()
            val pausedBytes = firstPage.length()
            evidence.setProperty("stage", "paused")
            evidence.setProperty("pausedCount", paused.count.toString())
            evidence.setProperty("pausedState", paused.state.name)
            evidence.setProperty("pausedFirstSha256", pausedHash)
            evidence.setProperty("pausedFirstModified", pausedModified.toString())
            evidence.setProperty("pausedFirstBytes", pausedBytes.toString())
            evidence.setProperty("requestsAfterPause", counts(attempts))
            evidence.setProperty("pausePid", Process.myPid().toString())
            evidence.setProperty("pauseSuppressedServiceStarts", context.suppressedStarts.get().toString())
            flushPreferences(context)
            saveEvidence(root, evidence)
            releaseOwned(current, chapter.id)
            library = null

            if (stopAfterPause) {
                assertPausedFiles(context, chapter.id, selection.images.size, evidence)
                assertEquals(1, context.suppressedStarts.get())
                evidence.setProperty("pauseProcessReadyForRestart", "true")
                flushPreferences(context)
                saveEvidence(root, evidence)
                Log.i(TAG, "run=$run chapter=${chapter.id} pages=${paused.count} state=PAUSED_AWAITING_RESTART")
                return
            }

            pauseGateEnabled = false
            current = newLibrary(context, pages)
            library = current
            val restored = current.chapters.value.single { it.id == chapter.id }
            assertEquals(Transfer.PAUSED, restored.state)
            assertEquals(1, restored.count)
            assertEquals(pausedHash, sha256(current.file(restored, 0)))
            evidence.setProperty("resumeReadPersistedPausedTask", "true")
            finishDownload(
                context, root, run, current, restored, attempts, evidence,
                expectedServiceStarts = 2
            )
        } finally {
            withContext(NonCancellable) {
                library?.let { releaseOwned(it, chapterId) }
                withContext(Dispatchers.IO) { client.close() }
            }
        }
    }

    private suspend fun resumeAcrossProcesses(base: Context, root: File, run: String) {
        val evidence = readEvidence(root, run)
        assertEquals("The run was not left paused", "paused", evidence.required("stage"))
        assertEquals("paused-process", evidence.required("restartMode"))
        assertEquals("true", evidence.required("foregroundServiceBypassed"))
        assertEquals("true", evidence.required("pauseProcessReadyForRestart"))
        val pausePid = evidence.required("pausePid")
        assertEquals(evidence.required("preparePid"), pausePid)
        assertNotEquals("Resume must run after ending the paused process", pausePid, Process.myPid().toString())
        check(hasPhysicalInternet(base)) { "Resume requires validated internet" }
        val chapterId = evidence.required("chapterId")
        require(chapterId.matches(Regex("[0-9]{1,32}")))
        val total = evidence.required("pageCount").toInt()
        require(total in 2..MAX_PAGES)
        assertEquals("1", evidence.required("pausedCount"))
        assertEquals(Transfer.PAUSED.name, evidence.required("pausedState"))
        assertEquals("1", evidence.required("pauseSuppressedServiceStarts"))
        assertEquals(
            List(total) { if (it == 0) 1 else 0 }.joinToString(","),
            evidence.required("requestsAfterPause")
        )
        val manifest = File(root, "chapter-images.bin")
        assertTrue("The paused chapter manifest is missing", manifest.isFile)
        assertTrue("The paused chapter manifest is empty or too large",
            manifest.length() in 1L..ReaderChapterManifest.MAX_BYTES)
        assertEquals("The paused chapter manifest changed",
            evidence.required("pausedManifestSha256"), sha256(manifest))
        val images = checkNotNull(ReaderChapterManifest.decode(chapterId, manifest.readBytes())) {
            "The paused chapter manifest is invalid"
        }
        assertEquals("The paused chapter page count changed", total, images.size)
        val context = IsolatedContext(base, root, run)
        val persisted = assertPausedFiles(context, chapterId, total, evidence)
        val attempts = AtomicIntegerArray(total).apply { set(0, 1) }
        val resumeAttempts = AtomicIntegerArray(total)
        var client: JmApiClient? = null
        var library: OfflineLibrary? = null
        try {
            val liveClient = withContext(Dispatchers.IO) {
                JmRepository.createClient().get(45, TimeUnit.SECONDS)
            }
            client = liveClient
            val current = newLibrary(context) { requested ->
                check(requested == chapterId)
                images.mapIndexed { index, image ->
                    suspend {
                        resumeAttempts.incrementAndGet(index)
                        check(index >= persisted.count) { "A page saved before restart was requested again" }
                        attempts.incrementAndGet(index)
                        withContext(Dispatchers.IO) { liveClient.fetchImageBytes(image) }
                    }
                }
            }
            library = current
            val restored = current.chapters.value.single { it.id == chapterId }
            assertEquals("The library changed the persisted paused task", persisted, restored)
            assertPausedFiles(context, chapterId, total, evidence)
            assertEquals(0, context.suppressedStarts.get())
            assertEquals(List(total) { 0 }.joinToString(","), counts(resumeAttempts))
            evidence.setProperty("resumePid", Process.myPid().toString())
            evidence.setProperty("resumeReadPersistedPausedTask", "true")
            evidence.setProperty("resumedAcrossProcesses", "true")
            evidence.setProperty("stage", "resuming")
            saveEvidence(root, evidence)
            finishDownload(
                context, root, run, current, restored, attempts, evidence,
                expectedServiceStarts = 1, earlierServiceStarts = 1,
                beforeComplete = {
                    assertEquals("A saved page was requested after restart", 0, resumeAttempts.get(0))
                    assertEquals(
                        List(total) { if (it == 0) 0 else 1 }.joinToString(","),
                        counts(resumeAttempts)
                    )
                    evidence.setProperty("resumeRequests", counts(resumeAttempts))
                    evidence.setProperty("resumedExistingPageRequests", resumeAttempts.get(0).toString())
                }
            )
        } catch (error: Throwable) {
            evidence.setProperty("stage", "resume-failed")
            evidence.setProperty("failureType", error.javaClass.name)
            runCatching { saveEvidence(root, evidence) }.onFailure(error::addSuppressed)
            throw error
        } finally {
            withContext(NonCancellable) {
                library?.let { releaseOwned(it, chapterId) }
                withContext(Dispatchers.IO) { client?.close() }
            }
        }
    }

    private fun assertPausedFiles(
        context: IsolatedContext,
        chapterId: String,
        total: Int,
        evidence: Properties
    ): LocalChapter {
        val raw = checkNotNull(context.getSharedPreferences("offline_chapters", 0).getString(chapterId, null)) {
            "The persisted paused task is missing"
        }
        val paused = LocalChapter.decode(raw)
        assertEquals(chapterId, paused.id)
        assertEquals(Transfer.PAUSED, paused.state)
        assertEquals(total, paused.total)
        assertEquals("The pause stage must retain a real partial download", 1, paused.count)
        assertTrue(paused.count in 1 until total)
        val directory = File(context.filesDir, "chapters/$chapterId")
        val page = File(directory, "0.page")
        assertTrue("The downloaded page was not persisted", page.isFile && page.length() > 0L)
        assertDecodes(page)
        assertEquals("The saved page bytes changed", evidence.required("pausedFirstSha256"), sha256(page))
        assertEquals("The saved page timestamp changed",
            evidence.required("pausedFirstModified").toLong(), page.lastModified())
        assertEquals("The saved page size changed",
            evidence.required("pausedFirstBytes").toLong(), page.length())
        for (index in paused.count until total) {
            assertFalse("Page $index was unexpectedly downloaded before resume", File(directory, "$index.page").exists())
        }
        assertFalse("A partial page file remains after pause",
            directory.listFiles().orEmpty().any { it.extension == "part" })
        return paused
    }

    private suspend fun finishDownload(
        context: IsolatedContext,
        root: File,
        run: String,
        library: OfflineLibrary,
        paused: LocalChapter,
        attempts: AtomicIntegerArray,
        evidence: Properties,
        expectedServiceStarts: Int,
        earlierServiceStarts: Int = 0,
        beforeComplete: () -> Unit = {}
    ) {
        withContext(Dispatchers.Main) { library.enqueue(paused) }
        val complete = awaitChapter(library, paused.id) {
            it.state == Transfer.COMPLETE || it.state == Transfer.FAILED
        }
        assertEquals("Real chapter download failed", Transfer.COMPLETE, complete.state)
        assertEquals(attempts.length(), complete.total)
        assertEquals(complete.total, complete.count)
        val firstPage = library.file(complete, 0)
        assertEquals(evidence.required("pausedFirstSha256"), sha256(firstPage))
        assertEquals(evidence.required("pausedFirstModified").toLong(), firstPage.lastModified())
        assertEquals(evidence.required("pausedFirstBytes").toLong(), firstPage.length())
        for (index in 0 until attempts.length()) {
            assertEquals("Page $index was fetched more or less than once", 1, attempts.get(index))
            val file = library.file(complete, index)
            assertDecodes(file)
            evidence.setProperty("page.$index.sha256", sha256(file))
            evidence.setProperty("page.$index.bytes", file.length().toString())
        }
        assertFalse(
            "A partial page file remains after completion",
            checkNotNull(firstPage.parentFile).listFiles().orEmpty().any { it.extension == "part" }
        )
        assertEquals(expectedServiceStarts, context.suppressedStarts.get())
        beforeComplete()
        evidence.setProperty("requestsAfterResume", counts(attempts))
        evidence.setProperty("suppressedServiceStarts",
            (earlierServiceStarts + context.suppressedStarts.get()).toString())
        flushPreferences(context)
        evidence.setProperty("stage", "complete")
        saveEvidence(root, evidence)
        Log.i(TAG, "run=$run chapter=${paused.id} pages=${complete.total} state=COMPLETE")
    }

    private suspend fun verify(base: Context, root: File, run: String) {
        val evidence = readEvidence(root, run)
        assertEquals("complete", evidence.required("stage"))
        assertEquals("true", evidence.required("foregroundServiceBypassed"))
        assertNotEquals(evidence.required("preparePid"), Process.myPid().toString())
        assertEquals("2", evidence.required("suppressedServiceStarts"))
        if (evidence.getProperty("restartMode") == "paused-process") {
            assertEquals("true", evidence.required("pauseProcessReadyForRestart"))
            assertEquals("true", evidence.required("resumedAcrossProcesses"))
            val resumePid = evidence.required("resumePid")
            assertNotEquals(evidence.required("pausePid"), resumePid)
            assertNotEquals("Offline verification must restart after resume", resumePid, Process.myPid().toString())
            assertEquals("0", evidence.required("resumedExistingPageRequests"))
        }
        withTimeout(10_000) {
            while (hasPhysicalInternet(base)) delay(100)
        }
        assertFalse("Verify requires offline mode", hasPhysicalInternet(base))
        val chapterId = evidence.required("chapterId")
        require(chapterId.matches(Regex("[0-9]{1,32}")))
        val total = evidence.required("pageCount").toInt()
        require(total in 2..MAX_PAGES)
        assertEquals("1", evidence.required("pausedCount"))
        assertEquals(Transfer.PAUSED.name, evidence.required("pausedState"))
        assertEquals("true", evidence.required("resumeReadPersistedPausedTask"))
        assertEquals(List(total) { if (it == 0) 1 else 0 }.joinToString(","),
            evidence.required("requestsAfterPause"))
        assertEquals(List(total) { 1 }.joinToString(","),
            evidence.required("requestsAfterResume"))
        if (evidence.getProperty("restartMode") == "paused-process") {
            assertEquals(List(total) { if (it == 0) 0 else 1 }.joinToString(","),
                evidence.required("resumeRequests"))
        }
        val context = IsolatedContext(base, root, run)
        val unexpectedFetches = AtomicInteger()
        val library = newLibrary(context) {
            unexpectedFetches.incrementAndGet()
            error("Offline verification attempted to load a chapter from the network")
        }
        try {
            val complete = library.chapters.value.single { it.id == chapterId }
            assertEquals(Transfer.COMPLETE, complete.state)
            assertEquals(total, complete.total)
            assertEquals(total, complete.count)
            repeat(total) { index ->
                val bytes = OfflineLibrary.readCompletedChapterPage(context, chapterId, index)
                assertNotNull("Downloaded page $index is unavailable after process restart", bytes)
                checkNotNull(bytes)
                assertEquals(evidence.required("page.$index.sha256"), sha256(bytes.inputStream()))
                assertEquals(evidence.required("page.$index.bytes").toLong(), bytes.size.toLong())
                assertDecodes(library.file(complete, index))
            }
            val exports = File(root, "exports")
            require(!exports.exists()) { "Offline exports already exist for this run" }
            check(exports.mkdirs())
            val cbz = File(exports, "$chapterId.cbz")
            val pdf = File(exports, "$chapterId.pdf")
            ChapterExport(complete, true, 0).write(context, library, Uri.fromFile(cbz))
            validateArchive(cbz, total, evidence)
            ChapterExport(complete, false, 0).write(context, library, Uri.fromFile(pdf))
            validatePdf(pdf, total)
            repeat(total) { index ->
                assertEquals(evidence.required("page.$index.sha256"), sha256(library.file(complete, index)))
            }
            assertEquals(0, unexpectedFetches.get())
            assertEquals(0, context.suppressedStarts.get())
            assertFalse("Offline verification regained internet", hasPhysicalInternet(base))
            evidence.setProperty("verifyPid", Process.myPid().toString())
            evidence.setProperty("offlineVerified", "true")
            evidence.setProperty("cbzBytes", cbz.length().toString())
            evidence.setProperty("cbzSha256", sha256(cbz))
            evidence.setProperty("pdfBytes", pdf.length().toString())
            evidence.setProperty("pdfSha256", sha256(pdf))
            evidence.setProperty("stage", "verified")
            saveEvidence(root, evidence)
            Log.i(TAG, "run=$run chapter=$chapterId pages=$total state=OFFLINE_EXPORT_VERIFIED")
        } finally {
            withContext(NonCancellable) { releaseOwned(library, chapterId) }
        }
    }

    private fun cleanup(base: Context, root: File, run: String) {
        readEvidence(root, run)
        val expectedParent = File(base.noBackupFilesDir, "jm-live-download-tests").canonicalFile
        check(root.canonicalFile.parentFile == expectedParent)
        val context = IsolatedContext(base, root, run)
        PREFERENCES.forEach { name -> base.deleteSharedPreferences(context.preferenceName(name)) }
        check(root.deleteRecursively())
        assertFalse(root.exists())
        Log.i(TAG, "run=$run state=CLEANED")
    }

    private data class Selection(
        val albumId: String,
        val chapterId: String,
        val order: Int,
        val images: List<JmImage>
    )

    private suspend fun selectChapter(client: JmApiClient, album: String?): Selection =
        withContext(Dispatchers.IO) {
            val candidates = album?.let(::listOf) ?: client
                .search(ComicFilters().request("\u539f\u795e", 1))
                .content().map { it.id() }.distinct().take(MAX_SEARCH_CANDIDATES)
            for (albumId in candidates) {
                try {
                    val detail = client.getAlbum(albumId)
                    val chapters = detail.photoMetas().orEmpty()
                        .sortedBy { it.sortOrder() }
                        .take(MAX_CHAPTERS_PER_ALBUM)
                    for (chapter in chapters) {
                        val images = client.getPhoto(chapter.id()).images().orEmpty()
                        if (images.size in 2..MAX_PAGES &&
                            images.map { it.sortOrder() }.distinct().size == images.size
                        ) {
                            return@withContext Selection(albumId, chapter.id(), chapter.sortOrder(), images)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Try the next public search result without logging its title or response body.
                }
            }
            error("No readable public chapter within the $MAX_PAGES-page test limit")
        }

    private fun newLibrary(
        context: IsolatedContext,
        pages: suspend (String) -> List<suspend () -> ByteArray> = {
            error("The isolated live test must provide its page loader")
        }
    ): OfflineLibrary = OfflineLibrary(
        context = context,
        videoCacheDirectory = File(context.filesDir, "unused-video-cache"),
        databaseProvider = PrivateDatabase(context),
        pages = pages
    )

    private suspend fun awaitChapter(
        library: OfflineLibrary,
        id: String,
        ready: (LocalChapter) -> Boolean
    ): LocalChapter = withTimeout(DOWNLOAD_TIMEOUT) {
        library.chapters.first { entries -> entries.any { it.id == id && ready(it) } }
            .single { it.id == id }
    }

    private fun flushPreferences(context: IsolatedContext) {
        PREFERENCES.forEach { check(context.getSharedPreferences(it, 0).edit().commit()) }
    }

    private fun counts(attempts: AtomicIntegerArray) =
        (0 until attempts.length()).joinToString(",") { attempts.get(it).toString() }

    private fun assertDecodes(file: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        assertTrue(bounds.outWidth > 0 && bounds.outHeight > 0)
        val decoded = BitmapFactory.decodeFile(
            file.path,
            BitmapFactory.Options().apply {
                inSampleSize = imageSampleSize(bounds.outWidth, bounds.outHeight, 128, 262_144)
            }
        )
        assertNotNull("Downloaded page cannot be decoded", decoded)
        decoded?.recycle()
    }

    private fun validateArchive(file: File, total: Int, evidence: Properties) {
        assertTrue(file.length() > 0)
        ZipFile(file).use { archive ->
            val entries = archive.entries().asSequence().filterNot { it.isDirectory }.toList()
            val pages = entries.filterNot { it.name == "ComicInfo.xml" }
            assertEquals(total, pages.size)
            pages.forEachIndexed { index, entry ->
                assertFalse(entry.name.startsWith("/") || ".." in entry.name.split('/'))
                assertEquals(
                    evidence.required("page.$index.sha256"),
                    sha256(archive.getInputStream(entry))
                )
            }
            val metadata = checkNotNull(archive.getEntry("ComicInfo.xml"))
            archive.getInputStream(metadata).use { stream ->
                val parser = Xml.newPullParser()
                parser.setInput(stream, "UTF-8")
                var pageCount: Int? = null
                while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType == XmlPullParser.START_TAG && parser.name == "PageCount") {
                        pageCount = parser.nextText().toInt()
                    }
                    parser.next()
                }
                assertEquals(total, pageCount)
            }
        }
    }

    private fun validatePdf(file: File, total: Int) {
        assertTrue(file.length() > 0)
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { input ->
            PdfRenderer(input).use { renderer ->
                assertEquals(total, renderer.pageCount)
                repeat(total) { index ->
                    renderer.openPage(index).use { page ->
                        assertTrue(page.width > 0 && page.height > 0)
                        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                        try {
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        }
    }

    private fun readEvidence(root: File, run: String): Properties =
        Properties().apply {
            val file = File(root, "evidence.properties")
            assertTrue("The isolated run evidence is missing", file.isFile)
            file.inputStream().use(::load)
            assertEquals("The evidence belongs to another test", OWNER, required("owner"))
            assertEquals("The evidence belongs to another run", run, required("run"))
        }

    private fun Properties.required(name: String): String =
        checkNotNull(getProperty(name)) { "Missing required live-test evidence: $name" }

    private fun saveEvidence(root: File, evidence: Properties) {
        val destination = File(root, "evidence.properties")
        val temporary = File(root, "evidence.properties.part")
        temporary.outputStream().use { evidence.store(it, "Isolated live JM download evidence") }
        try {
            Files.move(
                temporary.toPath(), destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun sha256(file: File): String = sha256(file.inputStream())

    private fun sha256(input: InputStream): String = input.use {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val count = it.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    private fun hasPhysicalInternet(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        return manager.allNetworks.any { network ->
            val capabilities = manager.getNetworkCapabilities(network) ?: return@any false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                listOf(
                    NetworkCapabilities.TRANSPORT_WIFI,
                    NetworkCapabilities.TRANSPORT_CELLULAR,
                    NetworkCapabilities.TRANSPORT_ETHERNET,
                    NetworkCapabilities.TRANSPORT_USB
                ).any(capabilities::hasTransport)
        }
    }

    private fun assertFreshProcess() {
        check(companionField(OfflineLibrary::class.java, "instance").value() == null) {
            "Force-stop the app first; the real offline singleton is already initialized"
        }
        check(!TransferService.running)
        check(companionField(TransferService::class.java, "active").value() == null)
        check(companionField(TransferService::class.java, "retained").value() == null)
        check((companionField(TransferService::class.java, "watchedKeys").value() as Set<*>).isEmpty())
        check((companionField(TransferService::class.java, "postedKeys").value() as Set<*>).isEmpty())
    }

    private suspend fun releaseOwned(library: OfflineLibrary, chapterId: String?) =
        withContext(Dispatchers.Main) {
            val retained = companionField(TransferService::class.java, "retained")
            if (retained.value() === library) {
                val active = companionField(TransferService::class.java, "active")
                check(active.value() == null || active.value() === library)
                check(!TransferService.running)
                check((companionField(TransferService::class.java, "postedKeys").value() as Set<*>).isEmpty())
                @Suppress("UNCHECKED_CAST")
                val watched = companionField(TransferService::class.java, "watchedKeys")
                    .value() as MutableSet<String>
                check(chapterId != null && watched.all { it == "c$chapterId" })
                // Only detach our identity; releaseForTests must not cancel old user notifications.
                watched.remove("c$chapterId")
                if (active.value() === library) active.setValue(null)
                retained.setValue(null)
            } else {
                check(retained.value() == null)
            }
            library.releaseForTests(skipTransferServiceCleanup = true)
        }

    private class CompanionField(
        private val field: java.lang.reflect.Field
    ) {
        fun value(): Any? = field.get(null)
        fun setValue(value: Any?) = field.set(null, value)
    }

    private fun companionField(type: Class<*>, name: String): CompanionField {
        val field = type.getDeclaredField(name).apply { isAccessible = true }
        return CompanionField(field)
    }

    private class IsolatedContext(base: Context, private val root: File, private val run: String) :
        ContextWrapper(base) {
        val suppressedStarts = AtomicInteger()

        fun preferenceName(name: String): String {
            require(name in PREFERENCES) { "Unexpected preference namespace in isolated test" }
            return "jm_live_${run}_$name"
        }

        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
        override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
        override fun getNoBackupFilesDir(): File = File(root, "no-backup").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            baseContext.getSharedPreferences(preferenceName(name), mode)

        override fun startForegroundService(service: Intent): ComponentName? {
            check(service.component?.className == TransferService::class.java.name)
            suppressedStarts.incrementAndGet()
            throw IllegalStateException("Foreground service is not part of this isolated live test")
        }
    }

    private class PrivateDatabase(context: Context) : SQLiteOpenHelper(
        context, File(context.filesDir, "unused-media.db").absolutePath, null, 1
    ), DatabaseProvider {
        override fun onCreate(db: SQLiteDatabase) = Unit
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    companion object {
        private const val TAG = "JmLiveDownload"
        private const val OWNER = "app.dualdeck.hanjm.RealJmDownloadTest.v1"
        private const val DOWNLOAD_TIMEOUT = 300_000L
        private const val MAX_PAGES = 30
        private const val MAX_SEARCH_CANDIDATES = 12
        private const val MAX_CHAPTERS_PER_ALBUM = 3
        private val PREFERENCES = setOf(
            "offline_chapters", "offline_local_documents", "video_file_saves",
            "hanime_download_settings", "offline_video_groups", "offline_video_versions",
            "offline_task_times", "chapter_export_tasks", "chapter_export_files",
            "offline_video_group_catalog", "offline_progress", "video_download_directory"
        )
    }
}
