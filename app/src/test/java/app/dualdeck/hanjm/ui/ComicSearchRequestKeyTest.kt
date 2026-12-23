package app.dualdeck.hanjm.ui

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComicSearchRequestKeyTest {
    @org.junit.Test
    fun batchParsingKeepsFirstOccurrenceAndDropsShortOrOversizeNumbers() {
        org.junit.Assert.assertEquals(listOf("123", "3456", "789"),
            parseAlbumIds("JM123\r\n3456, 123, 45\r789\n" + "1".repeat(33)))
    }

    @Test
    fun submittingTheSameFailedFirstPageCreatesANewRequestKey() {
        val failedRequest = ComicSearchRequestKey(query = "example", page = 1, attempt = 4)
        val retry = comicSearchRequestForSubmission(
            query = " example ",
            currentRequest = failedRequest,
            failedRequest = failedRequest
        )!!

        assertEquals(failedRequest.query, retry.query)
        assertEquals(failedRequest.page, retry.page)
        assertEquals(failedRequest.attempt + 1, retry.attempt)
        assertNotEquals(failedRequest, retry)
    }

    @Test
    fun submittingSameQueryWhileRequestIsInFlightDoesNotRestartIt() {
        val currentRequest = ComicSearchRequestKey(query = "example", page = 1, attempt = 4)

        assertEquals(
            currentRequest,
            comicSearchRequestForSubmission(
                query = "example",
                currentRequest = currentRequest,
                failedRequest = null
            )
        )
    }

    @Test
    fun staleFailureDoesNotRestartTheCurrentRequest() {
        val currentRequest = ComicSearchRequestKey(query = "example", page = 1, attempt = 4)
        val staleFailure = currentRequest.copy(attempt = currentRequest.attempt - 1)

        assertEquals(
            currentRequest,
            comicSearchRequestForSubmission(
                query = "example",
                currentRequest = currentRequest,
                failedRequest = staleFailure
            )
        )
    }

    @Test
    fun newQueryChangesTheKeyWithoutIncrementingAttempt() {
        val currentRequest = ComicSearchRequestKey(query = "old", page = 1, attempt = 4)

        assertEquals(
            ComicSearchRequestKey(query = "new", page = 1, attempt = 4),
            comicSearchRequestForSubmission(
                query = "new",
                currentRequest = currentRequest,
                failedRequest = currentRequest
            )
        )
    }

    @Test
    fun submittingAfterPageFailureReturnsToFirstPageWithoutRetryIncrement() {
        val currentRequest = ComicSearchRequestKey(query = "example", page = 2, attempt = 4)

        assertEquals(
            ComicSearchRequestKey(query = "example", page = 1, attempt = 4),
            comicSearchRequestForSubmission(
                query = "example",
                currentRequest = currentRequest,
                failedRequest = currentRequest
            )
        )
    }

    @Test
    fun blankSubmissionDoesNotCreateARequest() {
        val currentRequest = ComicSearchRequestKey(query = "example", page = 1, attempt = 4)

        assertNull(
            comicSearchRequestForSubmission(
                query = "  ",
                currentRequest = currentRequest,
                failedRequest = currentRequest
            )
        )
    }
}
