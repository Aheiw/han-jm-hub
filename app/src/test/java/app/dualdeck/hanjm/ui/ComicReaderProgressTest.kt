package app.dualdeck.hanjm.ui

import app.dualdeck.hanjm.data.ComicLibraryItem
import app.dualdeck.hanjm.data.upsertReadingHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicReaderProgressTest {
    @Test
    fun staleOldChapterDisposeCannotReplaceNewChapterResumePoint() {
        val oldProgress = ComicLibraryItem(
            albumId = "album",
            title = "Comic",
            coverUrl = "",
            chapterId = "old",
            pageIndex = 8,
            updatedAt = 1
        )
        val newProgress = oldProgress.copy(chapterId = "new", pageIndex = 0, updatedAt = 2)
        val historyAfterChapterChange = upsertReadingHistory(listOf(oldProgress), newProgress)
        val staleDisposeAccepted = shouldPersistReaderProgress(
            progress = oldProgress,
            activeAlbumId = "album",
            activeChapterId = "new",
            imagesOwner = ReaderImagesOwner("album", "old"),
            imageCount = 12
        )
        val historyAfterDispose = if (staleDisposeAccepted) {
            upsertReadingHistory(historyAfterChapterChange, oldProgress)
        } else {
            historyAfterChapterChange
        }

        assertFalse(staleDisposeAccepted)
        assertEquals(newProgress, historyAfterDispose.single())
    }

    @Test
    fun newChapterProgressIsNotSavedWithOldImagesOrWhileImageLoadFailed() {
        val newProgress = ComicLibraryItem(
            albumId = "album",
            title = "Comic",
            coverUrl = "",
            chapterId = "new",
            pageIndex = 0
        )

        assertFalse(
            shouldPersistReaderProgress(
                progress = newProgress,
                activeAlbumId = "album",
                activeChapterId = "new",
                imagesOwner = ReaderImagesOwner("album", "old"),
                imageCount = 12
            )
        )
        assertFalse(
            shouldPersistReaderProgress(
                progress = newProgress,
                activeAlbumId = "album",
                activeChapterId = "new",
                imagesOwner = null,
                imageCount = 0
            )
        )
        assertTrue(
            shouldPersistReaderProgress(
                progress = newProgress,
                activeAlbumId = "album",
                activeChapterId = "new",
                imagesOwner = ReaderImagesOwner("album", "new"),
                imageCount = 5
            )
        )
    }

    @Test
    fun resumePageIndexUsesSavedProgressOnlyForMatchingAlbumAndChapter() {
        val history = listOf(
            ComicLibraryItem(
                albumId = "album",
                title = "Comic",
                coverUrl = "",
                chapterId = "chapter",
                pageIndex = 7
            )
        )

        assertEquals(7, readerResumePageIndex(history, "album", "chapter", fallback = 0))
        assertEquals(2, readerResumePageIndex(history, "other-album", "chapter", fallback = 2))
        assertEquals(3, readerResumePageIndex(history, "album", "other-chapter", fallback = 3))
    }

    @Test
    fun savedScrollCheckpointIsUsedAfterReaderRecreation() {
        val savedProgress = ComicLibraryItem(
            albumId = "album",
            title = "Comic",
            coverUrl = "",
            chapterId = "chapter",
            pageIndex = 11
        )
        val historyAfterScroll = upsertReadingHistory(emptyList(), savedProgress)

        assertEquals(
            11,
            readerResumePageIndex(historyAfterScroll, "album", "chapter", fallback = 0)
        )
    }

    @Test
    fun disposeCheckpointIsSkippedUntilRestorationCompletes() {
        assertEquals(
            null,
            readerDisposePageIndex(
                isRestored = false,
                firstVisibleItemIndex = 9,
                imageCount = 3
            )
        )
    }

    @Test
    fun disposeCheckpointIsClampedToTheCurrentChapter() {
        assertEquals(
            2,
            readerDisposePageIndex(
                isRestored = true,
                firstVisibleItemIndex = 9,
                imageCount = 3
            )
        )
        assertEquals(
            null,
            readerDisposePageIndex(
                isRestored = true,
                firstVisibleItemIndex = 0,
                imageCount = 0
            )
        )
    }

    @Test
    fun readerBackRouteReturnsToTheOriginatingSurface() {
        assertEquals("library", readerBackRoute(returnToLibrary = true))
        assertEquals("detail", readerBackRoute(returnToLibrary = false))
    }

    @Test
    fun albumRequestIsSkippedWhenTheRequestedAlbumIsCached() {
        assertFalse(shouldLoadComicAlbum("album", "album"))
        assertTrue(shouldLoadComicAlbum("album", "another-album"))
        assertTrue(shouldLoadComicAlbum(null, "album"))
    }

    @Test
    fun chapterRequestIsSkippedOnlyForTheMatchingCachedOwner() {
        val owner = ReaderImagesOwner("album", "chapter")

        assertFalse(shouldLoadReaderImages(owner, "album", "chapter"))
        assertTrue(shouldLoadReaderImages(owner, "album", "another-chapter"))
        assertTrue(shouldLoadReaderImages(owner, "another-album", "chapter"))
        assertTrue(shouldLoadReaderImages(null, "album", "chapter"))
    }
}
