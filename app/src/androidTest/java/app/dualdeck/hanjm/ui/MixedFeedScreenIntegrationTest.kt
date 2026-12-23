package app.dualdeck.hanjm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createComposeRule
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.HanimeSearchPage
import app.dualdeck.hanjm.data.HanimeVideoItem
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MixedFeedScreenIntegrationTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun submittedSearchLoadsBothSourcesAndCardsDispatchToTheirCallbacks() {
        val videoQueries = CopyOnWriteArrayList<String>()
        val comicQueries = CopyOnWriteArrayList<String>()
        val openedVideos = CopyOnWriteArrayList<HanimeVideoItem>()
        val openedComics = CopyOnWriteArrayList<ComicSummary>()
        val video = HanimeVideoItem(
            videoCode = "video-moon",
            title = "Moon video",
            coverUrl = "",
            artist = "Action"
        )
        val otherVideo = video.copy(
            videoCode = "video-moon-other",
            title = "Moon other video",
            artist = "Comedy"
        )
        val defaultVideo = video.copy(videoCode = "video-default", title = "Default video")
        val comic = ComicSummary(
            id = "comic-moon",
            title = "Moon comic",
            authors = emptyList(),
            tags = listOf("Fantasy"),
            coverUrl = ""
        )
        val defaultComic = comic.copy(id = "comic-default", title = "Default comic")

        composeRule.setContent {
            MaterialTheme {
                MixedFeedScreen(
                    onOpenVideo = {
                        openedVideos.add(it)
                        Unit
                    },
                    onOpenComic = {
                        openedComics.add(it)
                        Unit
                    },
                    videoSearch = { query, _ ->
                        videoQueries.add(query)
                        HanimeSearchPage(
                            items = if (query.isBlank()) {
                                listOf(defaultVideo)
                            } else {
                                listOf(video, otherVideo)
                            },
                            totalPages = 1
                        )
                    },
                    comicSearch = { query, _ ->
                        comicQueries.add(query)
                        ComicSearchPage(
                            items = listOf(if (query.isBlank()) defaultComic else comic),
                            page = 1,
                            totalPages = 1
                        )
                    },
                    videoTagLookup = { videoCode ->
                        when (videoCode) {
                            video.videoCode -> listOf("Sci-Fi")
                            otherVideo.videoCode -> listOf("Comedy")
                            else -> emptyList()
                        }
                    }
                )
            }
        }

        fun waitForBothSources(query: String, phase: String) {
            val dispatched = runCatching {
                composeRule.waitUntil(10_000) {
                    query in videoQueries && query in comicQueries
                }
            }.isSuccess
            assertTrue(
                "$phase: videoQueries=${videoQueries.toList()}, comicQueries=${comicQueries.toList()}",
                dispatched
            )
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
        assertVisibleCard(video.title)
        assertVisibleCard(otherVideo.title)
        assertVisibleCard(comic.title)

        composeRule.waitUntil(10_000) {
            runCatching {
                composeRule.onNodeWithTag("hanime-tag:Sci-Fi").assertExists()
            }.isSuccess
        }
        composeRule.onNodeWithTag("hanime-tag:Sci-Fi").performClick()
        assertVisibleCard(video.title)
        composeRule.onNodeWithText(otherVideo.title).assertDoesNotExist()
        assertVisibleCard(comic.title)
        composeRule.onNodeWithTag("hanime-tag:all").performClick()

        feed.performScrollToNode(hasText(video.title))
        composeRule.onNode(hasText(video.title) and hasClickAction()).performClick()
        feed.performScrollToNode(hasText(comic.title))
        composeRule.onNode(hasText(comic.title) and hasClickAction()).performClick()

        assertEquals(listOf(video.copy(tags = listOf("Sci-Fi"))), openedVideos.toList())
        assertEquals(listOf(comic), openedComics.toList())
        assertTrue(videoQueries.contains("moon"))
        assertTrue(comicQueries.contains("moon"))
    }
}
