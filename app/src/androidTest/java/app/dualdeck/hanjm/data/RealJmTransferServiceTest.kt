package app.dualdeck.hanjm.data

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Process
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.media3.database.DatabaseProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.ui.OfflineScreen
import io.github.jukomu.jmcomic.api.model.JmImage
import io.github.jukomu.jmcomic.core.client.impl.JmApiClient
import java.io.File
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/**
 * Opt-in live download through the production service. All media and metadata
 * use a run-specific library; the empty host never starts MainActivity or login.
 */
class RealJmTransferServiceTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun realChapterUsesProductionServiceAndNotificationActions() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("network") == "yes" && arguments.containsKey("jmServiceRun"))
        val run = checkNotNull(arguments.getString("jmServiceRun"))
        require(run.matches(Regex("[A-Za-z0-9][A-Za-z0-9_-]{7,47}")))
        val album = arguments.getString("jmServiceAlbum")
        require(album == null || album.matches(Regex("[0-9]{1,32}")))
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = base.getSystemService(NotificationManager::class.java)
        assertFreshProcess()
        check(hasPhysicalInternet(base)) { "The live service test requires validated internet" }
        check(base.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) { "Grant notification permission outside the test" }
        check(manager.areNotificationsEnabled())
        check(manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE)
        check(manager.activeNotifications.none(::isTransferNotification)) {
            "Existing transfer notifications must not be replaced"
        }

        val parent = File(base.noBackupFilesDir, "jm-live-service-tests").canonicalFile
        val root = File(parent, run).canonicalFile
        check(root.parentFile == parent && !root.exists())
        val evidenceDirectory = File(base.cacheDir, "jm-service-evidence").canonicalFile
        val evidenceFile = File(evidenceDirectory, "$run.properties").canonicalFile
        check(evidenceFile.parentFile == evidenceDirectory && !evidenceFile.exists())
        check(root.mkdirs())
        check(evidenceDirectory.isDirectory || evidenceDirectory.mkdirs())
        val context = IsolatedContext(base, root, run)
        val evidence = Properties().apply {
            setProperty("owner", OWNER)
            setProperty("run", run)
            setProperty("pid", Process.myPid().toString())
            setProperty("stage", "preparing")
            setProperty("foregroundServiceBypassed", "false")
            setProperty("mainActivityStarted", "false")
        }
        var client: JmApiClient? = null
        var library: OfflineLibrary? = null
        var scenario: ActivityScenario<ComponentActivity>? = null
        var failure: Throwable? = null
        try {
            saveEvidence(evidenceFile, evidence)
            val liveClient = withContext(Dispatchers.IO) {
                JmRepository.createClient().get(45, TimeUnit.SECONDS)
            }
            client = liveClient
            val selection = selectChapter(liveClient, album)
            val chapter = LocalChapter(
                id = selection.chapterId,
                title = "JM service fixture ${selection.chapterId}",
                albumId = selection.albumId
            )
            val key = "c${chapter.id}"
            val attempts = AtomicIntegerArray(selection.images.size)
            val pauseGate = AtomicBoolean(true)
            val firstGateEntered = CompletableDeferred<Unit>()
            val firstGateExited = CompletableDeferred<Unit>()
            val resumedGateEntered = CompletableDeferred<Unit>()
            val backgroundRelease = CompletableDeferred<Unit>()
            val isolatedLibrary = withContext(Dispatchers.Main) {
                OfflineLibrary(
                    context,
                    videoCacheDirectory = File(context.filesDir, "video-cache"),
                    databaseProvider = PrivateDatabase(context),
                    pages = { requested ->
                        check(requested == chapter.id)
                        selection.images.mapIndexed { index, image ->
                            suspend {
                                if (index == 1) {
                                    if (pauseGate.get()) {
                                        firstGateEntered.complete(Unit)
                                        try {
                                            awaitCancellation()
                                        } finally {
                                            firstGateExited.complete(Unit)
                                        }
                                    } else {
                                        resumedGateEntered.complete(Unit)
                                        backgroundRelease.await()
                                    }
                                }
                                attempts.incrementAndGet(index)
                                withContext(Dispatchers.IO) { liveClient.fetchImageBytes(image) }
                            }
                        }
                    }
                )
            }
            library = isolatedLibrary
            // Guard the service fallback as well as active/retained: it must
            // never construct a library from the application's normal files.
            withContext(Dispatchers.Main) {
                check(singleton().get(null) == null)
                singleton().set(null, isolatedLibrary)
            }
            assertOwnedLibrary(isolatedLibrary)
            val host = ActivityScenario.launch<ComponentActivity>(
                Intent(base, ComponentActivity::class.java)
            )
            scenario = host
            host.onActivity { activity ->
                val uiContext = IsolatedContext(activity, root, run)
                activity.setContent {
                    CompositionLocalProvider(LocalContext provides uiContext) {
                        MaterialTheme {
                            OfflineScreen(Modifier, libraryOverride = isolatedLibrary, back = {})
                        }
                    }
                }
            }
            compose.onNodeWithText(DOWNLOADS).assertIsDisplayed()
            withContext(Dispatchers.Main) { isolatedLibrary.enqueue(chapter) }
            withTimeout(DOWNLOAD_TIMEOUT) { firstGateEntered.await() }
            val partial = awaitChapter(isolatedLibrary, chapter.id) {
                it.state == Transfer.ACTIVE && it.count == 1
            }
            waitFor {
                TransferService.running && manager.activeNotifications.any {
                    it.id == NOTIFICATION_ID && it.notification.contentIntent != null
                } && taskActions(manager, key) == listOf(PAUSE, CANCEL)
            }
            assertOwnedLibrary(isolatedLibrary)
            compose.onNodeWithText(chapter.title).assertIsDisplayed()
            compose.onNodeWithText(chapterCaption(partial, ACTIVE_CAPTION), useUnmergedTree = true)
                .assertIsDisplayed()
            val firstPage = isolatedLibrary.file(partial, 0)
            val firstHash = digest(firstPage)
            val firstModified = firstPage.lastModified()
            evidence.setProperty("albumId", selection.albumId)
            evidence.setProperty("chapterId", chapter.id)
            evidence.setProperty("pageCount", selection.images.size.toString())
            evidence.setProperty("foregroundNotificationObserved", "true")
            evidence.setProperty("nativeQueueInitialProgressObserved", "true")

            taskAction(manager, key, PAUSE).send()
            withTimeout(10_000) { firstGateExited.await() }
            val paused = awaitChapter(isolatedLibrary, chapter.id) { it.state == Transfer.PAUSED }
            assertEquals(1, paused.count)
            assertEquals(1, attempts.get(0))
            for (index in 1 until attempts.length()) assertEquals(0, attempts.get(index))
            waitFor { taskActions(manager, key) == listOf(RESUME, CANCEL) }
            compose.onNodeWithText(chapterCaption(paused, PAUSED), useUnmergedTree = true)
                .assertIsDisplayed()
            assertOwnedLibrary(isolatedLibrary)
            evidence.setProperty("notificationPauseVerified", "true")

            pauseGate.set(false)
            taskAction(manager, key, RESUME).send()
            withTimeout(10_000) { resumedGateEntered.await() }
            awaitChapter(isolatedLibrary, chapter.id) { it.state == Transfer.ACTIVE && it.count == 1 }
            waitFor { TransferService.running && taskActions(manager, key) == listOf(PAUSE, CANCEL) }
            assertOwnedLibrary(isolatedLibrary)
            evidence.setProperty("notificationResumeVerified", "true")
            host.moveToState(Lifecycle.State.CREATED)
            assertEquals(Lifecycle.State.CREATED, host.state)
            assertTrue(TransferService.running)
            backgroundRelease.complete(Unit)
            val completed = awaitChapter(isolatedLibrary, chapter.id) {
                it.state == Transfer.COMPLETE || it.state == Transfer.FAILED
            }
            assertEquals("The real service download failed", Transfer.COMPLETE, completed.state)
            assertEquals(selection.images.size, completed.count)
            assertEquals(completed.total, completed.count)
            assertEquals(Lifecycle.State.CREATED, host.state)
            waitFor {
                !TransferService.running && manager.activeNotifications.any {
                    it.id == COMPLETED_ID &&
                        it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ==
                        COMPLETED &&
                        it.notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                            ?.map(CharSequence::toString) == listOf(chapter.title)
                }
            }
            assertOwnedLibrary(isolatedLibrary)
            var totalBytes = 0L
            withContext(Dispatchers.IO) {
                repeat(completed.total) { index ->
                    assertEquals("Page $index was fetched more or less than once", 1, attempts.get(index))
                    val file = isolatedLibrary.file(completed, index)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.path, bounds)
                    assertTrue("Downloaded page $index is invalid", bounds.outWidth > 0 && bounds.outHeight > 0)
                    evidence.setProperty("page.$index.sha256", digest(file))
                    totalBytes += file.length()
                }
                assertEquals(firstHash, digest(firstPage))
                assertEquals(firstModified, firstPage.lastModified())
                assertFalse(
                    checkNotNull(firstPage.parentFile).listFiles().orEmpty().any { it.extension == "part" }
                )
            }
            host.moveToState(Lifecycle.State.RESUMED)
            compose.onNodeWithText(chapter.title).assertIsDisplayed()
            compose.onNodeWithText(chapterCaption(completed, COMPLETE_CAPTION), useUnmergedTree = true)
                .assertIsDisplayed()
            evidence.setProperty("nativeQueueCompletedStateObserved", "true")
            evidence.setProperty("completedWhileHostStopped", "true")
            evidence.setProperty("completionNotificationVerified", "true")
            evidence.setProperty("firstPageReusedWithoutRefetch", "true")
            evidence.setProperty("pageBytes", totalBytes.toString())
            evidence.setProperty("requests", (0 until attempts.length()).joinToString(",") { "${attempts.get(it)}" })
            evidence.setProperty("serviceStarts", context.serviceStarts.get().toString())
            assertTrue(context.serviceStarts.get() > 0)
            evidence.setProperty("stage", "verified")
        } catch (error: Throwable) {
            failure = error
            evidence.setProperty("stage", "failed")
            evidence.setProperty("failureType", error.javaClass.name)
        } finally {
            withContext(NonCancellable) {
                try {
                    scenario?.close()
                    library?.let { owned ->
                        assertOwnedLibrary(owned)
                        withContext(Dispatchers.Main) { owned.pauseAll() }
                        context.stopService(Intent(context, TransferService::class.java))
                        waitFor { !TransferService.running }
                        withContext(Dispatchers.Main) {
                            assertOwnedLibrary(owned)
                            owned.releaseForTests()
                            singleton().set(null, null)
                        }
                        assertFreshProcess()
                    }
                    withContext(Dispatchers.IO) { client?.close() }
                    PREFERENCES.forEach { base.deleteSharedPreferences(context.preferenceName(it)) }
                    check(root.canonicalFile.parentFile == parent)
                    check(root.deleteRecursively())
                    check(!root.exists())
                    evidence.setProperty("isolatedDataCleaned", "true")
                    evidence.setProperty("serviceStoppedAfterCleanup", (!TransferService.running).toString())
                } catch (cleanupError: Throwable) {
                    evidence.setProperty("isolatedDataCleaned", "false")
                    evidence.setProperty("cleanupFailureType", cleanupError.javaClass.name)
                    val original = failure
                    if (original == null) failure = cleanupError else original.addSuppressed(cleanupError)
                } finally {
                    saveEvidence(evidenceFile, evidence)
                }
            }
        }
        failure?.let { throw it }
        Log.i(TAG, "run=$run pages=${evidence.getProperty("pageCount")} state=SERVICE_VERIFIED_AND_CLEANED")
        Unit
    }

    private data class Selection(val albumId: String, val chapterId: String, val images: List<JmImage>)

    private fun chapterCaption(chapter: LocalChapter, status: String) =
        "\u6f2b\u753b \u00b7 ${chapter.count}/${chapter.total} \u00b7 $status"

    private suspend fun selectChapter(client: JmApiClient, album: String?): Selection =
        withContext(Dispatchers.IO) {
            val candidates = album?.let(::listOf) ?: client
                .search(ComicFilters().request("\u539f\u795e", 1))
                .content().map { it.id() }.distinct().take(12)
            for (albumId in candidates) {
                try {
                    for (chapter in client.getAlbum(albumId).photoMetas().orEmpty()
                        .sortedBy { it.sortOrder() }.take(3)
                    ) {
                        val images = client.getPhoto(chapter.id()).images().orEmpty()
                        if (images.size in 2..30 &&
                            images.map { it.sortOrder() }.distinct().size == images.size
                        ) return@withContext Selection(albumId, chapter.id(), images)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Skip unusable public results without logging response bodies.
                }
            }
            error("No readable public chapter within the 30-page test limit")
        }

    private suspend fun awaitChapter(
        library: OfflineLibrary,
        id: String,
        ready: (LocalChapter) -> Boolean
    ): LocalChapter = withTimeout(DOWNLOAD_TIMEOUT) {
        library.chapters.first { entries -> entries.any { it.id == id && ready(it) } }.single { it.id == id }
    }

    private suspend fun waitFor(condition: () -> Boolean) = withTimeout(10_000) {
        while (!condition()) delay(100)
    }

    private fun taskNotification(manager: NotificationManager, key: String) =
        manager.activeNotifications.firstOrNull {
            it.tag == TransferService.TASK_TAG && it.id == key.hashCode()
        }?.notification

    private fun taskActions(manager: NotificationManager, key: String) =
        taskNotification(manager, key)?.actions?.map { it.title.toString() }

    private fun taskAction(manager: NotificationManager, key: String, title: String) =
        checkNotNull(taskNotification(manager, key)?.actions?.singleOrNull {
            it.title.toString() == title
        }?.actionIntent) { "The expected transfer action was not posted" }

    private fun isTransferNotification(notification: android.service.notification.StatusBarNotification) =
        notification.id in setOf(NOTIFICATION_ID, COMPLETED_ID, FAILED_ID) ||
            notification.tag == TransferService.TASK_TAG

    private fun singleton() = field(OfflineLibrary::class.java, "instance")

    private fun field(type: Class<*>, name: String) =
        type.getDeclaredField(name).apply { isAccessible = true }

    private fun assertFreshProcess() {
        check(singleton().get(null) == null) { "Force-stop the dedicated test app first" }
        check(!TransferService.running)
        check(field(TransferService::class.java, "active").get(null) == null)
        check(field(TransferService::class.java, "retained").get(null) == null)
        check((field(TransferService::class.java, "watchedKeys").get(null) as Set<*>).isEmpty())
        check((field(TransferService::class.java, "postedKeys").get(null) as Set<*>).isEmpty())
    }

    private fun assertOwnedLibrary(library: OfflineLibrary) {
        check(singleton().get(null) === library) { "The isolated library lost singleton ownership" }
        listOf("active", "retained").forEach { name ->
            val value = field(TransferService::class.java, name).get(null)
            check(value == null || value === library) { "A different transfer library became active" }
        }
    }

    private fun hasPhysicalInternet(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        return manager.allNetworks.any { network ->
            val capabilities = manager.getNetworkCapabilities(network) ?: return@any false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                listOf(
                    NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR,
                    NetworkCapabilities.TRANSPORT_ETHERNET, NetworkCapabilities.TRANSPORT_USB
                ).any(capabilities::hasTransport)
        }
    }

    private fun digest(file: File): String = file.inputStream().use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun saveEvidence(file: File, evidence: Properties) {
        file.outputStream().use { evidence.store(it, "Isolated live JM production service evidence") }
    }

    private class IsolatedContext(base: Context, private val root: File, private val run: String) :
        ContextWrapper(base) {
        val serviceStarts = AtomicInteger()
        fun preferenceName(name: String): String {
            require(name in PREFERENCES) { "Unexpected isolated preference namespace: $name" }
            return "jm_service_${run}_$name"
        }

        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
        override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
        override fun getNoBackupFilesDir(): File = File(root, "no-backup").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            baseContext.getSharedPreferences(preferenceName(name), mode)

        override fun startForegroundService(service: Intent): ComponentName? {
            check(service.component?.className == TransferService::class.java.name)
            serviceStarts.incrementAndGet()
            return baseContext.startForegroundService(service)
        }
    }

    private class PrivateDatabase(context: Context) : SQLiteOpenHelper(
        context, File(context.filesDir, "media.db").absolutePath, null, 1
    ), DatabaseProvider {
        override fun onCreate(db: SQLiteDatabase) = Unit
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    companion object {
        private const val TAG = "JmLiveService"
        private const val OWNER = "app.dualdeck.hanjm.RealJmTransferServiceTest.v1"
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 37
        private const val COMPLETED_ID = 38
        private const val FAILED_ID = 39
        private const val DOWNLOAD_TIMEOUT = 300_000L
        private const val DOWNLOADS = "\u4e0b\u8f7d\u4e0e\u79bb\u7ebf"
        private const val PAUSE = "\u6682\u505c"
        private const val CANCEL = "\u53d6\u6d88"
        private const val RESUME = "\u7ee7\u7eed"
        private const val PAUSED = "\u5df2\u6682\u505c"
        private const val COMPLETED = "\u4e0b\u8f7d\u5b8c\u6210"
        private const val ACTIVE_CAPTION = "\u4e0b\u8f7d\u4e2d"
        private const val COMPLETE_CAPTION = "\u5df2\u5b8c\u6210"
        private val PREFERENCES = setOf(
            "offline_chapters", "offline_local_documents", "video_file_saves",
            "hanime_download_settings", "offline_video_groups", "offline_video_versions",
            "offline_task_times", "chapter_export_tasks", "chapter_export_files",
            "offline_video_group_catalog", "offline_progress", "video_download_directory",
            "comic_export_settings", "reader_settings", "download_queue_settings"
        )
    }
}
