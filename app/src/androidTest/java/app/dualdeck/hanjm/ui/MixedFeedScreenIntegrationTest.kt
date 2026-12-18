package app.dualdeck.hanjm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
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
        assertVisibleCard(matchingVideo.title)
        assertVisibleCard(otherVideo.title)
        assertVisibleCard(matchingComic.title)
        assertVisibleCard(otherComic.title)
        composeRule.waitUntil(10_000) {
            matchingVideo.videoCode in videoTagRequests &&
                otherVideo.videoCode in videoTagRequests
        }

        composeRule.onNodeWithTag("hanime-tag:Sci-Fi").performClick()
        assertVisibleCard(matchingVideo.title)
        assertVisibleCard(otherComic.title)
        composeRule.onNodeWithTag("jmcomic-tag:Fantasy").performClick()
        composeRule.onNodeWithTag("hanime-tag:Sci-Fi").assertIsSelected()
        composeRule.onNodeWithTag("jmcomic-tag:Fantasy").assertIsSelected()
        assertVisibleCard(matchingVideo.title)
        assertVisibleCard(matchingComic.title)

        composeRule.onNodeWithTag("hanime-tag:all").performClick()
        composeRule.onNodeWithTag("jmcomic-tag:Fantasy").assertIsSelected()
        assertVisibleCard(otherVideo.title)
        assertVisibleCard(matchingComic.title)
        composeRule.onNodeWithTag("jmcomic-tag:all").performClick()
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
