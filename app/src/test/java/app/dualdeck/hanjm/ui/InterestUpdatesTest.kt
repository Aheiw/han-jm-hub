package app.dualdeck.hanjm.ui

import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.HanimeVideoItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterestUpdatesTest {
    @Test
    fun comicFavoriteTagsAreStableAcrossPagesAndRetryAfterLookupFailure() = runBlocking {
        val state = DiscoveryState()
        var requests = 0

        val first = runCatching {
            state.comicFavoriteTags(4, "member") {
                requests++
                error("temporary failure")
            }
        }
        val tags = state.comicFavoriteTags(4, "member") {
            requests++
            listOf("原神", "原神", "崩壞：星穹鐵道")
        }
        val laterPageTags = state.comicFavoriteTags(4, "member") {
            requests++
            listOf("不应重新读取")
        }

        assertTrue(first.isFailure)
        assertEquals(listOf("原神", "崩壞：星穹鐵道"), tags)
        assertEquals(tags, laterPageTags)
        assertEquals(2, requests)
    }

    @Test
    fun videoInterestPagesAreMergedByUploadTimeAcrossSourcePageBoundaries() = runBlocking {
        val pages = mapOf(
            ("subscriptions" to 1) to listOf(video("1000", "2026-10-10"), video("100", "2026-10-01")),
            ("subscriptions" to 2) to listOf(video("99", "2026-09-30"), video("98", "2026-09-29")),
            ("tag" to 1) to listOf(video("900", "2026-10-09"), video("800", "2026-10-08")),
            ("tag" to 2) to listOf(video("700", "2026-10-07"), video("600", "2026-10-06"))
        )
        val feed = NewestFirstFeed<HanimeVideoItem, String>(
            id = HanimeVideoItem::videoCode,
            pageSize = 3,
            order = Comparator { left, right ->
                (uploadMillis(right.uploadTime, 1_800_000_000_000L) ?: Long.MIN_VALUE)
                    .compareTo(uploadMillis(left.uploadTime, 1_800_000_000_000L) ?: Long.MIN_VALUE)
            }
        )
        val requests = mutableListOf<Pair<String, Int>>()
        val fetch: suspend (String, Int) -> Pair<List<HanimeVideoItem>, Int>? = { source, page ->
            requests += source to page
            pages[source to page].orEmpty() to 2
        }

        val first = feed.page(listOf("subscriptions", "tag"), 1, fetch)
        val second = feed.page(listOf("subscriptions", "tag"), 2, fetch)
        val third = feed.page(listOf("subscriptions", "tag"), 3, fetch)

        assertEquals(listOf("1000", "900", "800"), first?.first?.map { it.videoCode })
        assertEquals(listOf("700", "600", "100"), second?.first?.map { it.videoCode })
        assertEquals(listOf("99", "98"), third?.first?.map { it.videoCode })
        assertTrue(requests.contains("tag" to 2))
        assertTrue(requests.contains("subscriptions" to 2))
    }

    @Test
    fun comicInterestsMergeAuthorAndTagPagesAndDeduplicateOverlappingResults() = runBlocking {
        val pages = mapOf(
            ("tag" to 1) to listOf(comic("1000"), comic("700")),
            ("tag" to 2) to listOf(comic("500")),
            ("author" to 1) to listOf(comic("900"), comic("700")),
            ("author" to 2) to listOf(comic("600"))
        )
        val feed = NewestFirstFeed<ComicSummary, String>(
            id = ComicSummary::id,
            pageSize = 2,
            order = Comparator { left, right ->
                (right.id.toLongOrNull() ?: Long.MIN_VALUE)
                    .compareTo(left.id.toLongOrNull() ?: Long.MIN_VALUE)
            }
        )
        val fetch: suspend (String, Int) -> Pair<List<ComicSummary>, Int>? = { source, page ->
            pages[source to page].orEmpty() to 2
        }

        val first = feed.page(listOf("tag", "author"), 1, fetch)
        val second = feed.page(listOf("tag", "author"), 2, fetch)
        val third = feed.page(listOf("tag", "author"), 3, fetch)

        assertEquals(listOf("1000", "900"), first?.first?.map { it.id })
        assertEquals(listOf("700", "600"), second?.first?.map { it.id })
        assertEquals(listOf("500"), third?.first?.map { it.id })
    }

    @Test
    fun changingAccountOrRefreshGenerationStartsASeparateMergedFeed() = runBlocking {
        val feed = NewestFirstFeed<ComicSummary, Pair<Int, String>>(
            id = ComicSummary::id,
            pageSize = 2,
            order = Comparator { left, right -> right.id.toLong().compareTo(left.id.toLong()) }
        )
        val first = feed.page(listOf(1 to "first"), 1) { _, _ -> listOf(comic("5"), comic("4")) to 1 }
        val refreshed = feed.page(listOf(2 to "first"), 1) { _, _ -> listOf(comic("9"), comic("8")) to 1 }

        assertEquals(listOf("5", "4"), first?.first?.map { it.id })
        assertEquals(listOf("9", "8"), refreshed?.first?.map { it.id })
    }

    @Test
    fun relativeTimesAndCalendarDatesAreParsed() {
        val now = 1_800_000_000_000L
        val seconds = mapOf(
            "2 秒前" to 2L,
            "3 分钟前" to 180L,
            "3 分鐘前" to 180L,
            "4 小时前" to 14_400L,
            "4 小時前" to 14_400L,
            "5 天前" to 432_000L,
            "1 日前" to 86_400L,
            "2 周前" to 1_209_600L,
            "2 週前" to 1_209_600L,
            "2 个月前" to 5_184_000L,
            "2 個月前" to 5_184_000L,
            "1 年前" to 31_536_000L
        )
        seconds.forEach { (text, age) ->
            assertEquals(text, now - age * 1_000, uploadMillis(text, now))
        }
        assertEquals(now, uploadMillis("刚刚", now))
        assertEquals(now, uploadMillis("剛剛", now))
        assertEquals(null, uploadMillis("未知", now))
    }

    private fun video(id: String, uploaded: String) =
        HanimeVideoItem(id, "Video $id", "", uploadTime = uploaded)

    private fun comic(id: String) =
        ComicSummary(id, "Comic $id", emptyList(), emptyList(), "")
}
