package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicLibraryStoreTest {
    @Test
    fun addsAndRemovesFavorites() {
        val first = ComicLibraryItem("1", "A", "cover-a")
        val second = ComicLibraryItem("2", "B", "cover-b")

        val (afterAdd, added) = toggleFavoriteItems(emptyList(), first)
        val (afterSecondAdd, secondAdded) = toggleFavoriteItems(afterAdd, second)
        val (afterRemove, remainsFavorite) = toggleFavoriteItems(afterSecondAdd, first)

        assertTrue(added)
        assertTrue(secondAdded)
        assertFalse(remainsFavorite)
        assertEquals(listOf("2"), afterRemove.map { it.albumId })
    }

    @Test
    fun keepsOneMostRecentResumePointPerAlbum() {
        val old = ComicLibraryItem("1", "A", "cover", chapterId = "c1", pageIndex = 2, updatedAt = 1)
        val other = ComicLibraryItem("2", "B", "cover", chapterId = "c2", updatedAt = 2)
        val latest = old.copy(chapterId = "c3", pageIndex = 8, updatedAt = 3)

        val history = upsertReadingHistory(listOf(old, other), latest)

        assertEquals(listOf("1", "2"), history.map { it.albumId })
        assertEquals("c3", history.first().chapterId)
        assertEquals(8, history.first().pageIndex)
    }

    @Test
    fun historyIsNewestFirstAndBounded() {
        val entries = (1..4).map {
            ComicLibraryItem("$it", "Comic $it", "", updatedAt = it.toLong())
        }

        val history = upsertReadingHistory(entries.take(3), entries.last(), maxItems = 2)

        assertEquals(listOf("4", "3"), history.map { it.albumId })
    }

    @Test
    fun newestProgressWinsWhenTimestampsTieOrClockMovesBackward() {
        val previous = ComicLibraryItem("old", "Old", "", chapterId = "c1", updatedAt = 20)
        val tied = ComicLibraryItem("new", "New", "", chapterId = "c2", updatedAt = 20)
        val rolledBack = tied.copy(updatedAt = 10)

        val tiedHistory = upsertReadingHistory(listOf(previous), tied)
        val rolledBackHistory = upsertReadingHistory(listOf(previous), rolledBack)

        assertEquals("new", tiedHistory.first().albumId)
        assertEquals(20L, tiedHistory.first().updatedAt)
        assertEquals("new", rolledBackHistory.first().albumId)
        assertEquals(20L, rolledBackHistory.first().updatedAt)
    }

    @Test
    fun browseHistoryKeepsReturnVisitsAndRefreshesOnlyTheNewestMatchingVisit() {
        val a = ComicLibraryItem("a", "A", "cover-a", chapterId = "chapter", pageIndex = 7)
        val b = ComicLibraryItem("b", "B", "cover-b")
        val first = upsertComicBrowseHistory(emptyList(), a, visitedAt = 1, newEventId = "a-1")
        val afterB = upsertComicBrowseHistory(first, b, visitedAt = 2, newEventId = "b-1")
        val afterReturnToA = upsertComicBrowseHistory(afterB, a, visitedAt = 3, newEventId = "a-2")
        val afterRetry = upsertComicBrowseHistory(afterReturnToA, a, visitedAt = 4, newEventId = "retry")

        assertEquals(listOf("a", "b", "a"), afterRetry.map { it.item.albumId })
        assertEquals(listOf("a-2", "b-1", "a-1"), afterRetry.map { it.eventId })
        assertEquals(4L, afterRetry.first().visitedAt)
        assertEquals("", afterRetry.first().item.chapterId)
        assertEquals(0, afterRetry.first().item.pageIndex)
    }

    @Test
    fun browseHistoryIsBoundedWithoutRemovingExistingEntriesEarly() {
        val entries = (1..MAX_COMIC_BROWSE_HISTORY).map { index ->
            ComicBrowseHistoryEntry(
                eventId = "event-$index",
                item = ComicLibraryItem("album-$index", "Comic $index", ""),
                visitedAt = index.toLong()
            )
        }
        val updated = upsertComicBrowseHistory(
            entries,
            ComicLibraryItem("new", "New", ""),
            visitedAt = MAX_COMIC_BROWSE_HISTORY + 1L,
            newEventId = "new-event"
        )

        assertEquals(MAX_COMIC_BROWSE_HISTORY, updated.size)
        assertEquals("new-event", updated.first().eventId)
        assertEquals("event-${MAX_COMIC_BROWSE_HISTORY - 1}", updated.last().eventId)
    }

    @Test
    fun movingAndCopyingFolderItemsPreservesOtherCopiesAndDeduplicatesTarget() {
        val a = ComicLibraryItem("a", "A", "", chapterId = "chapter", pageIndex = 3)
        val b = ComicLibraryItem("b", "B", "")
        val folders = listOf(
            ComicFavoriteFolder("one", "One", listOf(a, b)),
            ComicFavoriteFolder("two", "Two", listOf(b))
        )
        val copied = transferFavoriteItems(folders, "one", "two", setOf("a", "b"), move = false)
        assertEquals(listOf("a", "b"), copied[0].items.map { it.albumId })
        assertEquals(listOf("b", "a"), copied[1].items.map { it.albumId })
        assertTrue(copied[1].items.all { it.chapterId.isEmpty() && it.pageIndex == 0 })
        val moved = transferFavoriteItems(copied, "one", "two", setOf("a"), move = true)
        assertEquals(listOf("b"), moved[0].items.map { it.albumId })
        assertEquals(listOf("b", "a"), moved[1].items.map { it.albumId })
    }

    @Test
    fun mergeRetainsEveryUniqueFavoriteAndKeepsEmptyFolders() {
        val a = ComicLibraryItem("a", "A", "")
        val b = ComicLibraryItem("b", "B", "")
        val merged = mergeFavoriteFolders(listOf(
            ComicFavoriteFolder("one", "One", listOf(a)),
            ComicFavoriteFolder("two", "Two", listOf(a, b)),
            ComicFavoriteFolder("empty", "Empty")
        ), "empty")
        assertEquals(listOf("one", "two", "empty"), merged.map { it.id })
        assertTrue(merged[0].items.isEmpty())
        assertTrue(merged[1].items.isEmpty())
        assertEquals(listOf("a", "b"), merged[2].items.map { it.albumId })
    }

    @Test(expected = IllegalArgumentException::class)
    fun missingTransferTargetFailsInsteadOfRemovingSourceItems() {
        transferFavoriteItems(
            listOf(ComicFavoriteFolder("one", "One", listOf(ComicLibraryItem("a", "A", "")))),
            "one", "missing", setOf("a"), move = true
        )
    }

    @Test
    fun favoriteListExportKeepsOneLinePerUniqueAlbum() {
        assertEquals("JMa\tTitle with breaks and tabs\nJMb\tB", favoriteListText(listOf(
            ComicLibraryItem("a", "Title\nwith\rbreaks\tand tabs", ""),
            ComicLibraryItem("a", "Duplicate", ""),
            ComicLibraryItem("b", "B", "")
        )))
    }
}
