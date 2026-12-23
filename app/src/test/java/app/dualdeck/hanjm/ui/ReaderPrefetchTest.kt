package app.dualdeck.hanjm.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderPrefetchTest {
    @Test
    fun initialReadingPrefetchesForwardFromRestoredPage() {
        assertEquals(
            listOf(6, 7, 8),
            readerPrefetchPageIndices(
                currentPageIndex = 5,
                pageCount = 12,
                previousPageIndex = null,
                requestedPages = 3
            )
        )
    }

    @Test
    fun scrollingBackPrefetchesEarlierPagesInOrder() {
        assertEquals(
            listOf(4, 3, 2),
            readerPrefetchPageIndices(
                currentPageIndex = 5,
                pageCount = 12,
                previousPageIndex = 7,
                requestedPages = 3
            )
        )
    }

    @Test
    fun prefetchWindowStopsAtChapterBounds() {
        assertEquals(
            listOf(1, 2),
            readerPrefetchPageIndices(
                currentPageIndex = 0,
                pageCount = 3,
                previousPageIndex = null,
                requestedPages = 8
            )
        )
        assertEquals(
            listOf(1, 0),
            readerPrefetchPageIndices(
                currentPageIndex = 2,
                pageCount = 3,
                previousPageIndex = null,
                requestedPages = 6
            )
        )
    }

    @Test
    fun zeroPagesDisablesPrefetch() {
        assertEquals(
            emptyList<Int>(),
            readerPrefetchPageIndices(
                currentPageIndex = 1,
                pageCount = 4,
                previousPageIndex = 0,
                requestedPages = 0
            )
        )
    }

    @Test
    fun emptyChapterHasNoPrefetchIndices() {
        assertEquals(
            emptyList<Int>(),
            readerPrefetchPageIndices(
                currentPageIndex = 0,
                pageCount = 0,
                previousPageIndex = null,
                requestedPages = 2
            )
        )
    }
}
