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
}
