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
}
