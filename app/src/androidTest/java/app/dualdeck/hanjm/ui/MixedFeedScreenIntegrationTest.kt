package app.dualdeck.hanjm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performTextReplacement
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.HanimeHttpStatusException
import app.dualdeck.hanjm.data.HanimeSearchPage
import app.dualdeck.hanjm.data.HanimeVideoItem
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

internal fun ComposeTestRule.filterBy(key: String, checkOnly: Boolean = false) {
    onNodeWithContentDescription("筛选").performClick()
    if (key.startsWith("jmcomic")) onNodeWithTag("filter-comic").performClick()
    val term = key.substringAfter(':')
    if (term != "all") onNodeWithTag("find-tag").performTextReplacement(term)
    if (checkOnly) onNodeWithTag(key).assertIsSelected() else onNodeWithTag(key).performClick()
    onNodeWithTag("apply-feed").performClick()
    waitForIdle()
}

class MixedFeedScreenIntegrationTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun cloudflareChallengeOffersManualVerificationAndReturnRetryEntry() {
        var verificationRequested: String? = null
        composeRule.setContent {
            MixedFeedScreen(
                onOpenVideo = {},
                onOpenComic = {},
                onVerify = { verificationRequested = it },
                videoSearch = { _, _ ->
                    throw HanimeHttpStatusException(
                        403, "challenge", "https://hanime1.me/search?query=fixture"
                    )
                },
                comicSearch = { _, _ ->
                    ComicSearchPage(
                        listOf(ComicSummary("challenge-comic", "验证期间漫画", emptyList(), emptyList(), "")),
                        1,
                        1
                    )
                }
            )
        }
        composeRule.waitUntil(5000) {
            composeRule.onAllNodesWithText("站点验证").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("视频站需要人工验证").assertIsDisplayed()
        composeRule.onNodeWithText("验证后返回会重新加载").assertIsDisplayed()
        composeRule.onNodeWithText("站点验证").performClick()

        assertEquals("https://hanime1.me/search?query=fixture", verificationRequested)
    }

    @Test
    fun cloudflareChallengeWithoutATrustedDestinationDoesNotOfferABrowserEntry() {
        composeRule.setContent {
            MixedFeedScreen(
                onOpenVideo = {},
                onOpenComic = {},
                videoSearch = { _, _ ->
                    throw HanimeHttpStatusException(
                        403, "challenge", "https://hanime1.me.attacker.invalid/search"
                    )
                },
                comicSearch = { _, _ ->
                    ComicSearchPage(
                        listOf(ComicSummary("untrusted-comic", "仍可浏览漫画", emptyList(), emptyList(), "")),
                        1, 1
                    )
                }
            )
        }
        composeRule.waitUntil(5000) {
            composeRule.onAllNodesWithText("视频站需要人工验证").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("站点验证").assertDoesNotExist()
        composeRule.onNodeWithText("验证后返回会重新加载").assertDoesNotExist()
    }

    @Test
    fun ordinaryForbiddenShowsDenialWithoutVerificationEntry() {
        composeRule.setContent {
            MixedFeedScreen(
                onOpenVideo = {},
                onOpenComic = {},
                videoSearch = { _, _ -> throw HanimeHttpStatusException(403) },
                comicSearch = { _, _ ->
                    ComicSearchPage(
                        listOf(ComicSummary("forbidden-comic", "普通拒绝漫画", emptyList(), emptyList(), "")),
                        1,
                        1
                    )
                }
            )
        }
        composeRule.waitUntil(5000) {
            composeRule.onAllNodesWithText("视频站拒绝访问 (403)").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("视频站拒绝访问 (403)").assertIsDisplayed()
        composeRule.onNodeWithText("站点验证").assertDoesNotExist()
    }

    @Test fun delayedComicJoinsFirstScreenWithoutRefresh() {
        val release = CompletableDeferred<Unit>()
        composeRule.setContent {
            MixedFeedScreen(onOpenVideo = {}, onOpenComic = {},
                videoSearch = { _, _ -> HanimeSearchPage(listOf(HanimeVideoItem("1", "First video", "")), 1) },
                comicSearch = { _, _ ->
                    release.await()
                    ComicSearchPage(listOf(ComicSummary("2", "First comic", emptyList(), emptyList(), "")), 1, 1)
                })
        }
        composeRule.onNodeWithText("正在加载两站内容").assertIsDisplayed()
        composeRule.onNodeWithText("First video").assertDoesNotExist()
        release.complete(Unit)
        composeRule.waitUntil(5000) { composeRule.onAllNodes(hasText("First comic")).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("First video").assertIsDisplayed()
        composeRule.onNodeWithText("First comic").assertIsDisplayed()
    }

    @Test fun emptyComicHomeRetriesOnlyComics() = checkComicRetry(false)
    @Test fun failedComicHomeRetriesOnlyComics() = checkComicRetry(true)

    private fun checkComicRetry(fail: Boolean) {
        val calls = CopyOnWriteArrayList<String>()
        composeRule.setContent {
            MixedFeedScreen(onOpenVideo = {}, onOpenComic = {},
                videoSearch = { _, page ->
                    calls.add("V$page")
                    HanimeSearchPage(listOf(HanimeVideoItem("1", "First video", "")), 1)
                }, comicSearch = { _, page ->
                    calls.add("C$page")
                    if (calls.count { it == "C1" } == 1) {
                        if (fail) error("offline")
                        ComicSearchPage(emptyList(), 1, 1)
                    } else ComicSearchPage(listOf(ComicSummary("2", "First comic", emptyList(), emptyList(), "")), 1, 1)
                })
        }
        composeRule.waitUntil(5000) { composeRule.onAllNodes(hasText("First comic")).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("First video").assertIsDisplayed()
        composeRule.onNodeWithText("First comic").assertIsDisplayed()
        assertEquals(listOf("C1", "C1", "V1"), calls.sorted())
    }

    @Test fun personalizationCanStayOffAcrossReopeningSettings() {
        val prefs = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("reader_settings", 0)
        val before = prefs.all["personal"] as? Boolean
        prefs.edit().remove("personal").apply()
        val generation = mutableStateOf(0)
        try {
            composeRule.setContent {
                androidx.compose.runtime.key(generation.value) {
                    SettingsScreen(theme = Appearance.DARK, dynamic = false, size = FeedSize.NORMAL,
                        onTheme = {}, onDynamic = {}, onSize = {}, onClearSiteData = {}, onResetAcknowledgement = {})
                }
            }
            composeRule.onNodeWithTag("personal-discovery").performScrollTo().assertIsOn().performClick()
            composeRule.runOnIdle { generation.value++ }
            composeRule.onNodeWithTag("personal-discovery").performScrollTo().assertIsOff()
            composeRule.onNodeWithText("本机收藏标签与关注作者").assertDoesNotExist()
        } finally {
            if (before == null) prefs.edit().remove("personal").apply()
            else prefs.edit().putBoolean("personal", before).apply()
        }
    }

    @Test fun unmatchedVideoFilterDoesNotDrainPagesWhenComicsAreVisible() {
        val requests = CopyOnWriteArrayList<Int>()
        composeRule.setContent {
            MixedFeedScreen(onOpenVideo = {}, onOpenComic = {},
                videoSearch = { _, page ->
                    requests.add(page)
                    HanimeSearchPage((1..30).map { HanimeVideoItem("$page-$it", "V$it", "", tags = listOf("Common")) }, 20)
                },
                comicSearch = { _, _ -> ComicSearchPage((1..30).map {
                    ComicSummary("$it", "C$it", emptyList(), listOf("Art"), "")
                }, 1, 1) })
        }
        composeRule.filterBy("hanime-tag:Rare")
        composeRule.onNodeWithText("C1").assertIsDisplayed()
        assertEquals(listOf(1, 2), requests.toList())
    }

    @Test fun tenPagesKeepBothSourcesAndStopAtTheLastPage() {
        val retained = DiscoveryState()
        val grid = LazyStaggeredGridState()
        composeRule.setContent {
            MixedFeedScreen(retained = retained, listState = grid, onOpenVideo = {}, onOpenComic = {},
                videoSearch = { _, page -> HanimeSearchPage((1..15).map {
                    HanimeVideoItem("$page-$it", "V$page-$it", "", tags = listOf("Blue"))
                }, 10) }, comicSearch = { _, page -> ComicSearchPage((1..15).map {
                    ComicSummary("$page-$it", "C$page-$it", emptyList(), listOf("Art"), "")
                }, page, 10) })
        }
        repeat(9) { index ->
            composeRule.onNodeWithTag("mixed-feed-list").performScrollToIndex((index + 1) * 30 - 1)
            composeRule.waitUntil(8000) {
                retained.comics.state.nextPage >= index + 3 && retained.videos.state.nextPage >= index + 3
            }
        }
        composeRule.waitForIdle()
        assertEquals(300, grid.layoutInfo.totalItemsCount)
        assertEquals(150, retained.videos.state.items.distinctBy { it.videoCode }.size)
        assertEquals(150, retained.comics.state.items.distinctBy { it.id }.size)
    }

    @Test fun singleSiteAndRetryKeepSuccessfulResults() {
        val calls = CopyOnWriteArrayList<String>()
        composeRule.setContent {
            MixedFeedScreen(onOpenVideo = {}, onOpenComic = {},
                videoSearch = { word, _ ->
                    calls.add("v$word")
                    if (calls.count { it == "v$word" } == 1) error("offline")
                    HanimeSearchPage(listOf(HanimeVideoItem("x", "恢复的视频", "", tags = listOf("T"))), 1)
                }, comicSearch = { word, _ ->
                    calls.add("c$word")
                    ComicSearchPage(listOf(ComicSummary("y", "漫画$word", emptyList(), listOf("T"), "")), 1, 1)
                })
        }
        with(composeRule) {
            onNodeWithContentDescription("重试").performClick()
            onNodeWithText("恢复的视频").assertIsDisplayed()
            assertEquals(1, calls.count { it == "c" })
            onNodeWithContentDescription("搜索模式").performClick()
            onNodeWithTag("search-mode-3").performClick()
            onNodeWithTag("query-main").performTextReplacement("原神")
            onNodeWithContentDescription("搜索").performClick()
            onNodeWithText("漫画原神").assertIsDisplayed()
            onNodeWithText("恢复的视频").assertDoesNotExist()
            assertTrue("v原神" !in calls)
        }
    }

    @Test fun splitQueriesReloadOnlyTheChangedSite() {
        val calls = CopyOnWriteArrayList<String>()
        composeRule.setContent {
            MixedFeedScreen(onOpenVideo = {}, onOpenComic = {},
                videoSearch = { term, _ ->
                    calls.add("v$term")
                    HanimeSearchPage(listOf(HanimeVideoItem("1", "V$term", "", tags = listOf("Blue","Gold"))), 1)
                }, comicSearch = { term, _ ->
                    calls.add("c$term")
                    ComicSearchPage(listOf(ComicSummary("2", "C$term", emptyList(), listOf("Art"), "")), 1, 1)
                })
        }
        with(composeRule) {
            onNodeWithContentDescription("搜索模式").performClick()
            onNodeWithText("分别搜").performClick()
            onNodeWithTag("query-main").performTextReplacement("moon")
            onNodeWithTag("query-comic").performTextReplacement("sun")
            onNodeWithContentDescription("搜索").performClick()
            onNodeWithText("Vmoon").assertIsDisplayed()
            onNodeWithText("Csun").assertIsDisplayed()
            onNodeWithTag("query-comic").performTextReplacement("star")
            onNodeWithContentDescription("搜索").performClick()
            onNodeWithText("Cstar").assertIsDisplayed()
            filterBy("hanime-tag:Blue")
            filterBy("hanime-tag:Gold")
            onNodeWithTag("filters:2").assertIsDisplayed()
            onNodeWithText("Vmoon").assertIsDisplayed()
            assertEquals(1, calls.count { it == "vmoon" })
        }
    }

    @Test fun splitSearchKeepsDefaultRecommendationsForTheBlankSite() {
        val videoQueries = CopyOnWriteArrayList<String>()
        val comicQueries = CopyOnWriteArrayList<String>()
        composeRule.setContent {
            MixedFeedScreen(
                onOpenVideo = {},
                onOpenComic = {},
                videoSearch = { term, _ ->
                    videoQueries.add(term)
                    HanimeSearchPage(
                        listOf(HanimeVideoItem("v-$term", if (term.isBlank()) "视频默认推荐" else "视频$term", "")),
                        1
                    )
                },
                comicSearch = { term, _ ->
                    comicQueries.add(term)
                    ComicSearchPage(
                        listOf(ComicSummary("c-$term", if (term.isBlank()) "漫画默认推荐" else "漫画$term", emptyList(), emptyList(), "")),
                        1,
                        1
                    )
                }
            )
        }

        with(composeRule) {
            onNodeWithContentDescription("搜索模式").performClick()
            onNodeWithTag("search-mode-1").performClick()
            onNodeWithTag("query-comic").performTextReplacement("原神")
            val comicOnlyQueryCount = comicQueries.count { it == "原神" }
            onNodeWithContentDescription("搜索").performClick()
            waitUntil(5_000) {
                comicQueries.count { it == "原神" } > comicOnlyQueryCount &&
                    onAllNodes(hasText("漫画原神")).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("" in videoQueries)
            onNodeWithTag("mixed-feed-list").performScrollToNode(hasText("漫画原神"))
            onNodeWithText("漫画原神").assertIsDisplayed()
            onNodeWithTag("mixed-feed-list").performScrollToNode(hasText("视频默认推荐"))
            onNodeWithText("视频默认推荐").assertIsDisplayed()

            onNodeWithContentDescription("清除漫画关键词").performClick()
            onNodeWithTag("query-main").performTextReplacement("崩坏星穹铁道")
            val blankComicQueryCount = comicQueries.count { it.isBlank() }
            onNodeWithContentDescription("搜索").performClick()
            waitUntil(5_000) {
                "崩坏星穹铁道" in videoQueries &&
                    comicQueries.count { it.isBlank() } > blankComicQueryCount &&
                    onAllNodes(hasText("漫画默认推荐")).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("mixed-feed-list").performScrollToNode(hasText("视频崩坏星穹铁道"))
            onNodeWithText("视频崩坏星穹铁道").assertIsDisplayed()
            onNodeWithTag("mixed-feed-list").performScrollToNode(hasText("漫画默认推荐"))
            onNodeWithText("漫画默认推荐").assertIsDisplayed()
        }
    }

    @Test
    fun slowTagSearchSurvivesOtherSiteFilterAndMissingCardTags() {
        val release = CompletableDeferred<Unit>()
        val calls = CopyOnWriteArrayList<String>()
        val video = HanimeVideoItem("v", "Old video", "", tags = listOf("Blue"))
        val comic = ComicSummary("1", "Old comic", emptyList(), listOf("Gold"), "")
        composeRule.setContent {
            MixedFeedScreen(onOpenVideo = {}, onOpenComic = {},
                videoSearch = { _, _ -> HanimeSearchPage(listOf(video), 1) },
                comicSearch = { _, _ -> ComicSearchPage(listOf(comic), 1, 1) },
                videoTagLookup = { calls.add("video detail"); emptyList() },
                comicTagLookup = { calls.add("comic detail"); emptyList() },
                taggedVideoSearch = { _, tag, _ ->
                    calls.add(tag)
                    release.await()
                    HanimeSearchPage(listOf(video.copy(title = "New video", tags = emptyList())), 1)
                },
                taggedComicSearch = { tag, _ ->
                    calls.add(tag)
                    ComicSearchPage(listOf(comic.copy(title = "New comic", tags = emptyList())), 1, 1)
                })
        }
        composeRule.filterBy("hanime-tag:Blue")
        composeRule.waitUntil(5000) { "Blue" in calls }
        composeRule.filterBy("jmcomic-tag:Gold")
        composeRule.onNodeWithText("New comic").assertIsDisplayed()
        composeRule.runOnIdle { release.complete(Unit) }
        composeRule.onNodeWithText("New video").assertIsDisplayed()
        composeRule.onNodeWithText("New comic").assertIsDisplayed()
        assertEquals(listOf("Blue", "Gold"), calls.toList())
    }

    @Test
    fun remoteTagQueriesAreIndependentAndRestoreEachOriginalSource() {
        val calls = CopyOnWriteArrayList<String>()
        val original = HanimeVideoItem("v", "Original video", "", tags = listOf("Blue"))
        val book = ComicSummary("1", "Original comic", emptyList(), listOf("Gold"), "")
        composeRule.setContent {
            MixedFeedScreen(onOpenVideo = {}, onOpenComic = {},
                videoSearch = { _, _ ->
                    calls.add("videos")
                    HanimeSearchPage(listOf(original), 1)
                },
                comicSearch = { _, _ ->
                    calls.add("comics")
                    ComicSearchPage(listOf(book), 1, 1)
                },
                taggedVideoSearch = { _, tag, page ->
                    calls.add("$tag$page")
                    HanimeSearchPage(listOf(original.copy(title = "Remote video", videoCode = "new")), 1)
                },
                taggedComicSearch = { tag, page ->
                    calls.add("$tag$page")
                    ComicSearchPage(listOf(book.copy(title = "Remote comic", id = "2")), 1, 1)
                })
        }
        composeRule.filterBy("hanime-tag:Blue")
        composeRule.onNodeWithText("Remote video").assertIsDisplayed()
        composeRule.onNodeWithText("Original comic").assertIsDisplayed()
        composeRule.filterBy("jmcomic-tag:Gold")
        composeRule.onNodeWithText("Remote video").assertIsDisplayed()
        composeRule.onNodeWithText("Remote comic").assertIsDisplayed()
        composeRule.filterBy("hanime-tag:all")
        composeRule.onNodeWithText("Original video").assertIsDisplayed()
        composeRule.onNodeWithText("Remote comic").assertIsDisplayed()
        composeRule.filterBy("jmcomic-tag:all")
        composeRule.onNodeWithText("Original comic").assertIsDisplayed()
        assertEquals(listOf("Blue1", "Gold1", "comics", "videos"), calls.sorted())
    }

    @Test
    fun rareTagsPrefetchOnePageThenWaitForExplicitRequest() {
        val requests = CopyOnWriteArrayList<Int>()
        composeRule.setContent {
            MixedFeedScreen(onOpenVideo = {}, onOpenComic = {},
                videoSearch = { _, page ->
                    requests.add(page)
                    HanimeSearchPage((1..40).map { index ->
                        HanimeVideoItem("$page-$index", "V$page-$index", "",
                            tags = listOf(if (page == 1 && index == 1) "Rare" else "Common"))
                    }, 100)
                },
                comicSearch = { _, _ -> ComicSearchPage(emptyList(), 1, 1) })
        }
        composeRule.filterBy("hanime-tag:Rare")
        composeRule.onNodeWithText("继续加载").assertIsDisplayed()
        assertEquals(listOf(1, 2), requests.toList())
        composeRule.onNodeWithText("继续加载").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(1, 2, 3), requests.toList())
    }

    @Test
    fun navigationMovesBesideContentAndBackWithoutRecreatingFeed() {
        val size = mutableStateOf(390 to 760)
        val grid = LazyStaggeredGridState()
        val requests = CopyOnWriteArrayList<String>()
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(0.85f)) {
                // The fixture dimensions are the usable area, excluding the host phone's system bars.
                Box(Modifier.size(size.value.first.dp, size.value.second.dp).consumeWindowInsets(WindowInsets.safeDrawing)) {
                    MainNavigation(MainTab.DISCOVER, {}) { padding ->
                        MixedFeedScreen(modifier = Modifier.padding(padding), listState = grid,
                            onOpenVideo = {}, onOpenComic = {},
                            videoSearch = { _, _ ->
                                requests.add("video")
                                HanimeSearchPage((1..50).map { HanimeVideoItem("v$it", "V$it", "", tags = listOf("Studio")) }, 1)
                            },
                            comicSearch = { _, _ ->
                                requests.add("comic")
                                ComicSearchPage((1..50).map { ComicSummary("$it", "C$it", emptyList(), listOf("Art"), "") }, 1, 1)
                            })
                    }
                }
            }
        }
        composeRule.onNodeWithTag("mixed-feed-list").performScrollToIndex(36)
        for ((width, height, lanes) in listOf(Triple(390,760,2), Triple(800,960,4),
            Triple(1180,760,6), Triple(780,390,4), Triple(780,300,4), Triple(390,760,2))) {
            composeRule.runOnIdle { size.value = width to height }
            val items = composeRule.runOnIdle { grid.layoutInfo.visibleItemsInfo }
            val columns = items.map { it.offset.x }.distinct().size
            android.util.Log.i("DiscoveryTest", "shell=${width}x$height columns=$columns first=${items.first().index}")
            assertEquals("$width x $height", lanes, columns)
            assertTrue(items.any { it.index == 36 })
            val settings = composeRule.onNodeWithContentDescription("我的", useUnmergedTree = true)
            val nav = settings.fetchSemanticsNode().boundsInRoot
            val feed = composeRule.onNodeWithTag("mixed-feed-list").fetchSemanticsNode().boundsInRoot
            android.util.Log.i("DiscoveryTest", "nav=$nav feed=$feed")
            settings.assertIsDisplayed()
            assertTrue(if (width >= 720) nav.right <= feed.left else nav.top >= feed.bottom)
        }
        assertEquals(listOf("comic", "video"), requests.sorted())
    }

    @Test
    fun resizingReflowsCardsWithoutResettingTagsQueryOrReadingPosition() {
        val width = mutableStateOf(360)
        val grid = LazyStaggeredGridState()
        val requests = CopyOnWriteArrayList<String>()
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(0.85f)) {
                Box(Modifier.size(width.value.dp, 760.dp)) {
                    MixedFeedScreen(listState = grid, onOpenVideo = {}, onOpenComic = {},
                        videoSearch = { _, _ ->
                            requests.add("video")
                            HanimeSearchPage((1..80).map { HanimeVideoItem("v$it", "V$it", "", tags = listOf("Studio")) }, 1)
                        },
                        comicSearch = { _, _ ->
                            requests.add("comic")
                            ComicSearchPage((1..80).map { ComicSummary("$it", "C$it", emptyList(), listOf("Art"), "") }, 1, 1)
                        }
                    )
                }
            }
        }
        composeRule.filterBy("jmcomic-tag:Art")
        composeRule.filterBy("hanime-tag:Studio")
        composeRule.onNode(hasSetTextAction()).performTextInput("moon")
        composeRule.onNodeWithTag("mixed-feed-list").performScrollToIndex(50)
        for ((dp, lanes) in listOf(360 to 2, 600 to 3, 800 to 4, 1120 to 6, 300 to 1, 390 to 2)) {
            composeRule.runOnIdle { width.value = dp }
            val nodes = composeRule.runOnIdle { grid.layoutInfo.visibleItemsInfo }
            val columns = nodes.map { it.offset.x }.distinct().size
            android.util.Log.i("DiscoveryTest", "width=$dp columns=$columns first=${nodes.first().index}")
            assertEquals("$dp dp", lanes, columns)
            assertTrue("lost anchor at $dp dp", nodes.any { it.index == 50 })
            composeRule.filterBy("jmcomic-tag:Art", checkOnly = true)
            composeRule.filterBy("hanime-tag:Studio", checkOnly = true)
            composeRule.onNode(hasSetTextAction()).assertTextContains("moon")
            composeRule.onNodeWithText("C1").assertDoesNotExist()
        }
        assertEquals(listOf("comic", "video"), requests.sorted())
    }

    @Test
    fun untaggedComicsRecoverTagsAndReturnToScrolledFeedWithoutReloading() {
        val retained = DiscoveryState()
        val visible = mutableStateOf(true)
        val requests = CopyOnWriteArrayList<String>()
        composeRule.setContent {
            val holder = rememberSaveableStateHolder()
            if (visible.value) holder.SaveableStateProvider("feed") {
                MixedFeedScreen(retained = retained, onOpenVideo = {}, onOpenComic = {},
                    videoSearch = { _, _ ->
                        requests.add("video")
                        HanimeSearchPage((1..30).map { HanimeVideoItem("v$it", "V$it", "", tags = listOf("Studio")) }, 1)
                    },
                    comicSearch = { _, _ ->
                        requests.add("comic")
                        ComicSearchPage((1..30).map { ComicSummary("$it", "C$it", emptyList(), emptyList(), "") }, 1, 1)
                    },
                    comicTagLookup = { listOf(if (it == "1") "Other" else "Fantasy") }
                )
            }
        }
        composeRule.filterBy("jmcomic-tag:Fantasy")
        composeRule.onNodeWithText("C1").assertDoesNotExist()
        composeRule.onNodeWithTag("mixed-feed-list").performScrollToIndex(26)
        composeRule.onNodeWithText("C15").assertIsDisplayed()
        composeRule.runOnIdle { visible.value = false }
        composeRule.waitForIdle()
        composeRule.runOnIdle { visible.value = true }
        composeRule.onNodeWithText("C15").assertIsDisplayed()
        composeRule.filterBy("jmcomic-tag:Fantasy", checkOnly = true)
        assertEquals(listOf("comic", "video"), requests.sorted())
    }

    @Test
    fun openingEitherSiteRestoresExactViewportAndSeparateSearchFilters() {
        val retained = DiscoveryState()
        val opened = mutableStateOf<String?>(null)
        val requests = CopyOnWriteArrayList<String>()
        var activeGrid: LazyStaggeredGridState? = null
        composeRule.setContent {
            val holder = rememberSaveableStateHolder()
            if (opened.value == null) holder.SaveableStateProvider("feed") {
                val grid = rememberLazyStaggeredGridState()
                activeGrid = grid
                MixedFeedScreen(
                    retained = retained,
                    listState = grid,
                    onOpenVideo = { opened.value = it.title },
                    onOpenComic = { opened.value = it.title },
                    videoSearch = { term, _ ->
                        requests.add("v:$term")
                        HanimeSearchPage((1..50).map {
                            HanimeVideoItem("v$it", "V$term-$it", "", tags = listOf("Studio"))
                        }, 1)
                    },
                    comicSearch = { term, _ ->
                        requests.add("c:$term")
                        ComicSearchPage((1..50).map {
                            ComicSummary("c$it", "C$term-$it", emptyList(), listOf("Fantasy"), "")
                        }, 1, 1)
                    }
                )
            } else {
                Column {
                    Text("Opened ${opened.value}")
                    TextButton(onClick = { opened.value = null }) { Text("Back to feed") }
                }
            }
        }
        composeRule.onNodeWithContentDescription("搜索模式").performClick()
        composeRule.onNodeWithText("分别搜").performClick()
        composeRule.onNodeWithTag("query-main").performTextReplacement("moon")
        composeRule.onNodeWithTag("query-comic").performTextReplacement("sun")
        composeRule.onNodeWithContentDescription("搜索").performClick()
        composeRule.filterBy("hanime-tag:Studio")
        composeRule.filterBy("jmcomic-tag:Fantasy")

        for (source in listOf("video", "comic")) {
            composeRule.runOnIdle { checkNotNull(activeGrid).requestScrollToItem(36, 43) }
            composeRule.waitForIdle()
            val previousGrid = checkNotNull(activeGrid)
            val checkpoint = composeRule.runOnIdle {
                previousGrid.firstVisibleItemIndex to previousGrid.firstVisibleItemScrollOffset
            }
            val viewport = composeRule.runOnIdle {
                previousGrid.layoutInfo.visibleItemsInfo.map { Triple(it.key, it.offset, it.size) }
            }
            assertTrue("Fixture did not create a nonzero scroll offset", checkpoint.second > 0)
            val title = viewport.asSequence()
                .filter { it.first.toString().startsWith("$source:") }
                .map {
                    val number = it.first.toString().substringAfter(':').drop(1)
                    if (source == "video") "Vmoon-$number" else "Csun-$number"
                }
                .first { candidate ->
                    runCatching { composeRule.onNodeWithText(candidate).assertIsDisplayed() }.isSuccess
                }
            composeRule.onNode(hasText(title) and hasClickAction()).performClick()
            composeRule.onNodeWithText("Opened $title").assertIsDisplayed()
            composeRule.onNodeWithTag("mixed-feed-list").assertDoesNotExist()
            composeRule.onNodeWithText("Back to feed").performClick()
            composeRule.onNodeWithText(title).assertIsDisplayed()
            assertTrue("Feed composition was not recreated", previousGrid !== activeGrid)
            assertEquals(
                "Lost the saved scroll offset after opening $source",
                checkpoint,
                composeRule.runOnIdle {
                    checkNotNull(activeGrid).let {
                        it.firstVisibleItemIndex to it.firstVisibleItemScrollOffset
                    }
                }
            )
            assertEquals(
                "Cards changed position after opening $source",
                viewport,
                composeRule.runOnIdle {
                    checkNotNull(activeGrid).layoutInfo.visibleItemsInfo.map {
                        Triple(it.key, it.offset, it.size)
                    }
                }
            )
            composeRule.onNodeWithTag("query-main").assertTextContains("moon")
            composeRule.onNodeWithTag("query-comic").assertTextContains("sun")
            composeRule.filterBy("hanime-tag:Studio", checkOnly = true)
            composeRule.filterBy("jmcomic-tag:Fantasy", checkOnly = true)
        }
        assertEquals(listOf("c:", "c:sun", "v:", "v:moon"), requests.sorted())
    }

    @Test
    fun searchKeepsBothSourcesAndIndependentTagsPreserveCardRoutes() {
        val videoQueries = CopyOnWriteArrayList<String>()
        val comicQueries = CopyOnWriteArrayList<String>()
        val videoTagRequests = CopyOnWriteArrayList<String>()
        val openedVideos = CopyOnWriteArrayList<HanimeVideoItem>()
        val openedComics = CopyOnWriteArrayList<ComicSummary>()
        val matchingVideo = HanimeVideoItem(
            videoCode = "video-moon",
            title = "Matching video",
            coverUrl = "",
            artist = "Action"
        )
        val otherVideo = matchingVideo.copy(
            videoCode = "video-other",
            title = "Other video",
            artist = "Comedy"
        )
        val defaultVideo = matchingVideo.copy(videoCode = "video-default", title = "Default video")
        val matchingComic = ComicSummary(
            id = "comic-moon",
            title = "Matching comic",
            authors = emptyList(),
            tags = listOf("Fantasy"),
            coverUrl = ""
        )
        val otherComic = matchingComic.copy(
            id = "comic-other",
            title = "Other comic",
            tags = listOf("Unrelated")
        )
        val defaultComic = matchingComic.copy(id = "comic-default", title = "Default comic")

        composeRule.setContent {
            MaterialTheme {
                MixedFeedScreen(
                    onOpenVideo = { openedVideos.add(it) },
                    onOpenComic = { openedComics.add(it) },
                    videoSearch = { query, _ ->
                        videoQueries.add(query)
                        HanimeSearchPage(
                            items = if (query.isBlank()) {
                                listOf(defaultVideo)
                            } else {
                                listOf(matchingVideo, otherVideo)
                            },
                            totalPages = 1
                        )
                    },
                    comicSearch = { query, _ ->
                        comicQueries.add(query)
                        ComicSearchPage(
                            items = if (query.isBlank()) {
                                listOf(defaultComic)
                            } else {
                                listOf(matchingComic, otherComic)
                            },
                            page = 1,
                            totalPages = 1
                        )
                    },
                    videoTagLookup = { videoCode ->
                        videoTagRequests.add(videoCode)
                        when (videoCode) {
                            matchingVideo.videoCode -> listOf("Sci-Fi")
                            otherVideo.videoCode -> listOf("Comedy")
                            else -> emptyList()
                        }
                    }
                )
            }
        }

        fun waitForBothSources(query: String, phase: String) {
            composeRule.waitUntil(10_000) { query in videoQueries && query in comicQueries }
            android.util.Log.i("DiscoveryTest", "$phase: video=${videoQueries.size}, comic=${comicQueries.size}")
        }

        val feed = composeRule.onNodeWithTag("mixed-feed-list")
        fun assertVisibleCard(title: String) {
            feed.performScrollToNode(hasText(title))
            composeRule.onNodeWithText(title).assertIsDisplayed()
        }

        waitForBothSources("", "Initial feed load")
        assertVisibleCard(defaultVideo.title)
        assertVisibleCard(defaultComic.title)

        composeRule.onNode(hasSetTextAction()).performTextInput("moon")
        composeRule.onNodeWithContentDescription("搜索").performClick()
        waitForBothSources("moon", "Submitted search")
        assertVisibleCard(matchingVideo.title)
        assertVisibleCard(otherVideo.title)
        assertVisibleCard(matchingComic.title)
        assertVisibleCard(otherComic.title)
        composeRule.waitUntil(10_000) {
            matchingVideo.videoCode in videoTagRequests &&
                otherVideo.videoCode in videoTagRequests
        }

        composeRule.filterBy("hanime-tag:Sci-Fi")
        assertVisibleCard(matchingVideo.title)
        assertVisibleCard(otherComic.title)
        composeRule.filterBy("jmcomic-tag:Fantasy")
        composeRule.filterBy("hanime-tag:Sci-Fi", checkOnly = true)
        composeRule.filterBy("jmcomic-tag:Fantasy", checkOnly = true)
        composeRule.onNodeWithText(otherComic.title).assertDoesNotExist()
        composeRule.onNodeWithText(otherVideo.title).assertDoesNotExist()
        assertVisibleCard(matchingVideo.title)
        assertVisibleCard(matchingComic.title)

        composeRule.filterBy("hanime-tag:all")
        composeRule.filterBy("jmcomic-tag:Fantasy", checkOnly = true)
        assertVisibleCard(otherVideo.title)
        assertVisibleCard(matchingComic.title)
        composeRule.filterBy("jmcomic-tag:all")
        assertVisibleCard(otherComic.title)

        feed.performScrollToNode(hasText(matchingVideo.title))
        composeRule.onNode(hasText(matchingVideo.title) and hasClickAction()).performClick()
        feed.performScrollToNode(hasText(matchingComic.title))
        composeRule.onNode(hasText(matchingComic.title) and hasClickAction()).performClick()

        assertEquals(listOf(matchingVideo.copy(tags = listOf("Sci-Fi"))), openedVideos.toList())
        assertEquals(listOf(matchingComic), openedComics.toList())
        assertTrue(videoQueries.contains("moon"))
        assertTrue(comicQueries.contains("moon"))
    }
}
