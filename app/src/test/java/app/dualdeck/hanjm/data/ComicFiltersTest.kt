package app.dualdeck.hanjm.data

import io.github.jukomu.jmcomic.api.enums.*
import org.junit.Assert.assertEquals
import org.junit.Test

class ComicFiltersTest {
    @Test
    fun browsingAndSearchUseSeparateFieldsAndKeepOrderAndTime() {
        val filters = ComicFilters(SearchMainTag.AUTHOR, Category.SHORT, OrderBy.MOST_LIKED, TimeOption.MONTH)
        val browse = filters.request(" ", 0)
        val search = filters.request(" Test ", 3)
        assertEquals(Category.SHORT, browse.category)
        assertEquals(SearchMainTag.SITE_SEARCH, browse.mainTag)
        assertEquals(1, browse.page)
        assertEquals(Category.ALL, search.category)
        assertEquals(SearchMainTag.AUTHOR, search.mainTag)
        assertEquals("Test", search.searchQuery)
        assertEquals(3, search.page)
        for (query in listOf(browse, search)) {
            assertEquals(TimeOption.MONTH, query.timeOption)
            assertEquals(OrderBy.MOST_LIKED, query.orderBy)
        }
    }
}
