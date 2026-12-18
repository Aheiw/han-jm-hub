package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.runtime.mutableStateOf
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.FeedMediaFilter
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.mixMediaFeed
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MixedFeedResultsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun siteTagFiltersAreIndependent() {
        val items = mixMediaFeed(
            videos = listOf(
                video("video-action", "Matching video", "Action"),
                video("video-romance", "Unrelated video", "Romance")
            ),
            comics = listOf(
                comic("comic-action", "Matching comic", listOf("Action")),
                comic("comic-romance", "Unrelated comic", listOf("Romance"))
            )
        )
        val selectedHanimeTag = mutableStateOf<String?>(null)
        val selectedJmComicTag = mutableStateOf<String?>(null)

        composeRule.setContent {
            MaterialTheme {
                MixedFeedResults(
                    modifier = Modifier.fillMaxSize(),
                    items = items,
                    mediaFilter = FeedMediaFilter.ALL,
                    selectedHanimeTag = selectedHanimeTag.value,
                    onSelectedHanimeTagChange = { selectedHanimeTag.value = it },
                    selectedJmComicTag = selectedJmComicTag.value,
                    onSelectedJmComicTagChange = { selectedJmComicTag.value = it },
                    submittedQuery = "",
                    listState = rememberLazyListState(),
                    videosLoading = false,
                    comicsLoading = false,
                    videoError = null,
                    comicError = null,
                    bothSourcesFailed = false,
                    videoHasMore = false,
                    comicHasMore = false,
                    canLoadMoreAutomatically = false,
                    onRetry = {},
                    onLoadMore = {},
                    onOpenVideo = {},
                    onOpenComic = {}
                )
            }
        }

        composeRule.onNodeWithText("Matching video").assertExists()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Matching comic"))
        composeRule.onNodeWithText("Matching comic").assertExists()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Unrelated video"))
        composeRule.onNodeWithText("Unrelated video").assertExists()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Unrelated comic"))
        composeRule.onNodeWithText("Unrelated comic").assertExists()
        composeRule.onNodeWithTag("hanime-tag:Action").performClick()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Matching video"))
        composeRule.onNodeWithText("Matching video").assertExists()
        composeRule.onNodeWithText("Unrelated video").assertDoesNotExist()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Matching comic"))
        composeRule.onNodeWithText("Matching comic").assertExists()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Unrelated comic"))
        composeRule.onNodeWithText("Unrelated comic").assertExists()

        composeRule.onNodeWithTag("jmcomic-tag:Action").performClick()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Matching video"))
        composeRule.onNodeWithText("Matching video").assertExists()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Matching comic"))
        composeRule.onNodeWithText("Matching comic").assertExists()
        composeRule.onNodeWithText("Unrelated comic").assertDoesNotExist()
        composeRule.onNodeWithText("Unrelated video").assertDoesNotExist()
        composeRule.onNodeWithText("视频").assertExists()
        composeRule.onNodeWithText("漫画").assertExists()
    }

    @Test
    fun clickingVideoCardDispatchesTheSelectedVideo() {
        val selectedVideos = mutableListOf<HanimeVideoItem>()
        val items = mixMediaFeed(
            videos = listOf(video("video-action", "Matching video", "Action")),
            comics = listOf(comic("comic-action", "Matching comic", listOf("Action")))
        )

        composeRule.setContent {
            MaterialTheme {
                MixedFeedResults(
                    modifier = Modifier.fillMaxSize(),
                    items = items,
                    mediaFilter = FeedMediaFilter.ALL,
                    selectedHanimeTag = null,
                    onSelectedHanimeTagChange = {},
                    selectedJmComicTag = null,
                    onSelectedJmComicTagChange = {},
                    submittedQuery = "",
                    listState = rememberLazyListState(),
                    videosLoading = false,
                    comicsLoading = false,
                    videoError = null,
                    comicError = null,
                    bothSourcesFailed = false,
                    videoHasMore = false,
                    comicHasMore = false,
                    canLoadMoreAutomatically = false,
                    onRetry = {},
                    onLoadMore = {},
                    onOpenVideo = { selectedVideos += it },
                    onOpenComic = {}
                )
            }
        }

        composeRule.onNode(hasText("Matching video") and hasClickAction()).performClick()

        assertEquals("video-action", selectedVideos.single().videoCode)
    }

    @Test
    fun clickingComicCardDispatchesTheSelectedComic() {
        val selectedComics = mutableListOf<ComicSummary>()
        val expectedComic = comic("comic-action", "Matching comic", listOf("Action"))
        val items = mixMediaFeed(
            videos = listOf(video("video-action", "Matching video", "Action")),
            comics = listOf(expectedComic)
        )

        composeRule.setContent {
            MaterialTheme {
                MixedFeedResults(
                    modifier = Modifier.fillMaxSize(),
                    items = items,
                    mediaFilter = FeedMediaFilter.ALL,
                    selectedHanimeTag = null,
                    onSelectedHanimeTagChange = {},
                    selectedJmComicTag = null,
                    onSelectedJmComicTagChange = {},
                    submittedQuery = "",
                    listState = rememberLazyListState(),
                    videosLoading = false,
                    comicsLoading = false,
                    videoError = null,
                    comicError = null,
                    bothSourcesFailed = false,
                    videoHasMore = false,
                    comicHasMore = false,
                    canLoadMoreAutomatically = false,
                    onRetry = {},
                    onLoadMore = {},
                    onOpenVideo = {},
                    onOpenComic = { selectedComics += it }
                )
            }
        }

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Matching comic"))
        composeRule.onNode(hasText("Matching comic") and hasClickAction()).performClick()

        assertEquals(expectedComic.id, selectedComics.single().id)
    }

    @Test
    fun feedOffersLoadMoreWhenOneSourceCanContinueAndTheOtherFailed() {
        var loadMoreClicks = 0
        val items = mixMediaFeed(
            videos = listOf(video("video-action", "Matching video", "Action")),
            comics = listOf(comic("comic-action", "Matching comic", listOf("Action")))
        )

        composeRule.setContent {
            MaterialTheme {
                MixedFeedResults(
                    modifier = Modifier.fillMaxSize(),
                    items = items,
                    mediaFilter = FeedMediaFilter.ALL,
                    selectedHanimeTag = null,
                    onSelectedHanimeTagChange = {},
                    selectedJmComicTag = "Action",
                    onSelectedJmComicTagChange = {},
                    submittedQuery = "",
                    listState = rememberLazyListState(),
                    videosLoading = false,
                    comicsLoading = false,
                    videoError = null,
                    comicError = "暂时无法加载",
                    bothSourcesFailed = false,
                    videoHasMore = true,
                    comicHasMore = true,
                    canLoadMoreAutomatically = true,
                    onRetry = {},
                    onLoadMore = { loadMoreClicks++ },
                    onOpenVideo = {},
                    onOpenComic = {}
                )
            }
        }

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("继续加载"))
        composeRule.onNodeWithText("继续加载").performClick()
        assertEquals(1, loadMoreClicks)
    }

    @Test
    fun nativeVideoFailureOffersHanimeWebsiteMode() {
        var websiteRequests = 0

        composeRule.setContent {
            MaterialTheme {
                MixedFeedResults(
                    modifier = Modifier.fillMaxSize(),
                    items = emptyList(),
                    mediaFilter = FeedMediaFilter.ALL,
                    selectedHanimeTag = null,
                    onSelectedHanimeTagChange = {},
                    selectedJmComicTag = null,
                    onSelectedJmComicTagChange = {},
                    submittedQuery = "sample",
                    listState = rememberLazyListState(),
                    videosLoading = false,
                    comicsLoading = false,
                    videoError = "Han1me 返回了站点验证页",
                    comicError = null,
                    bothSourcesFailed = false,
                    videoHasMore = false,
                    comicHasMore = false,
                    canLoadMoreAutomatically = false,
                    onRetry = {},
                    onLoadMore = {},
                    onOpenVideo = {},
                    onOpenComic = {},
                    onOpenHanimeWebsite = { websiteRequests++ }
                )
            }
        }

        composeRule.onNodeWithText("Han1me 网页").performClick()

        assertEquals(1, websiteRequests)
    }

    private fun video(code: String, title: String, artist: String) = HanimeVideoItem(
        videoCode = code,
        title = title,
        coverUrl = "",
        artist = artist
    )

    private fun comic(id: String, title: String, tags: List<String>) = ComicSummary(
        id = id,
        title = title,
        authors = emptyList(),
        tags = tags,
        coverUrl = ""
    )
}
