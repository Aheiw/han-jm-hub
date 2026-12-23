package app.dualdeck.hanjm.ui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.MainActivity
import app.dualdeck.hanjm.data.*
import io.github.jukomu.jmcomic.api.model.JmImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AppRouteIntegrationTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test
    fun actualActivityReturnsFromBothDetailsToExactFeedAndSeparateConditions() = withApp { _, fixture ->
        compose.onNodeWithContentDescription("搜索模式").performClick()
        compose.onNodeWithText("分别搜").performClick()
        compose.onNodeWithTag("query-main").performTextReplacement("moon")
        compose.onNodeWithTag("query-comic").performTextReplacement("sun")
        compose.onNodeWithContentDescription("搜索").performClick()
        compose.filterBy("hanime-tag:Studio")
        compose.filterBy("jmcomic-tag:Fantasy")
        compose.onNodeWithTag("mixed-feed-list").performScrollToIndex(36)
        compose.onNodeWithTag("mixed-feed-list").performTouchInput { swipeUp(durationMillis = 300) }
        compose.waitForIdle()

        for (prefix in listOf("Vmoon-", "Csun-")) {
            val viewport = stableViewport()
            val target = tappableFeedCard(viewport, prefix)
            val requests = fixture.searches.toList()
            openFeedCard(target)
            compose.onNodeWithTag("mixed-feed-list").assertDoesNotExist()
            if (prefix.startsWith("V")) {
                compose.onNodeWithContentDescription("返回视频列表").assertIsDisplayed()
                waitForVideoDetail(fixture, fixture.contentIdForTitle(target.title), target.title)
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("暂未解析到视频源").fetchSemanticsNodes().isNotEmpty()
                }
            } else {
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText("开始阅读").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("开始阅读").assertIsDisplayed()
            }
            pressBack()
            compose.onNodeWithTag("mixed-feed-list").assertIsDisplayed()
            assertSameViewport(
                "The actual $prefix route changed the feed viewport",
                viewport,
                stableViewport(),
                target.title
            )
            compose.onNodeWithTag("query-main").assertTextContains("moon")
            compose.onNodeWithTag("query-comic").assertTextContains("sun")
            compose.filterBy("hanime-tag:Studio", checkOnly = true)
            compose.filterBy("jmcomic-tag:Fantasy", checkOnly = true)
            assertEquals("Returning through MainActivity reloaded a source", requests, fixture.searches.toList())
        }
    }

    @Test
    fun relatedVideoBackReturnsThroughPreviousDetailAndRestoresFeedViewport() = withApp { _, fixture ->
        compose.onNodeWithTag("mixed-feed-list").performScrollToNode(hasText("Vdefault-18"))
        val viewport = stableViewport()
        val anchor = tappableFeedCard(viewport, "Vdefault-")
        val searches = fixture.searches.toList()
        val rootVideoCode = fixture.contentIdForTitle(anchor.title)

        openFeedCard(anchor)
        waitForVideoDetail(fixture, rootVideoCode, anchor.title)
        clickVisiblePartOfCard(fixture.recommendationBTitle)
        waitForVideoDetail(fixture, fixture.recommendationBCode, fixture.recommendationBTitle)
        val rootRequestsBeforeBack = fixture.watchRequests.count { it == rootVideoCode }

        pressBack()
        compose.waitUntil(10_000) {
            fixture.watchRequests.count { it == rootVideoCode } > rootRequestsBeforeBack
        }
        waitForVideoDetail(fixture, rootVideoCode, anchor.title)
        compose.onNodeWithContentDescription("返回视频列表").assertIsDisplayed()

        pressBack()
        compose.onNodeWithTag("mixed-feed-list").assertIsDisplayed()
        assertSameViewport(
            "Returning from a related video changed the discover viewport",
            viewport,
            stableViewport(),
            anchor.title
        )
        assertEquals("Returning through a video detail reloaded discovery", searches, fixture.searches.toList())
    }

    @Test
    fun actualPhoneReaderHidesOuterNavigationAndRestoresFeedAfterTwoBackPresses() =
        withApp { activity, fixture -> checkReader(activity, fixture, tablet = false) }

    @Test
    fun actualAppWithTabletConfigurationUsesNarrowReaderAndRestoresOuterNavigation() =
        withApp(tablet = true) { activity, fixture -> checkReader(activity, fixture, tablet = true) }

    private fun checkReader(activity: MainActivity, fixture: RouteFixture, tablet: Boolean) {
        compose.onNodeWithTag("mixed-feed-list").performScrollToNode(hasText("Cdefault-1"))
        val viewport = stableViewport()
        val target = tappableFeedCard(viewport, "Cdefault-")
        val requests = fixture.searches.toList()
        openFeedCard(target)
        waitForReadingStart(fixture, tablet, target.title)
        compose.onNodeWithText("开始阅读").assertIsDisplayed().performClick()
        val page = hasContentDescription("Route chapter 第1页")
        compose.waitUntil(10_000) {
            runCatching { compose.onNode(page).assertIsDisplayed() }.isSuccess
        }
        assertReaderSystemBarsVisible(compose, activity.window, false)
        assertNoOuterNavigation()
        compose.onNodeWithText("Route chapter").assertDoesNotExist()
        compose.onNodeWithContentDescription("漫画大小").assertDoesNotExist()
        val rootWidth = compose.onRoot().fetchSemanticsNode().size.width
        val pageWidth = compose.onNode(page).fetchSemanticsNode().size.width
        val expected = if (tablet) 0.5f else 1f
        assertTrue(
            "Unexpected reader width: $pageWidth/$rootWidth, tabletConfiguration=$tablet",
            abs(pageWidth - rootWidth * expected) <= 2f
        )
        val rootBounds = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val visiblePage = compose.onNode(page).fetchSemanticsNode().boundsInRoot.intersect(rootBounds)
        assertTrue("The reader page has no tappable visible area", !visiblePage.isEmpty)
        compose.onRoot().performTouchInput {
            click(visiblePage.center - rootBounds.topLeft)
        }
        compose.mainClock.advanceTimeBy(400)
        compose.waitUntil(5_000) {
            runCatching {
                compose.onNodeWithContentDescription("漫画大小").assertIsDisplayed()
            }.isSuccess
        }
        compose.onNodeWithContentDescription("漫画大小").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("漫画大小比例")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(65f) }
        val customWidth = compose.onNode(page).fetchSemanticsNode().size.width
        assertTrue(abs(customWidth - rootWidth * 0.65f) <= 2f)
        compose.onNodeWithText("自动适配").performClick()
        pressBack()
        assertNoOuterNavigation()
        assertReaderSystemBarsVisible(compose, activity.window, false)
        pressBack()
        compose.onNodeWithText("开始阅读").assertDoesNotExist()
        compose.onNodeWithText("继续阅读", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("我的", useUnmergedTree = true).assertIsDisplayed()
        assertReaderSystemBarsVisible(compose, activity.window, true)
        pressBack()
        compose.onNodeWithTag("mixed-feed-list").assertIsDisplayed()
        assertSameViewport(
            "Reading changed the discover viewport",
            viewport,
            stableViewport(),
            target.title
        )
        assertEquals("Reading and returning reloaded a discovery source", requests, fixture.searches.toList())
    }

    private fun waitForReadingStart(fixture: RouteFixture, tablet: Boolean, target: String) {
        try {
            compose.waitUntil(10_000) {
                fixture.albumRequests.contains(fixture.contentIdForTitle(target)) &&
                    compose.onAllNodesWithText(target).fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("开始阅读").fetchSemanticsNodes().isNotEmpty()
            }
        } catch (failure: Throwable) {
            val tree = runCatching { compose.onRoot().printToString() }
                .getOrElse { "Semantics unavailable: ${it.message}" }
            throw AssertionError(
                "Comic detail did not become ready; tablet=$tablet, " +
                    "target=$target, albumRequests=${fixture.albumRequests}, " +
                    "chapterRequests=${fixture.chapterRequests}\n$tree",
                failure
            )
        }
    }

    private fun waitForVideoDetail(fixture: RouteFixture, videoCode: String, title: String) {
        try {
            compose.waitUntil(10_000) {
                fixture.watchRequests.contains(videoCode) &&
                    compose.onAllNodesWithText(fixture.detailMarker(videoCode))
                        .fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (failure: Throwable) {
            val tree = runCatching { compose.onRoot().printToString() }
                .getOrElse { "Semantics unavailable: ${it.message}" }
            throw AssertionError(
                "Video detail did not become ready; code=$videoCode, title=$title, " +
                    "watchRequests=${fixture.watchRequests}\n$tree",
                failure
            )
        }
    }

    private fun assertSameViewport(
        message: String,
        before: FeedViewport,
        after: FeedViewport,
        anchorTitle: String
    ) {
        assertEquals("$message: scroll offset changed", before.scrollOffset, after.scrollOffset, 1f)
        val beforeAnchor = before.cards.firstOrNull { it.title == anchorTitle }
        val afterAnchor = after.cards.firstOrNull { it.title == anchorTitle }
        assertEquals(
            "$message: the card opened before navigation did not return at the same position",
            beforeAnchor,
            afterAnchor
        )
    }

    private fun stableViewport(): FeedViewport {
        var previous: FeedViewport? = null
        var stableSnapshots = 0
        compose.waitUntil(5_000) {
            val current = feedViewport()
            if (current == previous) stableSnapshots++ else stableSnapshots = 0
            previous = current
            stableSnapshots >= 2
        }
        return checkNotNull(previous)
    }

    private fun feedViewport(): FeedViewport {
        val feed = compose.onNodeWithTag("mixed-feed-list").fetchSemanticsNode()
        val scrollOffset = checkNotNull(
            feed.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
        ) { "The mixed feed did not expose its scroll position" }.value()
        return FeedViewport(scrollOffset, visibleCards())
    }

    private fun tappableFeedCard(viewport: FeedViewport, prefix: String): CardGeometry {
        val bounds = compose.onNodeWithTag("mixed-feed-list").fetchSemanticsNode().boundsInRoot
        val minimumTarget = with(compose.density) { 48.dp.toPx() }
        return viewport.cards.filter { it.title.startsWith(prefix) }.mapNotNull { card ->
            val visible = androidx.compose.ui.geometry.Rect(
                card.position, card.size.toSize()
            ).intersect(bounds)
            if (visible.width < minimumTarget || visible.height < minimumTarget) null
            else card to visible.width * visible.height
        }.maxByOrNull { it.second }?.first
            ?: error("No tappable $prefix card in $bounds: ${viewport.cards}")
    }

    private fun openFeedCard(card: CardGeometry) {
        val matcher = hasClickAction() and hasText(card.title, substring = false)
        val candidates = compose.onAllNodes(matcher).fetchSemanticsNodes()
        assertTrue("No clickable card for ${card.title}", candidates.isNotEmpty())
        val index = candidates.indices.minBy { candidate ->
            val bounds = candidates[candidate].boundsInRoot
            kotlin.math.abs(bounds.left - card.position.x) +
                kotlin.math.abs(bounds.top - card.position.y)
        }
        val interaction = compose.onAllNodes(matcher)[index]
        val node = candidates[index]
        val feed = compose.onNodeWithTag("mixed-feed-list").fetchSemanticsNode().boundsInRoot
        val visible = node.boundsInRoot.intersect(feed)
        assertTrue("The selected card has no visible tappable area: $card in $feed", !visible.isEmpty)
        assertTrue(
            "The selected card moved outside its expected visible area: $card / $node",
            visible.width >= 16f && visible.height >= 16f
        )
        interaction.performClick()
    }

    private fun clickVisiblePartOfCard(title: String) {
        val interaction = compose.onNode(hasClickAction() and hasText(title))
        interaction.performScrollTo()
        val node = interaction.assertIsDisplayed().fetchSemanticsNode()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        var visible = node.boundsInRoot.intersect(root)
        var ancestor = node.parent
        while (ancestor != null) {
            if (ancestor.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null) {
                visible = visible.intersect(ancestor.boundsInRoot)
            }
            ancestor = ancestor.parent
        }
        assertTrue("The $title card has no visible tappable area", !visible.isEmpty)
        compose.onRoot().performTouchInput { click(visible.center - root.topLeft) }
    }

    private fun assertNoOuterNavigation() {
        listOf("发现", "收藏", "历史", "我的").forEach {
            compose.onNodeWithContentDescription(it, useUnmergedTree = true).assertDoesNotExist()
        }
    }

    private fun pressBack() {
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }

    private data class CardGeometry(val title: String, val position: Offset, val size: IntSize)
    private data class FeedViewport(val scrollOffset: Float, val cards: List<CardGeometry>)

    private fun visibleCards(): List<CardGeometry> {
        compose.waitForIdle()
        val list = compose.onNodeWithTag("mixed-feed-list").fetchSemanticsNode().boundsInRoot
        return compose.onAllNodes(
            hasClickAction() and (hasText("V", substring = true) or hasText("C", substring = true))
        ).fetchSemanticsNodes().mapNotNull { node ->
            val title = node.config.getOrNull(SemanticsProperties.Text)
                ?.firstOrNull { it.text.matches(Regex("[VC](?:default|moon|sun)-\\d+")) }?.text
            if (title == null || !node.boundsInRoot.overlaps(list)) null
            else CardGeometry(title, node.positionInRoot, node.size)
        }.sortedBy { it.title }.also { assertTrue("No visible fixture cards", it.isNotEmpty()) }
    }

    private fun withApp(tablet: Boolean = false, block: (MainActivity, RouteFixture) -> Unit) {
        val fixture = RouteFixture(instrumentation.targetContext)
        fixture.install()
        try {
            ActivityScenario.launch<MainActivity>(
                Intent(instrumentation.targetContext, MainActivity::class.java)
            ).use { scenario ->
                lateinit var activity: MainActivity
                scenario.onActivity {
                    activity = it
                    if (tablet) it.setContent {
                        val current = LocalConfiguration.current
                        val pixels = LocalWindowInfo.current.containerSize
                        val tabletConfiguration = remember(current) {
                            Configuration(current).apply {
                                screenWidthDp = 1120
                                screenHeightDp = 800
                                smallestScreenWidthDp = 800
                            }
                        }
                        CompositionLocalProvider(
                            LocalConfiguration provides tabletConfiguration,
                            LocalDensity provides Density(pixels.width.coerceAtLeast(1) / 1120f)
                        ) { it.VideoHost { DualDeckApp() } }
                    }
                }
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithTag("mixed-feed-list").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("Vdefault-1").assertIsDisplayed()
                compose.onNodeWithText("Cdefault-1").assertIsDisplayed()
                block(activity, fixture)
            }
        } finally {
            fixture.close()
        }
    }

    private class RouteFixture(private val context: Context) {
        val searches = CopyOnWriteArrayList<String>()
        val albumRequests = CopyOnWriteArrayList<String>()
        val chapterRequests = CopyOnWriteArrayList<String>()
        private val run = UUID.randomUUID().toString().replace("-", "").take(10)
        private val titles = ConcurrentHashMap<String, String>()
        private val images = ConcurrentHashMap<String, JmImage>()
        val watchRequests = CopyOnWriteArrayList<String>()
        val recommendationBCode = "route_${run}_related_b"
        val recommendationBTitle = "Route recommendation B"
        private val recommendationCCode = "route_${run}_related_c"
        private val recommendationCTitle = "Route recommendation C"
        private val pageCache = BoundedPageByteCache(File(context.cacheDir, "jm-reader-pages"))
        private val chapterCache = BoundedPageByteCache(
            File(context.cacheDir, "jm-reader-chapters"), ReaderChapterManifest.MAX_BYTES
        )
        private val base = "97${System.currentTimeMillis()}"
        private val previousSearch = RepositoryDebugFixtures.comicSearch
        private val previousAlbum = RepositoryDebugFixtures.comicAlbum
        private val previousImages = RepositoryDebugFixtures.comicChapterImages
        private val previousTags = RepositoryDebugFixtures.comicHotTags
        private val previousClient = RepositoryDebugFixtures.hanimeClient
        private val snapshots = listOf(
            PreferenceSnapshot(context, "dual_deck_preferences", setOf(
                "adult_acknowledged", "feed_size", "comic_reading_history", "hanime_resume_url",
                "hanime_resume_title", "hanime_resume_title_url"
            )),
            PreferenceSnapshot(context, "reader_settings", setOf(
                "personal", "paged", "orientation", "reader_width_compact_false",
                "reader_width_portrait_false", "reader_width_wide_false"
            )),
            PreferenceSnapshot(context, "jm_login_settings", setOf("remember", "changedInReader")),
            PreferenceSnapshot(context, "search_history", setOf("enabled")),
            PreferenceSnapshot(context, "video_library", setOf("history"))
        )
        private val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            android.util.Log.d("AppRouteFixture", "${request.method} $path")
            if (request.method != "GET") throw IOException("Unmapped fixture request: ${request.method} $path")
            val html = when (path) {
                "/watch" -> {
                    val code = request.url.queryParameter("v")
                        ?: throw IOException("Missing fixture video code: $path")
                    watchRequests += code
                    val related = when (code) {
                        recommendationBCode -> relatedCard(recommendationCCode, recommendationCTitle)
                        recommendationCCode -> ""
                        else -> relatedCard(recommendationBCode, recommendationBTitle)
                    }
                    "<h1>${titles[code] ?: code}</h1>" +
                        "<div class='video-details-wrapper'>" +
                        "<div class='video-caption-text'>${detailMarker(code)}</div></div>$related"
                }
                "/loadComment" -> """{"comments":""}"""
                "/loadReplies" -> """{"replies":""}"""
                "/search", "/" -> {
                    val word = request.url.queryParameter("query").orEmpty().ifBlank { "default" }
                    searches += "video:$word:${request.url.queryParameter("tags[]").orEmpty()}"
                    "<div class='content-padding-new'>" + (1..60).joinToString("") { index ->
                        val code = "route_${run}_v$index"
                        val title = "V$word-$index"
                        titles[code] = title
                        "<div class='horizontal-card-item'><a href='/watch?v=$code'></a>" +
                            "<div class='title'>$title</div><img src='https://example.invalid/$run.png'>" +
                            "<div class='single-video-tag'><a>#Studio</a></div></div>"
                    } + "</div>"
                }
                else -> throw IOException("Unmapped fixture request: ${request.method} $path")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").body(html.toResponseBody()).build()
        }.build()

        fun install() {
            check(JmSession.member.value == null) { "Route fixture requires a signed-out test app" }
            titles[recommendationBCode] = recommendationBTitle
            titles[recommendationCCode] = recommendationCTitle
            context.getSharedPreferences("dual_deck_preferences", 0).edit()
                .putBoolean("adult_acknowledged", true).putString("feed_size", FeedSize.NORMAL.name).commit()
            context.getSharedPreferences("reader_settings", 0).edit()
                .putBoolean("personal", false).putBoolean("paged", false)
                .putString("orientation", ReaderOrientationMode.AUTO.preferenceValue)
                .remove("reader_width_compact_false").remove("reader_width_portrait_false")
                .remove("reader_width_wide_false").commit()
            context.getSharedPreferences("jm_login_settings", 0).edit()
                .putBoolean("remember", false).putBoolean("changedInReader", false).commit()
            context.getSharedPreferences("search_history", 0).edit().putBoolean("enabled", false).commit()
            RepositoryDebugFixtures.hanimeClient = client
            RepositoryDebugFixtures.comicHotTags = { listOf("Fantasy") }
            RepositoryDebugFixtures.comicSearch = { query, page, _ ->
                val word = query.ifBlank { "default" }
                searches += "comic:$word:$page"
                ComicSearchPage((1..60).map { index ->
                    val id = "$base$index"
                    val title = "C$word-$index"
                    titles[id] = title
                    ComicSummary(id, title, listOf("Route author"), listOf("Fantasy"), "")
                }, page, 1)
            }
            RepositoryDebugFixtures.comicAlbum = { id ->
                albumRequests += id
                val chapter = "${id}0"
                val image = images.getOrPut(chapter) {
                    JmImage(chapter, "route-scramble", "1.png", "https://example.invalid/$run/$chapter.png", null, 1)
                }
                pageCache.put(imagePageCacheKey(image).storageKey(), pageBytes())
                ComicDetail(id, checkNotNull(titles[id]), "Route fixture", listOf("Route author"),
                    listOf("Fantasy"), "", listOf(ChapterSummary(chapter, "Route chapter", 1)))
            }
            RepositoryDebugFixtures.comicChapterImages = {
                chapterRequests += it
                listOf(checkNotNull(images[it]))
            }
        }

        private fun relatedCard(code: String, title: String) =
            """<div class="horizontal-card-item">
                <a class="video-link" href="/watch?v=$code"></a>
                <div class="title">$title</div>
                <img class="main-thumb" src="https://example.invalid/$run-$code.png">
            </div>"""

        fun contentIdForTitle(title: String): String = titles.entries.single { it.value == title }.key

        fun detailMarker(code: String): String = "Route loaded $code"

        fun close() {
            RepositoryDebugFixtures.comicSearch = previousSearch
            RepositoryDebugFixtures.comicAlbum = previousAlbum
            RepositoryDebugFixtures.comicChapterImages = previousImages
            RepositoryDebugFixtures.comicHotTags = previousTags
            RepositoryDebugFixtures.hanimeClient = previousClient
            images.forEach { (chapter, image) ->
                val key = imagePageCacheKey(image).storageKey()
                pageCache.get(key)?.let { pageCache.removeIfUnchanged(key, it, pageCache.generation()) }
                chapterCache.get(chapter)?.let {
                    chapterCache.removeIfUnchanged(chapter, it, chapterCache.generation())
                }
            }
            snapshots.forEach { it.restore() }
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }

        private fun pageBytes(): ByteArray {
            val bitmap = Bitmap.createBitmap(160, 2200, Bitmap.Config.ARGB_8888)
            return try {
                bitmap.eraseColor(Color.CYAN)
                ByteArrayOutputStream().also {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }
    }

    private class PreferenceSnapshot(context: Context, name: String, private val keys: Set<String>) {
        private val preferences = context.getSharedPreferences(name, 0)
        private val previous = preferences.all.filterKeys { it in keys }

        fun restore() {
            check(preferences.edit().apply {
                keys.forEach(::remove)
                previous.forEach { (key, value) -> restoreValue(key, value) }
            }.commit())
        }

        private fun SharedPreferences.Editor.restoreValue(key: String, value: Any?) {
            when (value) {
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                is Float -> putFloat(key, value)
                is String -> putString(key, value)
                is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                null -> remove(key)
                else -> error("Unsupported preference fixture value")
            }
        }
    }
}
