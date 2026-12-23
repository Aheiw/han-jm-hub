package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchParseHistoryStoreTest {
    @Test fun resubmittedTextMovesToFrontWithoutDuplicatingThePreviousEntry() {
        val first = BatchParseHistoryItem("first", "JM123456\n789012", 10)
        val other = BatchParseHistoryItem("other", "345678", 20)
        val result = appendBatchParseHistory(listOf(other, first), "  jm123456\n789012  ", 30, "new")
        assertEquals(listOf("new", "other"), result.map { it.id })
        assertEquals("jm123456\n789012", result.first().text)
        assertEquals(30L, result.first().timestamp)
    }

    @Test fun newestSubmissionStaysFirstWhenClockMovesBackwardAndHistoryIsBounded() {
        val existing = (3 downTo 1).map { BatchParseHistoryItem("$it", "12345$it", it * 10L) }
        val result = appendBatchParseHistory(existing, "999999", 1, "new", maxEntries = 2)
        assertEquals(listOf("new", "3"), result.map { it.id })
        assertEquals(30L, result.first().timestamp)
    }

    @Test fun blankOrOversizedInputDoesNotReplaceValidHistory() {
        val existing = listOf(BatchParseHistoryItem("old", "123456", 10))
        assertEquals(existing, appendBatchParseHistory(existing, " \n ", 20, "new"))
        assertEquals(existing, appendBatchParseHistory(existing, "1".repeat(MAX_BATCH_PARSE_TEXT + 1), 20, "new"))
    }

    @Test fun inputWithLineBreaksAndQuotesSurvivesPersistence() {
        val entries = listOf(BatchParseHistoryItem("id", "\"123456\"\nJM789012", 123456789))
        assertEquals(entries, decodeBatchParseHistory(encodeBatchParseHistory(entries)))
    }

    @Test fun corruptStorageAndInvalidRecordsAreIgnored() {
        assertTrue(decodeBatchParseHistory("not-json").isEmpty())
        assertEquals(listOf("valid"), decodeBatchParseHistory(
            """[{},null,{"id":"invalid","text":null},{"id":"valid","text":"123456","timestamp":5}]"""
        ).map { it.id })
    }

    @Test fun encodedAndDecodedHistoryHasAHardCapacityLimit() {
        val entries = (0..MAX_BATCH_PARSE_HISTORY).map {
            BatchParseHistoryItem("id$it", "123456 $it", it.toLong())
        }
        assertEquals(MAX_BATCH_PARSE_HISTORY, decodeBatchParseHistory(encodeBatchParseHistory(entries)).size)
    }
}
