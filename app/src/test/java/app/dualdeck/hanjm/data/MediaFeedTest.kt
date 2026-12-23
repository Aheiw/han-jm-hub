package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFeedTest {
    @Test
    fun mixesBothSourcesInStableOrderWithTypedKeys() {
        val items = mixMediaFeed(
            videos = listOf(
                video("123", "Video one"),
                video("456", "Video two")
            ),
            comics = listOf(
                comic("123", "Comic one", listOf("Action")),
                comic("789", "Comic two", listOf("Romance"))
            )
        )

        assertEquals(
            listOf("video:123", "comic:123", "video:456", "comic:789"),
            items.map(MixedFeedItem::key)
        )
        assertEquals(4, items.distinctBy(MixedFeedItem::key).size)
    }

    @Test
    fun filtersByMediaTypeAndAvailableContentTags() {
        val items = mixMediaFeed(
            videos = listOf(video("video-1", "Video one")),
            comics = listOf(
                comic("comic-1", "Comic one", listOf("Action", "Drama")),
                comic("comic-2", "Comic two", listOf("Romance"))
            )
        )

        assertEquals(
            listOf("video:video-1"),
            filterMediaFeed(items, FeedMediaFilter.VIDEO, null, null)
                .map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("comic:comic-1", "comic:comic-2"),
            filterMediaFeed(items, FeedMediaFilter.COMIC, null, null)
                .map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("video:video-1", "comic:comic-1"),
            filterMediaFeed(items, FeedMediaFilter.ALL, null, "Action")
                .map(MixedFeedItem::key)
        )
        assertEquals(
            listOf(UNCLASSIFIED_MEDIA_TAG),
            mediaFeedTags(items, FeedTagSource.HANIME)
        )
        assertEquals(
            listOf("Action", "Drama", "Romance"),
            mediaFeedTags(items, FeedTagSource.JMCOMIC)
        )
        assertEquals(
            listOf(UNCLASSIFIED_MEDIA_TAG),
            mediaFeedTags(
                filterMediaFeed(items, FeedMediaFilter.VIDEO, null, null),
                FeedTagSource.HANIME
            )
        )
    }

    @Test
    fun siteTagFiltersOnlyTheirOwnCardsAndShowsUnclassifiedFallback() {
        val items = mixMediaFeed(
            videos = listOf(video("video-1", "Video one", artist = " Action ")),
            comics = listOf(
                comic("comic-1", "Comic one", listOf("Action")),
                comic("comic-2", "Comic two", emptyList())
            )
        )

        assertEquals(
            listOf("video:video-1", "comic:comic-1", "comic:comic-2"),
            filterMediaFeed(items, FeedMediaFilter.ALL, " Action ", null)
                .map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("video:video-1", "comic:comic-1"),
            filterMediaFeed(items, FeedMediaFilter.ALL, "Action", "Action")
                .map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("video:video-1", "comic:comic-2"),
            filterMediaFeed(items, FeedMediaFilter.ALL, null, UNCLASSIFIED_MEDIA_TAG)
                .map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("Action"),
            mediaFeedTags(items, FeedTagSource.HANIME)
        )
        assertEquals(
            listOf("Action", UNCLASSIFIED_MEDIA_TAG),
            mediaFeedTags(items, FeedTagSource.JMCOMIC)
        )
    }

    @Test
    fun videoTagsAndArtistAreBothAvailableToTheHanimeFilter() {
        val items = mixMediaFeed(
            videos = listOf(
                video("video-1", "Tagged video", artist = "Studio").copy(
                    tags = listOf("Sci-Fi", "Action")
                ),
                video("video-2", "Other video", artist = "Studio B")
            ),
            comics = listOf(comic("comic-1", "Comic", listOf("Sci-Fi")))
        )

        assertEquals(
            listOf("Action", "Sci-Fi", "Studio", "Studio B"),
            mediaFeedTags(items, FeedTagSource.HANIME)
        )
        assertEquals(
            listOf("video:video-1", "comic:comic-1"),
            filterMediaFeed(items, FeedMediaFilter.ALL, "Sci-Fi", null)
                .map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("video:video-1", "comic:comic-1"),
            filterMediaFeed(items, FeedMediaFilter.ALL, "Studio", null)
                .map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("comic:comic-1", "video:video-2"),
            filterMediaFeed(items, FeedMediaFilter.ALL, "Studio B", null)
                .map(MixedFeedItem::key)
        )
    }

    @Test
    fun eachSiteTagFilterIgnoresLatinLetterCase() {
        val items = mixMediaFeed(
            videos = listOf(video("video-1", "Video one", artist = "ACTION")),
            comics = listOf(comic("comic-1", "Comic one", listOf("Action", " action ")))
        )

        assertEquals(
            listOf("ACTION"),
            mediaFeedTags(items, FeedTagSource.HANIME)
        )
        assertEquals(
            listOf("Action"),
            mediaFeedTags(items, FeedTagSource.JMCOMIC)
        )
        assertEquals(
            listOf("video:video-1", "comic:comic-1"),
            filterMediaFeed(items, FeedMediaFilter.ALL, "action", "ACTION")
                .map(MixedFeedItem::key)
        )
    }

    @Test
    fun automaticPaginationIsLimitedToUnfilteredMixedFeed() {
        assertTrue(shouldAutoLoadMediaFeed(FeedMediaFilter.ALL, null, null))
        assertTrue(shouldAutoLoadMediaFeed(FeedMediaFilter.ALL, "  ", null))
        assertFalse(shouldAutoLoadMediaFeed(FeedMediaFilter.ALL, "Action", null))
        assertFalse(shouldAutoLoadMediaFeed(FeedMediaFilter.ALL, null, "Action"))
        assertFalse(shouldAutoLoadMediaFeed(FeedMediaFilter.VIDEO, null, null))
        assertFalse(shouldAutoLoadMediaFeed(FeedMediaFilter.COMIC, null, null))
    }

    @Test
    fun pageStateAppendsAndDeduplicatesItemsBySourceKey() {
        val firstPage = FeedPageState<String>()
            .startLoading()
            .completePage(1, listOf("one", "two"), pageCount = 3) { it }
        val secondPage = firstPage
            .startLoading()
            .completePage(2, listOf("two", "three"), pageCount = 3) { it }

        assertEquals(listOf("one", "two", "three"), secondPage.items)
        assertEquals(3, secondPage.nextPage)
        assertTrue(secondPage.canLoadMoreAutomatically)
    }

    @Test
    fun pageStateDoesNotAdvanceAfterFailureAndAllowsExplicitRetry() {
        val failed = FeedPageState<String>()
            .startLoading()
            .fail("network error")

        assertEquals(1, failed.nextPage)
        assertFalse(failed.canLoadMoreAutomatically)
        assertFalse(failed.startLoading().isLoading)
        assertTrue(failed.startLoading(retry = true).isLoading)
    }

    @Test
    fun pageStateStopsAtLastPageAndIgnoresOutOfOrderResponses() {
        val firstPage = FeedPageState<String>()
            .startLoading()
            .completePage(1, listOf("one"), pageCount = 1) { it }

        assertFalse(firstPage.hasMore)
        assertFalse(firstPage.startLoading().isLoading)
        assertEquals(firstPage, firstPage.completePage(3, listOf("stale"), 3) { it })
    }

    private fun video(code: String, title: String, artist: String? = null) = HanimeVideoItem(
        videoCode = code,
        title = title,
        coverUrl = "https://hanime1.me/$code.jpg",
        artist = artist
    )

    private fun comic(id: String, title: String, tags: List<String>) = ComicSummary(
        id = id,
        title = title,
        authors = emptyList(),
        tags = tags,
        coverUrl = "https://jm.example/$id.jpg"
    )
}
