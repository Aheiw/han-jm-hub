package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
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
    fun filtersByMediaTypeAndAvailableComicTags() {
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
        assertEquals(listOf("Action", "Drama", "Romance"), mediaFeedTags(items))
        assertEquals(
            emptyList<String>(),
            mediaFeedTags(filterMediaFeed(items, FeedMediaFilter.VIDEO, null))
        )
    }

    private fun video(code: String, title: String) = HanimeVideoItem(
        videoCode = code,
        title = title,
        coverUrl = "https://hanime1.me/$code.jpg"
    )

    private fun comic(id: String, title: String, tags: List<String>) = ComicSummary(
        id = id,
        title = title,
        authors = emptyList(),
        tags = tags,
        coverUrl = "https://jm.example/$id.jpg"
    )
}
