package app.dualdeck.hanjm.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class JmFeedRequestTest {
    @Test
    fun blankQueryUsesLatestInsteadOfSubmittingAnEmptySearch() = runBlocking {
        var latestPage = 0
        var searched = false

        val result = comicFeedPage(
            query = "  ",
            page = 2,
            search = { _, _ ->
                searched = true
                error("empty query must use latest")
            },
            latest = { page ->
                latestPage = page
                ComicSearchPage(emptyList(), page, 3)
            }
        )

        assertEquals(2, latestPage)
        assertEquals(false, searched)
        assertEquals(3, result.totalPages)
    }

    @Test
    fun nonBlankQueryUsesTrimmedSearch() = runBlocking {
        var searchedQuery: String? = null
        var latestRequested = false

        comicFeedPage(
            query = "  moon light ",
            page = 1,
            search = { query, _ ->
                searchedQuery = query
                ComicSearchPage(emptyList(), 1, 1)
            },
            latest = {
                latestRequested = true
                error("search query must not use latest")
            }
        )

        assertEquals("moon light", searchedQuery)
        assertEquals(false, latestRequested)
    }
}
