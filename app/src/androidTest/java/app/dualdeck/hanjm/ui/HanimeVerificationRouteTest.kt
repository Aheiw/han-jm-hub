package app.dualdeck.hanjm.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.media3.database.DatabaseProvider
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.MainActivity
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.JmSession
import app.dualdeck.hanjm.data.OfflineLibrary
import app.dualdeck.hanjm.data.RepositoryDebugFixtures
import app.dualdeck.hanjm.data.TransferService
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HanimeVerificationRouteTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test
    fun webVerificationCookieReturnsToTheSameSeparateSearchAndRetriesOnlyVideos() {
        val fixture = VerificationFixture(instrumentation.targetContext)
        try {
            fixture.install()
            ActivityScenario.launch<MainActivity>(
                Intent(instrumentation.targetContext, MainActivity::class.java)
            ).use { scenario ->
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("Video default").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithContentDescription("搜索模式").performClick()
                compose.onNodeWithText("分别搜").performClick()
                compose.onNodeWithTag("query-main").performTextReplacement("moon")
                compose.onNodeWithTag("query-comic").performTextReplacement("sun")
                compose.onNodeWithContentDescription("搜索").performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("Video moon").fetchSemanticsNodes().isNotEmpty() &&
                        compose.onAllNodesWithText("Comic sun").fetchSemanticsNodes().isNotEmpty()
                }
                compose.filterBy("jmcomic-tag:Fantasy")
                fixture.requireVerification.set(true)
                compose.filterBy("hanime-tag:Studio")
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("站点验证").fetchSemanticsNodes().isNotEmpty()
                }
                val comicRequestsBefore = fixture.comicRequests.toList()
                val videoRequestsBefore = fixture.videoRequests.size
                val challengedUrl = checkNotNull(fixture.challengeUrls.lastOrNull())
                assertEquals("/search", challengedUrl.toHttpUrl().encodedPath)
                assertEquals("moon", challengedUrl.toHttpUrl().queryParameter("query"))
                assertEquals("Studio", challengedUrl.toHttpUrl().queryParameter("tags[]"))
                compose.onNodeWithText("站点验证").performClick()
                compose.onNodeWithContentDescription("退出网页模式").assertIsDisplayed()
                compose.onNodeWithTag("mixed-feed-list").assertDoesNotExist()
                compose.waitUntil(10_000) {
                    var ready = false
                    scenario.onActivity { activity ->
                        ready = activity.window.decorView.findWebView()?.title == fixture.verificationTitle
                    }
                    ready
                }
                assertTrue(
                    "WebView did not open the exact URL that returned the challenge",
                    challengedUrl in fixture.webRequests
                )
                assertEquals(
                    "The native request and verification WebView must use the same user agent",
                    fixture.challengeUserAgents.first(),
                    fixture.webUserAgents.first()
                )
                assertEquals(fixture.savedTitle, fixture.preferences.getString("hanime_resume_title", null))
                assertEquals(HANIME_HOME_URL, fixture.preferences.getString("hanime_resume_title_url", null))
                assertEquals("Native video requests ran while verification was open",
                    videoRequestsBefore, fixture.videoRequests.size)

                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                compose.waitUntil(10_000) {
                    fixture.challengeUrls.size >= 2 &&
                        compose.onAllNodesWithTag("mixed-feed-list").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("query-main").assertTextContains("moon")
                compose.onNodeWithTag("query-comic").assertTextContains("sun")
                compose.onNodeWithText("Comic sun").assertIsDisplayed()
                compose.onNodeWithText("站点验证").assertIsDisplayed()
                compose.filterBy("hanime-tag:Studio", checkOnly = true)
                compose.filterBy("jmcomic-tag:Fantasy", checkOnly = true)
                assertEquals(
                    "Cancelling verification must retry only the challenged video source",
                    listOf("moon:Studio:1"),
                    fixture.videoRequests.drop(videoRequestsBefore)
                )
                assertEquals("Cancelling verification changed or reloaded comics",
                    comicRequestsBefore, fixture.comicRequests.toList())

                val webRequestsBeforeSuccess = fixture.webRequests.size
                fixture.acceptVerification.set(true)
                compose.onNodeWithText("站点验证").performClick()
                compose.waitUntil(10_000) {
                    fixture.webRequests.size > webRequestsBeforeSuccess &&
                        fixture.hasVerificationCookie(challengedUrl)
                }
                assertTrue(
                    "Verification did not revisit the challenged search URL",
                    challengedUrl in fixture.webRequests.drop(webRequestsBeforeSuccess)
                )
                compose.onNodeWithContentDescription("退出网页模式").performClick()
                compose.waitUntil(10_000) {
                    fixture.nativeCookieObserved.get() &&
                        compose.onAllNodesWithText("Video moon").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("query-main").assertTextContains("moon")
                compose.onNodeWithTag("query-comic").assertTextContains("sun")
                compose.onNodeWithText("Comic sun").assertIsDisplayed()
                compose.onNodeWithText("站点验证").assertDoesNotExist()
                assertEquals("Returning from verification changed or reloaded comics",
                    comicRequestsBefore, fixture.comicRequests.toList())
                assertEquals("Returning from verification did not retry exactly the retained video query",
                    listOf("moon:Studio:1", "moon:Studio:1"), fixture.videoRequests.drop(videoRequestsBefore))
                compose.filterBy("hanime-tag:Studio", checkOnly = true)
                compose.filterBy("jmcomic-tag:Fantasy", checkOnly = true)
            }
        } finally {
            fixture.close()
        }
    }

    private fun View.findWebView(): WebView? {
        if (this is WebView) return this
        if (this !is ViewGroup) return null
        for (index in 0 until childCount) {
            getChildAt(index).findWebView()?.let { return it }
        }
        return null
    }

    private class VerificationFixture(private val context: Context) {
        private val run = UUID.randomUUID().toString().replace("-", "")
        private val cookieName = "hanjm_verification_$run"
        private val cookieValue = "fixture_$run"
        val verificationTitle = "Verification fixture $run"
        val savedTitle = "Existing continue-watching title"
        val preferences: SharedPreferences = context.getSharedPreferences("dual_deck_preferences", 0)
        val requireVerification = AtomicBoolean(false)
        val acceptVerification = AtomicBoolean(false)
        val nativeCookieObserved = AtomicBoolean(false)
        val webRequests = CopyOnWriteArrayList<String>()
        val webUserAgents = CopyOnWriteArrayList<String>()
        val challengeUrls = CopyOnWriteArrayList<String>()
        val challengeUserAgents = CopyOnWriteArrayList<String>()
        val videoRequests = CopyOnWriteArrayList<String>()
        val comicRequests = CopyOnWriteArrayList<String>()
        private val previousClient = RepositoryDebugFixtures.hanimeClient
        private val previousSearch = RepositoryDebugFixtures.comicSearch
        private val previousTags = RepositoryDebugFixtures.comicHotTags
        private val previousWebRequests = HanimeWebViewDebugFixtures.interceptRequest
        private val libraryField = OfflineLibrary::class.java.getDeclaredField("instance")
            .apply { isAccessible = true }
        private var previousLibrary: OfflineLibrary? = null
        private var isolatedLibrary: OfflineLibrary? = null
        private var ownsIsolatedRoot = false
        private var preferencesChanged = false
        private val isolatedParent = File(context.cacheDir, "hanime-verification-tests").canonicalFile
        private val isolatedRoot = File(isolatedParent, run).canonicalFile
        private val isolatedPreferences = CopyOnWriteArraySet<String>()
        private val snapshots = listOf(
            PreferenceSnapshot(context, "dual_deck_preferences", setOf(
                "adult_acknowledged", "feed_size", "hanime_resume_url",
                "hanime_resume_title", "hanime_resume_title_url"
            )),
            PreferenceSnapshot(context, "reader_settings", setOf("personal")),
            PreferenceSnapshot(context, "jm_login_settings", setOf("remember", "changedInReader")),
            PreferenceSnapshot(context, "search_history", setOf("enabled"))
        )
        private val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            if (request.method != "GET" || path !in setOf("/", "/search")) {
                throw IOException("Unmapped verification fixture request")
            }
            val query = request.url.queryParameter("query").orEmpty().ifBlank { "default" }
            val tag = request.url.queryParameter("tags[]").orEmpty()
            val page = request.url.queryParameter("page") ?: "1"
            videoRequests += "$query:$tag:$page"
            val userAgent = request.header("User-Agent").orEmpty()
            val hasCookie = request.header("Cookie").orEmpty().split(';')
                .any { it.trim() == "$cookieName=$cookieValue" }
            if (requireVerification.get() && !hasCookie) {
                challengeUrls += request.url.toString()
                challengeUserAgents += userAgent
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(403).message("Fixture verification required")
                    .header("cf-mitigated", "challenge").body("".toResponseBody()).build()
            } else {
                if (requireVerification.get()) nativeCookieObserved.set(hasCookie)
                val html = "<div class='content-padding-new'>" +
                    "<div class='horizontal-card-item'><a href='/watch?v=verify_$run'></a>" +
                    "<img src='https://example.invalid/$run.png'>" +
                    "<div class='title'>Video $query</div>" +
                    "<div class='single-video-tag'><a>#Studio</a></div></div></div>"
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(html.toResponseBody()).build()
            }
        }.build()

        fun hasVerificationCookie(url: String): Boolean =
            CookieManager.getInstance().getCookie(url).orEmpty().split(';')
                .any { it.trim() == "$cookieName=$cookieValue" }

        fun install() {
            check(JmSession.member.value == null) { "Verification fixture requires a signed-out JM account" }
            check(previousWebRequests == null) { "Another WebView fixture is active" }
            installOfflineLibrary()
            preferencesChanged = true
            preferences.edit().putBoolean("adult_acknowledged", true)
                .putString("feed_size", FeedSize.NORMAL.name)
                .putString("hanime_resume_url", HANIME_HOME_URL)
                .putString("hanime_resume_title", savedTitle)
                .putString("hanime_resume_title_url", HANIME_HOME_URL).commit()
            context.getSharedPreferences("reader_settings", 0).edit().putBoolean("personal", false).commit()
            context.getSharedPreferences("jm_login_settings", 0).edit()
                .putBoolean("remember", false).putBoolean("changedInReader", false).commit()
            context.getSharedPreferences("search_history", 0).edit().putBoolean("enabled", false).commit()
            RepositoryDebugFixtures.hanimeClient = client
            RepositoryDebugFixtures.comicHotTags = { listOf("Fantasy") }
            RepositoryDebugFixtures.comicSearch = { query, page, _ ->
                val word = query.ifBlank { "default" }
                comicRequests += "$word:$page"
                ComicSearchPage(
                    listOf(ComicSummary("verify_$run", "Comic $word", emptyList(), listOf("Fantasy"), "")),
                    page, 1
                )
            }
            HanimeWebViewDebugFixtures.interceptRequest = { request ->
                webRequests += request.url.toString()
                webUserAgents += request.requestHeaders["User-Agent"].orEmpty()
                val cookieScript = if (acceptVerification.get()) {
                    """document.cookie = "$cookieName=$cookieValue; Path=/; Secure; SameSite=Lax";"""
                } else {
                    ""
                }
                val html = """<!doctype html><html><body><script>
                    $cookieScript
                    document.title = "$verificationTitle";
                    </script>Verification fixture</body></html>"""
                WebResourceResponse("text/html", "UTF-8", 200, "OK",
                    mapOf("Cache-Control" to "no-store"),
                    ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)))
            }
        }

        fun close() {
            HanimeWebViewDebugFixtures.interceptRequest = previousWebRequests
            RepositoryDebugFixtures.hanimeClient = previousClient
            RepositoryDebugFixtures.comicSearch = previousSearch
            RepositoryDebugFixtures.comicHotTags = previousTags
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                CookieManager.getInstance().setCookie(
                    HANIME_HOME_URL, "$cookieName=; Path=/; Max-Age=0; Secure; SameSite=Lax"
                )
                CookieManager.getInstance().flush()
            }
            if (preferencesChanged) snapshots.forEach { it.restore() }
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                isolatedLibrary?.let { library ->
                    check(libraryField.get(null) === library)
                    libraryField.set(null, previousLibrary)
                    library.releaseForTests(skipTransferServiceCleanup = true)
                    isolatedLibrary = null
                }
            }
            isolatedPreferences.forEach { context.deleteSharedPreferences(it) }
            if (ownsIsolatedRoot) {
                check(isolatedRoot.parentFile == isolatedParent)
                if (isolatedRoot.exists()) check(isolatedRoot.deleteRecursively())
            }
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }

        private fun installOfflineLibrary() {
            check(isolatedRoot.parentFile == isolatedParent && !isolatedRoot.exists())
            check(isolatedRoot.mkdirs())
            ownsIsolatedRoot = true
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                check(!TransferService.running) { "A transfer service is active" }
                for (field in listOf("active", "retained")) {
                    check(TransferService::class.java.getDeclaredField(field).apply {
                        isAccessible = true
                    }.get(null) == null) { "A transfer service still owns a library" }
                }
                previousLibrary = libraryField.get(null) as OfflineLibrary?
                previousLibrary?.let { library ->
                    for (field in listOf("jobs", "exportJobs", "fileSaveJobs", "retrying")) {
                        val jobs = OfflineLibrary::class.java.getDeclaredField(field).apply {
                            isAccessible = true
                        }.get(library) as Map<*, *>
                        check(jobs.isEmpty()) { "Existing transfers must finish before this test" }
                    }
                    val manager = OfflineLibrary::class.java.getDeclaredField("managerDelegate").apply {
                        isAccessible = true
                    }.get(library) as Lazy<*>
                    if (manager.isInitialized()) {
                        check((manager.value as DownloadManager).currentDownloads.none {
                            it.state in setOf(Download.STATE_QUEUED, Download.STATE_DOWNLOADING,
                                Download.STATE_RESTARTING, Download.STATE_REMOVING)
                        }) { "Existing video transfers must finish before this test" }
                    }
                }
                val isolated = object : ContextWrapper(context) {
                    override fun getApplicationContext(): Context = this
                    override fun getFilesDir(): File = File(isolatedRoot, "files").apply { mkdirs() }
                    override fun getCacheDir(): File = File(isolatedRoot, "cache").apply { mkdirs() }
                    override fun getNoBackupFilesDir(): File = File(isolatedRoot, "no-backup").apply { mkdirs() }
                    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                        val isolatedName = "hanime_verification_${run}_$name"
                        isolatedPreferences += isolatedName
                        return context.getSharedPreferences(isolatedName, mode)
                    }
                    override fun startForegroundService(service: Intent): android.content.ComponentName? =
                        error("No transfer may start from the verification fixture")
                }
                val database = object : SQLiteOpenHelper(
                    isolated, File(isolated.filesDir, "downloads.db").absolutePath, null, 1
                ), DatabaseProvider {
                    override fun onCreate(db: SQLiteDatabase) = Unit
                    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                }
                isolatedLibrary = OfflineLibrary(isolated, databaseProvider = database).also {
                    libraryField.set(null, it)
                }
            }
        }
    }

    private class PreferenceSnapshot(context: Context, name: String, private val keys: Set<String>) {
        private val preferences = context.getSharedPreferences(name, 0)
        private val previous = preferences.all.filterKeys { it in keys }

        fun restore() {
            check(preferences.edit().apply {
                keys.forEach(::remove)
                previous.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is Long -> putLong(key, value)
                        is Float -> putFloat(key, value)
                        is String -> putString(key, value)
                        is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                        null -> remove(key)
                        else -> error("Unsupported verification fixture preference")
                    }
                }
            }.commit())
        }
    }
}
