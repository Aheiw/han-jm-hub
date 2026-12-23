package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFeedTest {
    @Test
    fun shuffledPairsKeepKeysBalanceAndPrefixAcrossPagination() {
        val videos = (1..32).map { video("$it", "V$it") }
        val comics = (1..32).map { comic("$it", "C$it", emptyList()) }
        val patterns = (1..20).map { seed ->
            val items = mixMediaFeed(videos + videos, comics + comics, seed)
            assertEquals(64, items.size)
            assertEquals(mixMediaFeed(videos.take(12), comics.take(12), seed), items.take(24))
            assertEquals(videos, items.filterIsInstance<MixedFeedItem.Video>().map { it.item })
            assertEquals(comics, items.filterIsInstance<MixedFeedItem.Comic>().map { it.item })
            assertTrue(items.chunked(2).all { pair -> pair.map { it.javaClass }.distinct().size == 2 })
            items.map { it.key }
        }
        assertTrue(patterns.distinct().size > 1)
        assertEquals(32, mixMediaFeed(videos, emptyList(), 1).size)
    }

    @Test
    fun unequalPagesHoldSurplusUntilOtherSourceCatchesUpOrStops() {
        val videos = (1..20).map { video("$it", "V") }
        val comics = (1..8).map { comic("$it", "C", emptyList()) }
        val first = mixMediaFeed(videos, comics, 4, moreComics = true)
        assertEquals(16, first.size)
        val final = mixMediaFeed(videos, comics, 4, moreVideos = true)
        assertEquals(28, final.size)
        assertEquals(first, final.take(16))
        assertEquals(20, mixMediaFeed(videos, emptyList(), 4, moreComics = true).size)
    }

    @Test
    fun repeatingOrEmptyPagesStopAutomaticPaging() {
        val page = FeedPageState<String>().completePage(1, listOf("a"), 30) { it }
        assertFalse(page.completePage(2, listOf("a"), 30) { it }.hasMore)
        assertFalse(page.completePage(2, emptyList(), 30) { it }.hasMore)
    }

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
            filterMediaFeed(items, FeedMediaFilter.VIDEO, null).map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("comic:comic-1", "comic:comic-2"),
            filterMediaFeed(items, FeedMediaFilter.COMIC, null).map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("comic:comic-1"),
            filterMediaFeed(items, FeedMediaFilter.ALL, "Action").map(MixedFeedItem::key)
        )
        assertEquals(listOf("Action", "Drama", "Romance", UNCLASSIFIED_MEDIA_TAG), mediaFeedTags(items))
        assertEquals(
            listOf(UNCLASSIFIED_MEDIA_TAG),
            mediaFeedTags(filterMediaFeed(items, FeedMediaFilter.VIDEO, null))
        )
    }

    @Test
    fun filtersBothMediaTypesBySharedNormalizedTagAndShowsUnclassifiedFallback() {
        val items = mixMediaFeed(
            videos = listOf(video("video-1", "Video one", artist = " Action ")),
            comics = listOf(
                comic("comic-1", "Comic one", listOf("Action")),
                comic("comic-2", "Comic two", emptyList())
            )
        )

        assertEquals(
            listOf("video:video-1", "comic:comic-1"),
            filterMediaFeed(items, FeedMediaFilter.ALL, " Action ").map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("comic:comic-2"),
            filterMediaFeed(items, FeedMediaFilter.ALL, UNCLASSIFIED_MEDIA_TAG)
                .map(MixedFeedItem::key)
        )
        assertEquals(listOf("Action", UNCLASSIFIED_MEDIA_TAG), mediaFeedTags(items))
    }

    @Test
    fun filtersHanimeAndJmTagsIndependentlyInTheMixedFeed() {
        val items = mixMediaFeed(
            videos = listOf(
                video("video-1", "Video one", artist = "Action"),
                video("video-2", "Video two", artist = "Drama")
            ),
            comics = listOf(
                comic("comic-1", "Comic one", listOf("Romance")),
                comic("comic-2", "Comic two", listOf("Action"))
            )
        )

        assertEquals(
            listOf("video:video-1", "comic:comic-1", "comic:comic-2"),
            filterMediaFeed(
                items = items,
                mediaFilter = FeedMediaFilter.ALL,
                videoTag = "Action",
                comicTag = null
            ).map(MixedFeedItem::key)
        )
        assertEquals(
            listOf("video:video-1", "comic:comic-1"),
            filterMediaFeed(
                items = items,
                mediaFilter = FeedMediaFilter.ALL,
                videoTag = "Action",
                comicTag = "Romance"
            ).map(MixedFeedItem::key)
        )
        assertEquals(
            items.map(MixedFeedItem::key),
            filterMediaFeed(items, FeedMediaFilter.ALL, null, null)
                .map(MixedFeedItem::key)
        )
    }

    @Test
    fun actualVideoTagsAndArtistAreAvailableToTheHanimeFilter() {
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
            mediaFeedTags(items.filterIsInstance<MixedFeedItem.Video>())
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
