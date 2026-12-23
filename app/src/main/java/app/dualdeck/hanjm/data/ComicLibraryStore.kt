package app.dualdeck.hanjm.data

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

data class ComicLibraryItem(
    val albumId: String,
    val title: String,
    val coverUrl: String,
    val chapterId: String = "",
    val chapterTitle: String = "",
    val pageIndex: Int = 0,
    val updatedAt: Long = 0L
)

internal fun toggleFavoriteItems(
    favorites: List<ComicLibraryItem>,
    item: ComicLibraryItem
): Pair<List<ComicLibraryItem>, Boolean> {
    if (favorites.any { it.albumId == item.albumId }) {
        return favorites.filterNot { it.albumId == item.albumId } to false
    }
    return (favorites + item.copy(chapterId = "", chapterTitle = "", pageIndex = 0)) to true
}

internal fun upsertReadingHistory(
    history: List<ComicLibraryItem>,
    progress: ComicLibraryItem,
    maxItems: Int = 50
): List<ComicLibraryItem> {
    val latestRecordedAt = history.maxOfOrNull { it.updatedAt } ?: progress.updatedAt
    val newestProgress = progress.copy(updatedAt = progress.updatedAt.coerceAtLeast(latestRecordedAt))
    return (listOf(newestProgress) + history.filterNot { it.albumId == progress.albumId })
        .sortedByDescending { it.updatedAt }
        .take(maxItems)
}

class ComicLibraryStore(private val preferences: SharedPreferences) {
    fun addFavorites(items: List<ComicLibraryItem>) {
        writeItems(KEY_FAVORITES, (favorites() + items).distinctBy { it.albumId })
    }

    fun favorites(): List<ComicLibraryItem> = readItems(KEY_FAVORITES)

    fun history(): List<ComicLibraryItem> = readItems(KEY_HISTORY)

    fun isFavorite(albumId: String): Boolean =
        favorites().any { it.albumId == albumId }

    fun toggleFavorite(item: ComicLibraryItem): Boolean {
        val (updated, isFavorite) = toggleFavoriteItems(favorites(), item)
        writeItems(KEY_FAVORITES, updated)
        return isFavorite
    }

    fun recordProgress(item: ComicLibraryItem) {
        if (item.albumId.isBlank() || item.chapterId.isBlank()) return
        val progress = item.copy(
            pageIndex = item.pageIndex.coerceAtLeast(0),
            updatedAt = System.currentTimeMillis()
        )
        writeItems(KEY_HISTORY, upsertReadingHistory(history(), progress))
    }

    fun removeHistory(albumId: String) {
        writeItems(KEY_HISTORY, history().filterNot { it.albumId == albumId })
    }

    private fun readItems(key: String): List<ComicLibraryItem> {
        val raw = preferences.getString(key, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.toLibraryItem()
            }
        }.getOrDefault(emptyList())
    }

    private fun writeItems(key: String, items: List<ComicLibraryItem>) {
        val array = JSONArray().apply {
            items.forEach { put(it.toJson()) }
        }
        preferences.edit { putString(key, array.toString()) }
    }

    private fun ComicLibraryItem.toJson(): JSONObject = JSONObject().apply {
        put("albumId", albumId)
        put("title", title)
        put("coverUrl", coverUrl)
        put("chapterId", chapterId)
        put("chapterTitle", chapterTitle)
        put("pageIndex", pageIndex)
        put("updatedAt", updatedAt)
    }

    private fun JSONObject.toLibraryItem(): ComicLibraryItem? {
        val id = optString("albumId").takeIf { it.isNotBlank() } ?: return null
        return ComicLibraryItem(
            albumId = id,
            title = optString("title"),
            coverUrl = optString("coverUrl"),
            chapterId = optString("chapterId"),
            chapterTitle = optString("chapterTitle"),
            pageIndex = optInt("pageIndex").coerceAtLeast(0),
            updatedAt = optLong("updatedAt")
        )
    }

    private companion object {
        const val KEY_FAVORITES = "comic_favorites"
        const val KEY_HISTORY = "comic_reading_history"
    }
}
