package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComicChapterNavigationTest {
    private val chapters = listOf(
        ChapterSummary("c3", "第三章", 3),
        ChapterSummary("c1", "第一章", 1),
        ChapterSummary("c2", "第二章", 2)
    )

    @Test
    fun navigatesByChapterOrderAndStopsAtBoundaries() {
        assertNull(adjacentChapter(chapters, "c1", -1))
        assertEquals("c2", adjacentChapter(chapters, "c1", 1)?.id)
        assertEquals("c2", adjacentChapter(chapters, "c3", -1)?.id)
        assertNull(adjacentChapter(chapters, "c3", 1))
    }

    @Test
    fun returnsNullForUnknownChapterOrInvalidOffset() {
        assertNull(adjacentChapter(chapters, "missing", 1))
        assertNull(adjacentChapter(chapters, "c1", 0))
    }
}
