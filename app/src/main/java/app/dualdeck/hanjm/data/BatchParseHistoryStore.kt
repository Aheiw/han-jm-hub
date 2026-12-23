/*
 * Parse-history behavior adapted from JQ-Viewer HistoryStore.java and HistoryPage.vue.
 * MIT, (c) 2026 JUKOMU. Native storage follows Hanjm's existing bounded preferences.
 */
package app.dualdeck.hanjm.data

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal const val MAX_BATCH_PARSE_HISTORY = 100
internal const val MAX_BATCH_PARSE_TEXT = 16000

internal data class BatchParseHistoryItem(
    val id: String,
    val text: String,
    val timestamp: Long
)

internal fun appendBatchParseHistory(
    entries: List<BatchParseHistoryItem>,
    text: String,
    timestamp: Long,
    id: String,
    maxEntries: Int = MAX_BATCH_PARSE_HISTORY
): List<BatchParseHistoryItem> {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed.length > MAX_BATCH_PARSE_TEXT || id.isBlank()) return entries
    val latestTimestamp = entries.maxOfOrNull { it.timestamp } ?: timestamp
    return (listOf(BatchParseHistoryItem(id, trimmed, timestamp.coerceAtLeast(latestTimestamp))) +
        entries.filterNot { it.text.equals(trimmed, ignoreCase = true) })
        .take(maxEntries.coerceAtLeast(0))
}

internal fun encodeBatchParseHistory(entries: List<BatchParseHistoryItem>): String = JSONArray().apply {
    entries.take(MAX_BATCH_PARSE_HISTORY).forEach {
        put(JSONObject().put("id", it.id).put("text", it.text).put("timestamp", it.timestamp))
    }
}.toString()

internal fun decodeBatchParseHistory(raw: String): List<BatchParseHistoryItem> = runCatching {
    val array = JSONArray(raw)
    (0 until array.length()).mapNotNull { index ->
        val row = array.optJSONObject(index) ?: return@mapNotNull null
        val id = (row.opt("id") as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val text = (row.opt("text") as? String)?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= MAX_BATCH_PARSE_TEXT } ?: return@mapNotNull null
        BatchParseHistoryItem(id, text, row.optLong("timestamp"))
    }.distinctBy { it.id }.take(MAX_BATCH_PARSE_HISTORY)
}.getOrDefault(emptyList())

internal class BatchParseHistoryStore(private val preferences: SharedPreferences) {
    fun read(): List<BatchParseHistoryItem> =
        decodeBatchParseHistory(preferences.getString("entries", "[]") ?: "[]")

    fun record(text: String) = synchronized(preferences) {
        write(appendBatchParseHistory(read(), text, System.currentTimeMillis(), UUID.randomUUID().toString()))
    }

    fun remove(id: String) = synchronized(preferences) {
        write(read().filterNot { it.id == id })
    }

    fun clear() = synchronized(preferences) {
        preferences.edit { remove("entries") }
    }

    private fun write(entries: List<BatchParseHistoryItem>) {
        preferences.edit { putString("entries", encodeBatchParseHistory(entries)) }
    }
}
