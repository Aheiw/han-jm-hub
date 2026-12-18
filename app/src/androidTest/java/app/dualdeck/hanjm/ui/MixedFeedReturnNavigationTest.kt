package app.dualdeck.hanjm.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNode
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import app.dualdeck.hanjm.data.ChapterSummary
import app.dualdeck.hanjm.data.ComicDetail
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.HanimeSearchPage
import app.dualdeck.hanjm.data.HanimeVideoDetail
import app.dualdeck.hanjm.data.HanimeVideoItem
import org.junit.Rule
import org.junit.Test

class MixedFeedReturnNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun feedKeepsSearchAndIndependentTagsWhenReturningFromVideoAndComic() {
        composeRule.setContent {
            DualDeckAppWithLoaders(
                videoPageLoader = { query, _ ->
                    HanimeSearchPage(
                        items = (1..6).flatMap { index ->
                            listOf(
                                video(
                                    "action-$index-$query",
                                    "Video Action $index ${query.ifBlank { "latest" }}",
                                    "Action"
                                ),
                                video(
                                    "romance-$index-$query",
                                    "Video Romance $index ${query.ifBlank { "latest" }}",
                                    "Romance"
                                )
                            )
                        },
                        totalPages = 1
                    )
                },
                comicPageLoader = { query, page ->
                    ComicSearchPage(
                        items = (1..6).flatMap { index ->
                            listOf(
                                comic(
                                    "action-$index-$query",
                                    "Comic Action $index ${query.ifBlank { "latest" }}",
                                    "Action"
                                ),
                                comic(
                                    "romance-$index-$query",
                                    "Comic Romance $index ${query.ifBlank { "latest" }}",
                                    "Romance"
                                )
                            )
                        },
                        page = page,
                        totalPages = 1
                    )
                },
                videoDetailLoader = { code ->
                    HanimeVideoDetail(
                        videoCode = code,
                        title = "Video detail",
                        coverUrl = null,
                        views = null,
                        uploadTime = null,
                        introduction = null,
                        tags = emptyList(),
                        sources = emptyList()
                    )
                },
                comicDetailLoader = { id ->
                    ComicDetail(
                        id = id,
                        title = "Comic detail",
                        description = "",
                        authors = emptyList(),
                        tags = emptyList(),
                        coverUrl = "",
                        chapters = listOf(ChapterSummary("chapter-1", "Chapter 1", 1))
                    )
                }
            )
        }

        composeRule.onNodeWithTag("mixed-feed-search").performTextInput("moon")
        composeRule.onNodeWithTag("mixed-feed-submit").performClick()
        composeRule.waitUntil(15_000) {
            composeRule.onAllNodesWithText("Video Action 1 moon").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("Comic Action 1 moon").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("hanime-tag:Action").performClick()
        composeRule.onNodeWithTag("jmcomic-tag:Action").performClick()

        composeRule.onNode(hasText("Video Action 1 moon") and hasClickAction()).performClick()
        waitForText("Video detail")
        pressBack()
        waitForText("Video Action 1 moon")
        assertFilterStateRestored()
        composeRule.onNodeWithText("Video Action 1 moon").assertIsDisplayed()
        composeRule.onNodeWithText("Video Romance 1 moon").assertDoesNotExist()

        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasText("Comic Action 6 moon"))
        composeRule.onNode(hasText("Comic Action 6 moon") and hasClickAction()).performClick()
        waitForText("Comic detail")
        pressBack()
        waitForText("Comic Action 6 moon")
        assertFilterStateRestored()
        composeRule.onNodeWithText("Comic Action 6 moon").assertIsDisplayed()
        composeRule.onNodeWithText("Comic Romance 6 moon").assertDoesNotExist()
    }

    private fun assertFilterStateRestored() {
        composeRule.onNodeWithTag("mixed-feed-search").assertTextContains("moon")
        composeRule.onNodeWithTag("hanime-tag:Action").assertIsSelected()
        composeRule.onNodeWithTag("jmcomic-tag:Action").assertIsSelected()
    }

    private fun pressBack() {
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mixed-feed-search").assertExists()
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(15_000) {
            composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(text).assertIsDisplayed()
    }

    private fun video(code: String, title: String, artist: String) =
        HanimeVideoItem(
            videoCode = code,
            title = title,
            coverUrl = "",
            artist = artist
        )

    private fun comic(id: String, title: String, tag: String) =
        ComicSummary(
            id = id,
            title = title,
            authors = emptyList(),
            tags = listOf(tag),
            coverUrl = ""
        )
}
