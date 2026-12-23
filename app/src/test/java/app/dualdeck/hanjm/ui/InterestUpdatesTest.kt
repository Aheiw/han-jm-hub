package app.dualdeck.hanjm.ui

import app.dualdeck.hanjm.data.ComicFilters
import app.dualdeck.hanjm.data.ComicSearchPage
import app.dualdeck.hanjm.data.ComicSummary
import app.dualdeck.hanjm.data.HanimeRepository
import app.dualdeck.hanjm.data.RepositoryDebugFixtures
import io.github.jukomu.jmcomic.api.enums.OrderBy
import io.github.jukomu.jmcomic.api.enums.SearchMainTag
import io.github.jukomu.jmcomic.api.enums.TimeOption
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

class InterestUpdatesTest {
    @Test
    fun videoSubscriptionsAndExtraTagsAreSortedAndDeduplicated() = runBlocking {
        val requests = ConcurrentLinkedQueue<String>()
        val repository = videoRepository { request ->
            val url = request.url
            assertEquals("2", url.queryParameter("page"))
            val html = when (url.encodedPath) {
                "/subscriptions" -> {
                    requests += "subscriptions"
                    accountPage(card("11", "2026-10-02") + card("22", "2026-10-03"))
                }
                else -> {
                    assertEquals("/search", url.encodedPath)
                    assertEquals("最新上傳", url.queryParameter("sort"))
                    val tag = checkNotNull(url.queryParameter("tags[]"))
                    requests += tag
                    when (tag) {
                        "A" -> searchPage(card("22", "2026-10-03") + card("33", "2026-10-04"))
                        "B" -> searchPage(card("44", "2026-10-01"))
                        else -> error("Unexpected tag: $tag")
                    }
                }
            }
            response(request, html)
        }

        val result = repository.updates("7", listOf("A", "B"), 2)

        assertNotNull(result)
        assertEquals(listOf("33", "22", "11", "44"), result!!.items.map { it.videoCode })
        assertEquals(6, result.totalPages)
        assertEquals(setOf("subscriptions", "A", "B"), requests.toSet())
        assertEquals(3, requests.size)
    }

    @Test
    fun unavailableVideoInterestsReturnNullForTheDefaultFeedFallback() = runBlocking {
        val calls = AtomicInteger()
        val repository = videoRepository { request ->
            calls.incrementAndGet()
            response(request, "", 503)
        }

        assertNull(repository.updates("7", listOf("A"), 1))
        assertEquals(2, calls.get())
    }

    @Test
    fun videoTagsStillLoadWhenTheSubscriptionRequestFails() = runBlocking {
        val repository = videoRepository { request ->
            if (request.url.encodedPath == "/subscriptions") response(request, "", 503)
            else response(request, searchPage(card("55", "2026-10-05")))
        }

        val result = repository.updates("7", listOf("A"), 1)

        assertEquals(listOf("55"), result!!.items.map { it.videoCode })
    }

    @Test
    fun comicTagsAndAuthorsMergeLatestStreamsWithIndependentSearchFields() = runBlocking {
        val previous = RepositoryDebugFixtures.comicSearch
        val requests = ConcurrentLinkedQueue<Triple<String, Int, ComicFilters>>()
        RepositoryDebugFixtures.comicSearch = { term, page, filters ->
            requests += Triple(term, page, filters)
            val ids = when (term) {
                "A" -> listOf("900", "700")
                "B" -> listOf("850", "700")
                "Artist" -> listOf("950", "500")
                else -> error("Unexpected interest: $term")
            }
            ComicSearchPage(ids.map(::comic), page, if (term == "Artist") 8 else 5)
        }
        try {
            val result = comicUpdates(listOf("A", "B"), listOf("Artist"), 3)

            assertNotNull(result)
            assertEquals(listOf("950", "900", "850", "700", "500"), result!!.items.map { it.id })
            assertEquals(3, result.page)
            assertEquals(8, result.totalPages)
            assertEquals(3, requests.size)
            assertEquals(
                setOf("A" to SearchMainTag.TAG, "B" to SearchMainTag.TAG, "Artist" to SearchMainTag.AUTHOR),
                requests.map { it.first to it.third.field }.toSet()
            )
            requests.forEach { (_, page, filters) ->
                assertEquals(3, page)
                assertEquals(OrderBy.LATEST, filters.order)
                assertEquals(TimeOption.ALL, filters.time)
            }
        } finally {
            RepositoryDebugFixtures.comicSearch = previous
        }
    }

    @Test
    fun failedComicInterestsReturnNullForTheDefaultFeedFallback() = runBlocking {
        val previous = RepositoryDebugFixtures.comicSearch
        val calls = AtomicInteger()
        RepositoryDebugFixtures.comicSearch = { _, _, _ ->
            calls.incrementAndGet()
            error("Synthetic unavailable response")
        }
        try {
            assertNull(comicUpdates(listOf("A"), listOf("Artist"), 1))
            assertEquals(2, calls.get())
        } finally {
            RepositoryDebugFixtures.comicSearch = previous
        }
    }

    @Test
    fun emptyComicInterestsDoNotStartAnySearch() = runBlocking {
        val previous = RepositoryDebugFixtures.comicSearch
        val calls = AtomicInteger()
        RepositoryDebugFixtures.comicSearch = { _, _, _ ->
            calls.incrementAndGet()
            error("Empty interests must not search")
        }
        try {
            assertNull(comicUpdates(emptyList(), emptyList(), 1))
            assertEquals(0, calls.get())
        } finally {
            RepositoryDebugFixtures.comicSearch = previous
        }
    }

    @Test
    fun chineseUploadTimesAndCalendarDatesAreParsed() {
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
        val day = LocalDate.of(2026, 10, 5).atStartOfDay(ZoneId.systemDefault())
            .toInstant().toEpochMilli()
        assertEquals(day, uploadMillis("2026-10-05", now))
        assertEquals(day, uploadMillis("2026/10/05", now))
        assertNull(uploadMillis(null, now))
        assertNull(uploadMillis("", now))
        assertNull(uploadMillis("未知", now))
    }

    private fun videoRepository(reply: (Request) -> Response): HanimeRepository {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("session=synthetic", request.header("Cookie"))
            reply(request)
        }.build()
        return HanimeRepository(client) { "session=synthetic" }
    }

    private fun response(request: Request, html: String, code: Int = 200): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .message(if (code == 200) "OK" else "Unavailable").code(code)
            .body(html.toResponseBody()).build()

    private fun card(id: String, uploaded: String) =
        """<div class="video-item-container horizontal-card" title="Video $id">
            <a class="video-link" href="/watch?v=$id"><img class="main-thumb" src="/$id.png"></a>
            <div class="subtitle"><a>Artist</a><span class="subtitle-time">$uploaded</span></div>
        </div>"""

    private fun accountPage(cards: String) =
        """<a id="user-modal-trigger" href="/user/7"></a>
            <div class="content-padding-new">$cards</div>
            <ul class="pagination"><a href="?page=6">6</a></ul>"""

    private fun searchPage(cards: String) =
        """<div class="content-padding-new">${cards.replace("video-item-container horizontal-card", "horizontal-card")}</div>
            <ul class="pagination"><a href="?page=6">6</a></ul>"""

    private fun comic(id: String) =
        ComicSummary(id, "Comic $id", emptyList(), emptyList(), "https://example.invalid/$id.png")
}
