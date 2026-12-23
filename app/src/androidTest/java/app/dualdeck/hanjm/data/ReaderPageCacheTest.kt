package app.dualdeck.hanjm.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.swipeUp
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.ui.ComicRetainedState
import app.dualdeck.hanjm.ui.ComicScreen
import io.github.jukomu.jmcomic.api.model.JmImage
import io.github.jukomu.jmcomic.core.client.impl.JmApiClient
import io.github.jukomu.jmcomic.core.config.JmConfiguration
import io.github.jukomu.jmcomic.core.net.provider.JmDomainManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.CookieManager
import java.util.Properties
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReaderPageCacheTest {
    @get:Rule val compose = createComposeRule()

    private data class Fixture(
        val albumId: String,
        val chapterId: String,
        val title: String,
        val images: List<JmImage>,
        val bytes: List<ByteArray>,
        val httpFixture: Boolean = false
    )

    @Test
    fun persistentManifestAndPageOpenWithoutNetworkAndClearPreservesDownloads() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = newFixture("reader-cache-unit-${UUID.randomUUID()}")
        val downloaded = File(context.filesDir, "chapters/${fixture.chapterId}/0.page")
        val downloadBytes = png(Color.GREEN)
        val pageCache = pageCache(context)
        val chapterCache = chapterCache(context)
        downloaded.parentFile?.mkdirs()
        downloaded.writeBytes(downloadBytes)
        try {
            seedCache(fixture, pageCache, chapterCache)
            val restored = JmRepository.readerChapterImages(context, fixture.chapterId)
            assertEquals(fixture.images.map(::imagePageCacheKey), restored.map(::imagePageCacheKey))
            restored.forEachIndexed { index, image ->
                val bitmap = JmRepository.imageBitmap(context, image, 100)
                assertEquals(bitmapColor(fixture.bytes[index]), bitmap.getPixel(50, 60))
                JmRepository.imageBitmap(context, image, 50)
            }
            val stats = JmRepository.readerPageCacheStats(context)
            assertTrue(stats.usedBytes > 0)
            assertEquals(260L * 1024L * 1024L, stats.maxBytes)
            assertTrue(stats.usedBytes <= stats.maxBytes)

            JmRepository.clearReaderPageCache(context)

            assertTrue(downloaded.isFile)
            assertArrayEquals(downloadBytes, downloaded.readBytes())
            assertEquals(null, pageCache.get(imagePageCacheKey(fixture.images.first()).storageKey()))
            assertEquals(null, chapterCache.get(fixture.chapterId))
        } finally {
            downloaded.delete()
            downloaded.parentFile?.delete()
            cleanupFixture(context, fixture)
        }
    }

    @Test
    fun completedDownloadedChapterPageBypassesReaderNetworkAfterCacheClear() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val chapterId = "9${System.currentTimeMillis()}"
        val bytes = png(Color.GREEN)
        val image = JmImage(
            "downloaded-photo",
            "downloaded-scramble",
            "1.png",
            "https://example.invalid/downloaded/1.png",
            "downloaded=true",
            1
        )
        val chapter = LocalChapter(
            id = chapterId,
            title = "Downloaded chapter",
            total = 1,
            count = 1,
            state = Transfer.COMPLETE
        )
        val prefs = context.getSharedPreferences("offline_chapters", 0)
        val page = File(context.filesDir, "chapters/$chapterId/0.page")
        page.parentFile?.mkdirs()
        page.writeBytes(bytes)
        check(prefs.edit().putString(chapterId, chapter.encode()).commit())
        try {
            JmRepository.clearReaderPageCache(context)
            val fixture = Fixture(
                albumId = "downloaded-album",
                chapterId = chapterId,
                title = "Downloaded chapter",
                images = listOf(image),
                bytes = listOf(bytes),
                httpFixture = true
            )
            withCountingHttpClient(fixture) { requests ->
                val bitmap = JmRepository.imageBitmap(
                    context = context,
                    image = image,
                    requestedWidth = 100,
                    chapterId = chapterId,
                    pageIndex = 0
                )
                assertEquals(Color.GREEN, bitmap.getPixel(50, 60))
                assertEquals("A complete downloaded page should not hit JM", 0, requests.get())
            }
        } finally {
            prefs.edit().remove(chapterId).commit()
            page.delete()
            page.parentFile?.delete()
            JmRepository.clearReaderPageCache(context)
        }
    }

    @Test
    fun firstHttpFetchIsPersistedAndReaderReopensWithoutFetchingAgain() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runId = "reader-http-${UUID.randomUUID().toString().take(12)}"
        val fixture = newFixture(runId, httpFixture = true)
        withCountingHttpClient(fixture) { requests ->
            try {
                prepareDownloadedFixture(context, fixture, requests)
                evictMemoryBitmaps()
                verifyPersistentFixture(context, runId, reopenReader = true)
                assertEquals("Reopening the reader fetched an already cached page", 2, requests.get())
            } finally {
                cleanupPersistentFixture(context, runId)
            }
        }
    }

    @Test
    fun readerRestoresPersistedSecondPageAfterProcessRestart() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val arguments = InstrumentationRegistry.getArguments()
        val phase = arguments.getString("readerCachePhase", "single")
        require(phase in setOf("single", "prepare", "verify", "cleanup"))
        val runId = arguments.getString("readerCacheRun")
            ?: "reader-cache-${UUID.randomUUID().toString().take(12)}"
        require(runId.matches(Regex("[A-Za-z0-9_-]{1,40}")))

        when (phase) {
            "prepare" -> {
                val fixture = newFixture(
                    runId,
                    httpFixture = arguments.getString("readerCachePopulate") == "http"
                )
                if (fixture.httpFixture) {
                    withCountingHttpClient(fixture) { requests ->
                        prepareDownloadedFixture(context, fixture, requests)
                    }
                } else {
                    preparePersistentFixture(context, fixture)
                }
            }
            "verify" -> {
                if (arguments.getString("readerCacheRequireOffline") == "true") {
                    val connectivity = context.getSystemService(ConnectivityManager::class.java)
                    fun hasValidatedPhysicalInternet(): Boolean = connectivity.allNetworks.any { network ->
                        val capabilities = connectivity.getNetworkCapabilities(network)
                        capabilities != null &&
                            capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                            capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                            listOf(
                                android.net.NetworkCapabilities.TRANSPORT_WIFI,
                                android.net.NetworkCapabilities.TRANSPORT_CELLULAR,
                                android.net.NetworkCapabilities.TRANSPORT_ETHERNET,
                                android.net.NetworkCapabilities.TRANSPORT_USB
                            ).any(capabilities::hasTransport)
                    }
                    compose.waitUntil(10_000) { !hasValidatedPhysicalInternet() }
                    assertFalse(
                        "The reader-cache verification still has validated physical internet",
                        hasValidatedPhysicalInternet()
                    )
                    val marker = markerFile(context, "reader-cache-album-$runId")
                    val properties = Properties().apply { marker.inputStream().use { load(it) } }
                    val originalProcess = checkNotNull(properties.getProperty("processId"))
                    assertTrue(
                        "The cache verification did not restart the application process",
                        originalProcess != android.os.Process.myPid().toString()
                    )
                }
                verifyPersistentFixture(context, runId)
            }
            "cleanup" -> cleanupPersistentFixture(context, runId)
            "single" -> {
                preparePersistentFixture(context, newFixture(runId))
                try {
                    verifyPersistentFixture(context, runId)
                } finally {
                    cleanupPersistentFixture(context, runId)
                }
            }
        }
    }

    @Test
    fun readerRestoresShortLastPageWithoutOverwritingHistory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runId = "reader-cache-short-${UUID.randomUUID().toString().take(12)}"
        val fixture = newFixture(runId, imageHeight = 120)
        preparePersistentFixture(context, fixture)
        try {
            verifyPersistentFixture(context, runId, expectLongPage = false)
        } finally {
            cleanupPersistentFixture(context, runId)
        }
    }

    private fun preparePersistentFixture(
        context: Context,
        fixture: Fixture,
        populatePages: (() -> Unit)? = null
    ) {
        val marker = markerFile(context, fixture.albumId)
        require(!marker.exists()) { "Fixture already exists; use a fresh readerCacheRun" }
        val store = ComicLibraryStore(context.getSharedPreferences("dual_deck_preferences", 0))
        require(store.history().none { it.albumId == fixture.albumId })
        require(!File(context.filesDir, "chapters/${fixture.chapterId}").exists())

        val pageCache = pageCache(context)
        val chapterCache = chapterCache(context)
        require(chapterCache.get(fixture.chapterId) == null)
        require(fixture.images.none { pageCache.get(imagePageCacheKey(it).storageKey()) != null })
        if (populatePages == null) {
            seedCache(fixture, pageCache, chapterCache)
        } else {
            try {
                populatePages()
            } catch (failure: Throwable) {
                cleanupFixture(context, fixture)
                throw failure
            }
            chapterCache.put(
                fixture.chapterId,
                ReaderChapterManifest.encode(fixture.chapterId, fixture.images)
            )
        }
        store.recordProgress(
            ComicLibraryItem(
                albumId = fixture.albumId,
                title = fixture.title,
                coverUrl = "",
                chapterId = fixture.chapterId,
                chapterTitle = "${fixture.title} chapter",
                pageIndex = 1
            )
        )
        marker.parentFile?.mkdirs()
        Properties().apply {
            setProperty("albumId", fixture.albumId)
            setProperty("chapterId", fixture.chapterId)
            setProperty("title", fixture.title)
            setProperty("httpFixture", fixture.httpFixture.toString())
            setProperty("processId", android.os.Process.myPid().toString())
        }.store(marker.outputStream(), "Android reader-cache test fixture")
    }

    private fun verifyPersistentFixture(
        context: Context,
        runId: String,
        expectLongPage: Boolean = true,
        reopenReader: Boolean = false
    ) {
        val marker = markerFile(context, "reader-cache-album-$runId")
        check(marker.isFile) { "Reader cache fixture was not prepared" }
        val properties = Properties().apply { marker.inputStream().use { load(it) } }
        val albumId = properties.getProperty("albumId")
        val chapterId = properties.getProperty("chapterId")
        val title = properties.getProperty("title")
        check(albumId != null && chapterId != null && title != null)
        val library = ComicLibraryStore(context.getSharedPreferences("dual_deck_preferences", 0))
        val progress = library.history().firstOrNull { it.albumId == albumId }
        assertNotNull("Persisted reading history missing after process restart", progress)
        assertEquals(chapterId, progress?.chapterId)
        assertEquals(1, progress?.pageIndex)

        val readerSettings = context.getSharedPreferences("reader_settings", 0)
        val hadPagedPreference = readerSettings.contains("paged")
        val originalPaged = readerSettings.getBoolean("paged", false)
        check(readerSettings.edit().putBoolean("paged", false).commit()) {
            "Could not force continuous reader mode for the regression test"
        }
        val showReader = mutableStateOf(true)
        val pageTwoDescription = "$title chapter 第2页"
        val fixture = newFixture(
            runId,
            albumId,
            chapterId,
            title,
            httpFixture = properties.getProperty("httpFixture") == "true"
        )
        val pageCache = pageCache(context)
        val cachedBytes = fixture.images.sumOf { image ->
            pageCache.get(imagePageCacheKey(image).storageKey())?.size ?: 0
        }
        try {
            compose.setContent {
                if (showReader.value) {
                    ComicScreen(
                        retainedState = ComicRetainedState(),
                        resumeRequest = progress
                    )
                }
            }
            compose.waitUntil(15_000) {
                runCatching {
                    compose.onNodeWithContentDescription(pageTwoDescription).assertIsDisplayed()
                }.isSuccess
            }
            compose.onNodeWithContentDescription(pageTwoDescription).assertIsDisplayed()
            compose.onNodeWithText("2 / 2").assertDoesNotExist()
            compose.waitUntil(5_000) {
                library.history().firstOrNull { it.albumId == albumId }?.updatedAt
                    ?.let { it > checkNotNull(progress).updatedAt } == true
            }
            val checkpoint = library.history().firstOrNull { it.albumId == albumId }
            assertNotNull("Restored reading history disappeared", checkpoint)
            assertEquals(chapterId, checkpoint?.chapterId)
            assertEquals("Restoration overwrote the saved second page", 1, checkpoint?.pageIndex)
            compose.onNodeWithContentDescription(pageTwoDescription).assertIsDisplayed()
            compose.onNodeWithText("2 / 2").assertDoesNotExist()
            if (expectLongPage) {
                val pageNode = compose.onNodeWithContentDescription(pageTwoDescription)
                    .fetchSemanticsNode()
                val viewportHeight = context.resources.displayMetrics.heightPixels
                assertTrue(
                    "Long page was shrunk: height=${pageNode.size.height}, viewport=$viewportHeight",
                    pageNode.size.height > viewportHeight
                )
                val initialTop = pageNode.positionInRoot.y
                compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
                compose.waitUntil(3_000) {
                    compose.onNodeWithContentDescription(pageTwoDescription)
                        .fetchSemanticsNode().positionInRoot.y < initialTop - 1f
                }
                val checkpointWindowEnd = SystemClock.uptimeMillis() + 800L
                compose.waitUntil(3_000) {
                    SystemClock.uptimeMillis() >= checkpointWindowEnd
                }
                assertTrue(
                    "Long page scrolled back to the top after the progress checkpoint",
                    compose.onNodeWithContentDescription(pageTwoDescription)
                        .fetchSemanticsNode().positionInRoot.y < initialTop - 1f
                )
                compose.onNodeWithContentDescription(pageTwoDescription).assertIsDisplayed()
                compose.onNodeWithText("2 / 2").assertDoesNotExist()
            }
            if (reopenReader) {
                compose.runOnIdle { showReader.value = false }
                compose.waitForIdle()
                evictMemoryBitmaps()
                compose.runOnIdle { showReader.value = true }
                compose.waitUntil(15_000) {
                    runCatching {
                        compose.onNodeWithContentDescription(pageTwoDescription).assertIsDisplayed()
                    }.isSuccess
                }
                compose.onNodeWithContentDescription(pageTwoDescription).assertIsDisplayed()
                assertEquals(
                    "Reopening overwrote the saved second page",
                    1,
                    library.history().firstOrNull { it.albumId == albumId }?.pageIndex
                )
            }
        } catch (failure: Throwable) {
            runCatching {
                compose.onRoot(useUnmergedTree = true).printToLog("ReaderPageCacheTest")
            }.onFailure(failure::addSuppressed)
            val checkpoint = library.history().firstOrNull { it.albumId == albumId }
            throw AssertionError(
                "Reader did not render the restored second page. " +
                    "albumId=$albumId, chapterId=$chapterId, " +
                    "savedPageIndex=${progress?.pageIndex}, " +
                    "checkpointPageIndex=${checkpoint?.pageIndex}, " +
                    "checkpointUpdatedAt=${checkpoint?.updatedAt}, cachedBytes=$cachedBytes. " +
                    "See ReaderPageCacheTest semantics in logcat.",
                failure
            )
        } finally {
            compose.runOnIdle { showReader.value = false }
            compose.waitForIdle()
            val restoreEditor = readerSettings.edit()
            if (hadPagedPreference) {
                restoreEditor.putBoolean("paged", originalPaged)
            } else {
                restoreEditor.remove("paged")
            }
            check(restoreEditor.commit()) { "Could not restore the reader mode preference" }
        }
    }

    private fun cleanupPersistentFixture(context: Context, runId: String) {
        val marker = markerFile(context, "reader-cache-album-$runId")
        if (!marker.isFile) return
        val properties = Properties().apply { marker.inputStream().use { load(it) } }
        val albumId = properties.getProperty("albumId") ?: return
        val chapterId = properties.getProperty("chapterId") ?: return
        val fixture = newFixture(
            runId,
            albumId,
            chapterId,
            properties.getProperty("title").orEmpty(),
            httpFixture = properties.getProperty("httpFixture") == "true"
        )
        cleanupFixture(context, fixture)
        ComicLibraryStore(context.getSharedPreferences("dual_deck_preferences", 0)).removeHistory(albumId)
        marker.delete()
        marker.parentFile?.delete()
    }

    private fun cleanupFixture(context: Context, fixture: Fixture) {
        val pageCache = pageCache(context)
        val chapterCache = chapterCache(context)
        fixture.images.forEach { image ->
            val key = imagePageCacheKey(image).storageKey()
            pageCache.get(key)?.let { pageCache.removeIfUnchanged(key, it, pageCache.generation()) }
        }
        chapterCache.get(fixture.chapterId)?.let {
            chapterCache.removeIfUnchanged(fixture.chapterId, it, chapterCache.generation())
        }
    }

    private fun seedCache(
        fixture: Fixture,
        pageCache: BoundedPageByteCache,
        chapterCache: BoundedPageByteCache
    ) {
        fixture.images.forEachIndexed { index, image ->
            pageCache.put(imagePageCacheKey(image).storageKey(), fixture.bytes[index])
        }
        chapterCache.put(
            fixture.chapterId,
            ReaderChapterManifest.encode(fixture.chapterId, fixture.images)
        )
    }

    private fun newFixture(
        runId: String,
        albumId: String = "reader-cache-album-$runId",
        chapterId: String = "reader-cache-chapter-$runId",
        title: String = "Reader cache $runId",
        imageHeight: Int = 2400,
        httpFixture: Boolean = false
    ): Fixture {
        val images = (1..2).map { page ->
            JmImage(
                if (httpFixture) "1" else "$chapterId-page-$page",
                if (httpFixture) "2" else "reader-cache-scramble-$runId",
                "$page.png",
                "https://example.invalid/$runId/$page.png",
                "reader-cache-run=$runId",
                page
            )
        }
        return Fixture(
            albumId,
            chapterId,
            title,
            images,
            listOf(png(Color.RED, imageHeight), png(Color.BLUE, imageHeight)),
            httpFixture
        )
    }

    private fun prepareDownloadedFixture(
        context: Context,
        fixture: Fixture,
        requests: AtomicInteger
    ) {
        preparePersistentFixture(context, fixture) {
            runBlocking {
                fixture.images.forEachIndexed { index, image ->
                    val bitmap = JmRepository.imageBitmap(context, image, 100)
                    assertEquals(bitmapColor(fixture.bytes[index]), bitmap.getPixel(50, 60))
                    assertEquals(index + 1, requests.get())
                    assertNotNull(
                        "The fetched page was not persisted",
                        pageCache(context).get(imagePageCacheKey(image).storageKey())
                    )
                }
            }
        }
        assertEquals("Every first page load must issue exactly one fixture HTTP request", 2, requests.get())
    }

    private suspend fun withCountingHttpClient(
        fixture: Fixture,
        block: suspend (AtomicInteger) -> Unit
    ) {
        val requests = AtomicInteger()
        // Intercept the SDK's HTTP boundary instead of pre-filling the page cache.
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                val index = fixture.images.indexOfFirst {
                    android.net.Uri.parse(it.url()).path == request.url.encodedPath
                }
                check(request.url.host == "example.invalid" && index >= 0) {
                    "Unexpected fixture request: ${request.url}"
                }
                requests.incrementAndGet()
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(fixture.bytes[index].toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()
        val domains = JmDomainManager(listOf("example.invalid")).apply { setInitialized(true) }
        val client = JmApiClient(
            JmConfiguration.Builder().retryTimes(0).cacheSize(0).build(),
            http,
            CookieManager(),
            domains
        )
        val field = JmRepository::class.java.getDeclaredField("clientFuture").apply { isAccessible = true }
        val original = synchronized(JmRepository) {
            field.get(JmRepository).also {
                field.set(JmRepository, CompletableFuture.completedFuture(client))
            }
        }
        try {
            block(requests)
        } finally {
            synchronized(JmRepository) { field.set(JmRepository, original) }
            client.close()
            http.connectionPool.evictAll()
            http.dispatcher.executorService.shutdown()
        }
    }

    private fun evictMemoryBitmaps() {
        val field = JmRepository::class.java.getDeclaredField("bitmapCache").apply { isAccessible = true }
        (field.get(JmRepository) as LruCache<*, *>).evictAll()
    }

    private fun markerFile(context: Context, runId: String): File =
        File(context.cacheDir, "reader-cache-integration/$runId/fixture.properties")

    private fun pageCache(context: Context) =
        BoundedPageByteCache(File(context.cacheDir, "jm-reader-pages"))

    private fun chapterCache(context: Context) =
        BoundedPageByteCache(
            File(context.cacheDir, "jm-reader-chapters"),
            ReaderChapterManifest.MAX_BYTES
        )

    private fun png(color: Int, height: Int = 2400): ByteArray {
        val bitmap = Bitmap.createBitmap(100, height, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(color)
            ByteArrayOutputStream().also {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun bitmapColor(bytes: ByteArray): Int {
        val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        return try {
            bitmap.getPixel(50, 60)
        } finally {
            bitmap.recycle()
        }
    }
}
