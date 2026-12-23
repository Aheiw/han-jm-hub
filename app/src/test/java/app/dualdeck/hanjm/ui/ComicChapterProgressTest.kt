package app.dualdeck.hanjm.ui

import app.dualdeck.hanjm.data.ComicLibraryItem
import app.dualdeck.hanjm.data.MAX_SAVED_CHAPTER_PROGRESS
import app.dualdeck.hanjm.data.upsertChapterProgress
import app.dualdeck.hanjm.data.upsertReadingHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicChapterProgressTest {
    @Test
    fun visitingAnotherChapterDoesNotDiscardTheFirstChapterPosition() {
        val first = progress("album", "A", 8, 1)
        val second = progress("album", "B", 3, 2)
        val chapters = upsertChapterProgress(upsertChapterProgress(emptyList(), first), second)

        assertEquals(8, readerResumePageIndex(chapters, "album", "A", fallback = 0))
        assertEquals(3, readerResumePageIndex(chapters, "album", "B", fallback = 0))

        val revisitedFirst = first.copy(pageIndex = 12, updatedAt = 3)
        val afterReturn = upsertChapterProgress(chapters, revisitedFirst)
        assertEquals(12, readerResumePageIndex(afterReturn, "album", "A", fallback = 0))
        assertEquals(3, readerResumePageIndex(afterReturn, "album", "B", fallback = 0))
        assertEquals(2, afterReturn.size)
    }

    @Test
    fun chapterIdentityIncludesTheAlbum() {
        val chapters = upsertChapterProgress(
            listOf(progress("first", "same-id", 7, 1)),
            progress("second", "same-id", 2, 2)
        )

        assertEquals(7, readerResumePageIndex(chapters, "first", "same-id", fallback = 0))
        assertEquals(2, readerResumePageIndex(chapters, "second", "same-id", fallback = 0))
        assertEquals(0, readerResumePageIndex(chapters, "missing", "same-id", fallback = 0))
    }

    @Test
    fun recentlyReadListStillContainsOnlyOneEntryForEachAlbum() {
        val first = progress("album", "A", 8, 1)
        val second = progress("album", "B", 3, 2)
        var recent = upsertReadingHistory(emptyList(), first)
        var chapters = upsertChapterProgress(emptyList(), first)
        recent = upsertReadingHistory(recent, second)
        chapters = upsertChapterProgress(chapters, second)

        assertEquals(listOf(second), recent)
        assertEquals(2, chapters.size)

        val revisited = first.copy(pageIndex = 10, updatedAt = 3)
        recent = upsertReadingHistory(recent, revisited)
        chapters = upsertChapterProgress(chapters, revisited)
        assertEquals(listOf(revisited), recent)
        assertEquals(3, readerResumePageIndex(chapters, "album", "B", fallback = 0))
    }

    @Test
    fun staleOldChapterDisposeCannotReplaceEitherUpdatedProgressTable() {
        val old = progress("album", "A", 8, 1)
        val current = progress("album", "B", 4, 2)
        var recent = upsertReadingHistory(listOf(old), current)
        var chapters = upsertChapterProgress(listOf(old), current)
        val stale = old.copy(pageIndex = 0, updatedAt = 3)
        val accepted = shouldPersistReaderProgress(
            progress = stale,
            activeAlbumId = "album",
            activeChapterId = "B",
            imagesOwner = ReaderImagesOwner("album", "B"),
            imageCount = 12
        )
        if (accepted) {
            recent = upsertReadingHistory(recent, stale)
            chapters = upsertChapterProgress(chapters, stale)
        }

        assertFalse(accepted)
        assertEquals(listOf(current), recent)
        assertEquals(8, readerResumePageIndex(chapters, "album", "A", fallback = 0))
        assertEquals(4, readerResumePageIndex(chapters, "album", "B", fallback = 0))
    }

    @Test
    fun chapterProgressIsBoundedAndRecentlyUsedChapterSurvivesEviction() {
        var chapters = listOf(
            progress("album", "A", 1, 1),
            progress("album", "B", 2, 2),
            progress("album", "C", 3, 3)
        )
        chapters = upsertChapterProgress(chapters, progress("album", "A", 9, 4), maxItems = 3)
        chapters = upsertChapterProgress(chapters, progress("album", "D", 4, 5), maxItems = 3)

        assertEquals(listOf("D", "A", "C"), chapters.map { it.chapterId })
        assertEquals(9, readerResumePageIndex(chapters, "album", "A", fallback = 0))
        assertEquals(0, readerResumePageIndex(chapters, "album", "B", fallback = 0))
    }

    @Test
    fun defaultChapterLimitDoesNotAllowUnboundedGrowth() {
        var chapters = emptyList<ComicLibraryItem>()
        repeat(MAX_SAVED_CHAPTER_PROGRESS + 25) { index ->
            chapters = upsertChapterProgress(
                chapters,
                progress("album", "$index", index, index.toLong())
            )
        }

        assertEquals(MAX_SAVED_CHAPTER_PROGRESS, chapters.size)
        assertEquals("${MAX_SAVED_CHAPTER_PROGRESS + 24}", chapters.first().chapterId)
        assertTrue(chapters.none { it.chapterId == "0" })
    }

    @Test
    fun tiedOrRolledBackClockKeepsTheLatestChapterFirst() {
        val existing = progress("album", "A", 7, 20)
        val latest = progress("album", "B", 4, 10)
        val chapters = upsertChapterProgress(listOf(existing), latest)

        assertEquals("B", chapters.first().chapterId)
        assertEquals(20L, chapters.first().updatedAt)
        assertEquals(7, readerResumePageIndex(chapters, "album", "A", fallback = 0))
    }

    @Test
    fun chapterPageCannotBeNegativeAndZeroCapacityRetainsNothing() {
        val negativePage = progress("album", "A", -5, 1)
        assertEquals(0, upsertChapterProgress(emptyList(), negativePage).single().pageIndex)
        assertTrue(upsertChapterProgress(emptyList(), negativePage, maxItems = 0).isEmpty())
    }

    private fun progress(album: String, chapter: String, page: Int, time: Long) =
        ComicLibraryItem(album, "Comic", "", chapter, "Chapter $chapter", page, time)
}
