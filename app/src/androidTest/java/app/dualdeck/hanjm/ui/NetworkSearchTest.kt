package app.dualdeck.hanjm.ui

import android.util.Log
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.*
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap
import org.junit.Rule
import org.junit.Test

class NetworkSearchTest {
    @get:Rule val rule = createComposeRule()

    @Test fun coldHomeWithLiveJmAndFastVideoFixture() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("network") == "yes")
        val retained = DiscoveryState()
        rule.setContent {
            MixedFeedScreen(retained = retained, onOpenVideo = {}, onOpenComic = {},
                videoSearch = { _, _ -> HanimeSearchPage((1..24).map { HanimeVideoItem("v$it", "V$it", "") }, 1) })
        }
        rule.waitUntil(90000) { retained.comics.state.items.isNotEmpty() || retained.comics.state.error != null }
        rule.waitForIdle()
        check(retained.comics.state.items.isNotEmpty()) { "JM home empty or unavailable" }
        rule.onNodeWithText("V1").assertIsDisplayed()
        rule.onAllNodesWithText("漫画")[0].assertIsDisplayed()
        Log.i("DiscoveryLive", "Cold feed without refresh: fixture videos=24 live JM=${retained.comics.state.items.size}")
    }

    @Test fun playHanimeOnline() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("network") == "yes")
        val repository = anonymousHanimeRepository()
        val code = InstrumentationRegistry.getArguments().getString("hanimeCode", "101573")
        val source = try {
            kotlinx.coroutines.runBlocking { repository.video(code) }.sources
                .firstOrNull { !it.expired(System.currentTimeMillis()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val status = e as? HanimeHttpStatusException
            val http = status?.statusCode?.let { "HTTP $it" } ?: ""
            val challenge = status?.cloudflareChallenge
            Log.i(
                "DiscoveryLive",
                "Han1me watch failed ${e.javaClass.simpleName} $http cloudflareChallenge=${challenge ?: "unknown"}"
            )
            throw AssertionError(
                "Han1me watch unavailable: ${e.javaClass.simpleName} $http " +
                    "cloudflareChallenge=${challenge ?: "unknown"}"
            )
        }
        checkNotNull(source) { "Han1me did not return an unexpired playback source" }
        assertOnlinePlayback(source, "live-$code", "Han1me")
    }

    @Test fun playPublicSampleOnline() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("network") == "yes")
        assertOnlinePlayback(
            HanimeVideoSource("MP4",
                "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4", 180),
            "fixture-online",
            "Public MP4 sample (not Han1me)"
        )
    }

    private fun assertOnlinePlayback(video: HanimeVideoSource, code: String, label: String) {
        val firstFrame = AtomicBoolean()
        val failure = AtomicReference<String?>()
        lateinit var player: ExoPlayer
        rule.setContent {
            player = remember { createHanimePlayer(InstrumentationRegistry.getInstrumentation().targetContext).apply {
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { firstFrame.set(true) }
                })
            } }
            DisposableEffect(player) { onDispose { player.release() } }
            VideoDetailLayout(listOf(HanimeVideoItem("test", "Test", "")), {}, comments = {
                DiscussionPanel(load = { DiscussionPage(emptyList(), null) })
            }) {
                HanimePlayerSurface(
                    player = player,
                    source = video,
                    code = code,
                    onFailure = { failure.set(it) }
                )
            }
        }
        rule.waitUntil(45000) { firstFrame.get() || failure.get() != null }
        check(firstFrame.get()) { "$label failed ${failure.get()}" }
        rule.onNodeWithText("评论").performClick()
        rule.onNodeWithText("暂无评论").assertIsDisplayed()
        val start = rule.runOnIdle { player.currentPosition }
        rule.waitUntil(20000) { rule.runOnIdle { player.currentPosition > start + 1500 } }
        rule.onNodeWithText("相关推荐").performClick()
        Log.i("DiscoveryLive", "$label rendered first frame and advanced while viewing comments")
    }

    @Test fun readOnline() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("network") == "yes")
        val item = kotlinx.coroutines.runBlocking { JmRepository.search("原神", 1).items.first() }
        val state = ComicRetainedState()
        rule.setContent { ComicScreen(state, openRequest = FeedOpenRequest.Comic(1, item)) }
        val read = hasText("开始阅读") or hasText("继续阅读", substring = true)
        fun await(matcher: SemanticsMatcher) {
            rule.waitUntil(60000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        }
        await(read)
        rule.onNode(read).performClick()
        val image = hasContentDescription("页", substring = true) and hasContentDescription(" 第", substring = true)
        await(image)
        rule.onAllNodes(image)[0].assertIsDisplayed()
        Log.i("DiscoveryLive", "JM rendered vertical page")
        rule.onAllNodes(image)[0].performTouchInput { click() }
        rule.settleReaderSingleTap()
        fun pageWidth() = rule.onAllNodes(image)[0].fetchSemanticsNode().size.width
        rule.onNodeWithContentDescription("漫画大小").performClick()
        rule.onNodeWithText("100%").performClick()
        val full = pageWidth()
        rule.onNodeWithContentDescription("漫画大小比例")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(50f) }
        val half = pageWidth()
        rule.onNodeWithText("自动适配").performClick()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        check(full > 0 && kotlin.math.abs(half * 2 - full) <= 1)
        Log.i("DiscoveryLive", "JM reader width 100%=$full px, 50%=$half px, automatic=${pageWidth()} px")
        rule.onAllNodes(image)[0].performTouchInput { swipeUp() }
        rule.onNodeWithContentDescription("切换横向翻页").performClick()
        await(image)
        rule.onAllNodes(image)[0].assertIsDisplayed().performTouchInput { swipeLeft() }
        rule.waitForIdle()
        await(image)
        rule.onNodeWithContentDescription("切换纵向滚动").performClick()
        await(image)
        rule.onAllNodes(image)[0].assertIsDisplayed()
        Log.i("DiscoveryLive", "JM paged and returned to vertical")
    }

    @Test fun readJmCommentsOnline() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("network") == "yes")
        kotlinx.coroutines.runBlocking {
            val candidates = JmRepository.search("原神", 1).items.take(5)
            check(candidates.isNotEmpty()) { "JM returned no public comment test candidates" }
            var verified = false
            for (item in candidates) {
                val first = JmRepository.comments(item.id, 1)
                val original = first.list.orEmpty()
                if (original.isEmpty()) continue
                val posts = original.map { it.post() }
                check(posts.all { it.id.isNotBlank() })
                check(posts.map { it.id }.distinct().size == posts.size)
                check(first.total >= posts.size)
                posts.zip(original).forEach { (post, source) ->
                    check(post.text == source.content.orEmpty())
                    check(post.replies.orEmpty().size == source.replys.orEmpty().size)
                    check(post.avatarUrl == source.photo?.takeIf(String::isNotBlank))
                    check(post.voteUpCount == source.voteUp)
                    check(post.voteDownCount == source.voteDown)
                }
                var additional = 0
                if (first.total > posts.size) {
                    val second = JmRepository.comments(item.id, 2).list.orEmpty().map { it.post() }
                    val seen = posts.map { it.id }.toSet()
                    additional = second.count { it.id !in seen }
                    check(second.isEmpty() || additional > 0) { "JM repeated the first comment page" }
                }
                Log.i("DiscoveryLive",
                    "JM public comments parsed=${posts.size} total=${first.total} nextNew=$additional")
                verified = true
                break
            }
            check(verified) { "No public comments found within five JM candidates" }
        }
    }

    @Test fun searchThroughDiscovery() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("network") == "yes")
        val repo = anonymousHanimeRepository()
        val done = ConcurrentHashMap.newKeySet<String>()
        val successful = ConcurrentHashMap.newKeySet<String>()
        val log = "DiscoveryLive"
        val retained = DiscoveryState()
        val seen = ConcurrentHashMap.newKeySet<String>()
        suspend fun <T> fetch(key: String, request: suspend () -> T): T {
            try {
                return request().also { successful.add(key) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val status = e as? HanimeHttpStatusException
                val reason = generateSequence<Throwable>(e) { it.cause }.last().javaClass.simpleName
                Log.i(
                    log,
                    "$key failed $reason HTTP=${status?.statusCode ?: "unknown"} " +
                        "cloudflareChallenge=${status?.cloudflareChallenge ?: "unknown"}"
                )
                throw e
            } finally { done.add(key) }
        }
        rule.setContent {
            MixedFeedScreen(retained = retained, onOpenVideo = {}, onOpenComic = {},
                videoSearch = { word, page ->
                    if (word.isBlank()) HanimeSearchPage(emptyList(), 1)
                    else fetch("V$word") {
                        val result = repo.search(word, page, true)
                        Log.i(log, "V$word count=${result.items.size} titleHits=${result.items.count { it.title.contains(word, true) }}")
                        result.copy(items = result.items.map { it.copy(coverUrl = "") }, totalPages = 1)
                    }
                }, comicSearch = { word, page ->
                    if (word.isBlank()) ComicSearchPage(emptyList(), 1, 1)
                    else fetch("C$word") {
                        val result = JmRepository.search(word, page)
                        if (word == "原神") seen.addAll(result.items.map { it.id })
                        Log.i(log, "C$word count=${result.items.size} titleHits=${result.items.count { it.title.contains(word, true) }}")
                        result.copy(items = result.items.map { it.copy(coverUrl = "") }, totalPages = 1)
                    }
                }, comicTagLookup = { emptyList() })
        }
        val cases = listOf("原神" to "原神", "原神" to "明日方舟", "崩坏星穹铁道" to "原神",
            "原神" to "ブルーアーカイブ", "Genshin Impact" to "Blue Archive", "zzxq_test_93724" to "原神")
        var last = "" to ""
        for ((index, pair) in cases.withIndex()) {
            val (v, c) = pair
            done.clear()
            if (index == 1) {
                rule.onNodeWithContentDescription("搜索模式").performClick()
                rule.onNodeWithText("分别搜").performClick()
            }
            rule.onNodeWithTag("query-main").performTextReplacement(v)
            if (index > 0) rule.onNodeWithTag("query-comic").performTextReplacement(c)
            rule.onNodeWithContentDescription("搜索").performClick()
            rule.waitUntil(120000) {
                (v == last.first || "V$v" in done) && (c == last.second || "C$c" in done)
            }
            rule.waitForIdle()
            Log.i(log, "UI $v / $c videos=${retained.videos.state.items.size} comics=${retained.comics.state.items.size}")
            last = pair
        }
        kotlinx.coroutines.runBlocking {
            val first = checkNotNull(retained.comics.state.items.firstOrNull())
            val detail = JmRepository.album(first.id)
            val chapter = detail.chapters.first()
            val images = JmRepository.chapterImages(chapter.id)
            check(images.isNotEmpty())
            Log.i(log, "JM detail chapters=${detail.chapters.size} firstChapterPages=${images.size}")
            for (page in 2..10) {
                val result = JmRepository.search("原神", page)
                val added = result.items.count { seen.add(it.id) }
                Log.i(log, "JM 原神 page=$page count=${result.items.size} new=$added")
                check(added > 0)
                if (result.totalPages <= page) break
            }
        }
        check("V原神" in successful) { "Han1me live search did not succeed; see DiscoveryLive log" }
        check("C原神" in successful) { "JM live search did not succeed; see DiscoveryLive log" }
    }

    private fun anonymousHanimeRepository() = HanimeRepository(
        client = okhttp3.OkHttpClient(),
        writeCookie = { _, _ -> },
        siteCookies = { null }
    )
}
