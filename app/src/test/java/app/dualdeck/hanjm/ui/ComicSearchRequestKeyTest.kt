package app.dualdeck.hanjm.ui

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ComicSearchRequestKeyTest {
    @Test
    fun retryChangesKeyWithoutChangingSearchQueryOrPage() {
        val failedAttempt = ComicSearchRequestKey(query = "example", page = 2, attempt = 0)
        val retry = failedAttempt.copy(attempt = failedAttempt.attempt + 1)

        assertEquals(failedAttempt.query, retry.query)
        assertEquals(failedAttempt.page, retry.page)
        assertNotEquals(failedAttempt, retry)
    }
}
