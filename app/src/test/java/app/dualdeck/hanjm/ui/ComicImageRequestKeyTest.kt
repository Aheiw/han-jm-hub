package app.dualdeck.hanjm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ComicImageRequestKeyTest {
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
}
