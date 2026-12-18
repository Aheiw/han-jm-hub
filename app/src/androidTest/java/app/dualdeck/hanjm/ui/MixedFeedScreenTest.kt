package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.HanimeSearchPage
import app.dualdeck.hanjm.data.HanimeVideoItem
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MixedFeedScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun discoveryAndSearchLoadAndMixBothSources() {
        val videoQueries = CopyOnWriteArrayList<String>()
        val comicQueries = CopyOnWriteArrayList<String>()

        composeRule.setContent {
            MaterialTheme {
                MixedFeedScreen(
                    modifier = Modifier.fillMaxSize(),
                    onOpenVideo = {},
                    onOpenComic = {},
                    onOpenHanimeWebsite = {},
                    videoPageLoader = { query, _ ->
                        videoQueries += query
                        HanimeSearchPage(
                            items = listOf(
                                HanimeVideoItem(
                                    videoCode = "video-action-$query",
                                    title = "Video Action ${query.ifBlank { "latest" }}",
                                    coverUrl = "",
                                    artist = "Action"
                                ),
                                HanimeVideoItem(
                                    videoCode = "video-romance-$query",
                                    title = "Video Romance ${query.ifBlank { "latest" }}",
                                    coverUrl = "",
                                    artist = "Romance"
                                )
                            ),
                            totalPages = 1
                        )
                    },
                    comicPageLoader = { query, page ->
                        comicQueries += query
                        ComicSearchPage(
                            items = listOf(
                                ComicSummary(
                                    id = "comic-action-$query",
                                    title = "Comic Action ${query.ifBlank { "latest" }}",
                                    authors = emptyList(),
                                    tags = listOf("Action"),
                                    coverUrl = ""
                                ),
                                ComicSummary(
                                    id = "comic-romance-$query",
                                    title = "Comic Romance ${query.ifBlank { "latest" }}",
                                    authors = emptyList(),
                                    tags = listOf("Romance"),
                                    coverUrl = ""
                                )
                            ),
                            page = page,
                            totalPages = 1
                        )
                    }
                )
            }
        }

        waitForQuery("Han1me", "", videoQueries, "JMComic", comicQueries)
        waitForQuery("JMComic", "", comicQueries, "Han1me", videoQueries)
        composeRule.onNodeWithText("Video Action latest").assertExists()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Comic Action latest"))
        composeRule.onNodeWithText("Comic Action latest").assertExists()

        composeRule.onNodeWithTag("mixed-feed-search").performTextInput("moon")
        composeRule.onNodeWithTag("mixed-feed-submit").performClick()
        waitForQuery("Han1me", "moon", videoQueries, "JMComic", comicQueries)
        waitForQuery("JMComic", "moon", comicQueries, "Han1me", videoQueries)

        assertEquals(1, videoQueries.count { it == "moon" })
        assertEquals(1, comicQueries.count { it == "moon" })
        composeRule.onNodeWithText("Video Action moon").assertExists()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Comic Action moon"))
        composeRule.onNodeWithText("Comic Action moon").assertExists()

        composeRule.onNodeWithTag("hanime-tag:Action").performClick()
        composeRule.onNodeWithText("Video Action moon").assertExists()
        composeRule.onNodeWithText("Video Romance moon").assertDoesNotExist()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Comic Action moon"))
        composeRule.onNodeWithText("Comic Action moon").assertExists()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Comic Romance moon"))
        composeRule.onNodeWithText("Comic Romance moon").assertExists()

        composeRule.onNodeWithTag("jmcomic-tag:Action").performClick()
        composeRule.onNodeWithText("Video Action moon").assertExists()
        composeRule.onNodeWithText("Video Romance moon").assertDoesNotExist()
        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Comic Action moon"))
        composeRule.onNodeWithText("Comic Action moon").assertExists()
        composeRule.onNodeWithText("Comic Romance moon").assertDoesNotExist()

        assertTrue(videoQueries.any { it.isBlank() })
        assertTrue(comicQueries.any { it.isBlank() })
    }

    private fun waitForQuery(
        source: String,
        query: String,
        observedQueries: List<String>,
        otherSource: String,
        otherQueries: List<String>
    ) {
        var lastObserved = emptyList<String>()
        var lastOtherObserved = emptyList<String>()
        try {
            composeRule.waitUntil(15_000) {
                lastObserved = observedQueries.toList()
                lastOtherObserved = otherQueries.toList()
                query in lastObserved
            }
        } catch (error: Throwable) {
            val received = lastObserved.joinToString(
                prefix = "[",
                postfix = "]"
            ) { "<$it>" }
            val otherReceived = lastOtherObserved.joinToString(
                prefix = "[",
                postfix = "]"
            ) { "<$it>" }
            throw AssertionError(
                "Timed out waiting for $source query <$query>; received $received; " +
                    "$otherSource received $otherReceived",
                error
            )
        }
    }
}
