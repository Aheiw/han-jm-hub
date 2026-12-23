package app.dualdeck.hanjm.ui

import io.github.jukomu.jmcomic.api.model.JmImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicImageRequestKeyTest {
    @Test
    fun readerImageLoadsOnlyWhenVisibleAndMissingAResult() {
        assertTrue(shouldStartReaderImageLoad(isVisible = true, hasResult = false))
        assertFalse(shouldStartReaderImageLoad(isVisible = false, hasResult = false))
        assertFalse(shouldStartReaderImageLoad(isVisible = true, hasResult = true))
        assertFalse(shouldStartReaderImageLoad(isVisible = false, hasResult = true))
    }

    @Test
    fun retryPreservesImageIdentityAndStartsANewAttempt() {
        val failedAttempt = ComicImageRequestKey(
            photoId = "photo-1",
            filename = "page.jpg",
            requestedWidth = 1080,
            attempt = 0
        )
        val retry = failedAttempt.copy(attempt = failedAttempt.attempt + 1)

        assertEquals(failedAttempt.photoId, retry.photoId)
        assertEquals(failedAttempt.filename, retry.filename)
        assertNotEquals(failedAttempt, retry)
    }

    @Test
    fun fromPreservesFullJmImageIdentity() {
        val image = JmImage(
            "photo-1",
            "scramble-a",
            "page.jpg",
            "https://img.example/page.jpg",
            "token=a",
            3
        )

        val key = ComicImageRequestKey.from(image, requestedWidth = 1080, attempt = 2)

        assertEquals("photo-1", key.photoId)
        assertEquals("scramble-a", key.scrambleId)
        assertEquals("page.jpg", key.filename)
        assertEquals("https://img.example/page.jpg", key.url)
        assertEquals("token=a", key.queryParams)
        assertEquals(3, key.sortOrder)
        assertEquals(1080, key.requestedWidth)
        assertEquals(2, key.attempt)
    }

    @Test
    fun fromDiffersWhenWireIdentityChanges() {
        val first = ComicImageRequestKey.from(
            JmImage("photo-1", "scramble-a", "page.jpg", "https://img.example/a.jpg", "token=a", 1),
            requestedWidth = 1080,
            attempt = 0
        )
        val second = ComicImageRequestKey.from(
            JmImage("photo-1", "scramble-a", "page.jpg", "https://img.example/b.jpg", "token=a", 1),
            requestedWidth = 1080,
            attempt = 0
        )

        assertNotEquals(first, second)
    }
}
