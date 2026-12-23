package app.dualdeck.hanjm.data

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ComicLibraryItem(
    val albumId: String,
    val title: String,
    val coverUrl: String,
    val chapterId: String = "",
    val chapterTitle: String = "",
    val pageIndex: Int = 0,
    val updatedAt: Long = 0L
)

data class ComicBrowseHistoryEntry(
    val eventId: String,
    val item: ComicLibraryItem,
    val visitedAt: Long
)

data class ComicFavoriteFolder(
    val id: String,
    val name: String,
    val items: List<ComicLibraryItem> = emptyList()
)

internal const val DEFAULT_COMIC_FOLDER = "default"
internal const val MAX_COMIC_BROWSE_HISTORY = 500

internal fun normalizedFavoriteItems(items: List<ComicLibraryItem>): List<ComicLibraryItem> =
    items.filter { it.albumId.isNotBlank() }.distinctBy { it.albumId }.map {
        it.copy(chapterId = "", chapterTitle = "", pageIndex = 0)
    }

// Adapted from JQ-Viewer's local favorite copy/move/merge behavior.
internal fun transferFavoriteItems(
    folders: List<ComicFavoriteFolder>,
    sourceId: String,
    targetId: String,
    albumIds: Set<String>,
    move: Boolean
): List<ComicFavoriteFolder> {
    require(sourceId != targetId) { "请选择其他收藏夹" }
    val source = requireNotNull(folders.find { it.id == sourceId }) { "收藏夹不存在" }
    require(folders.any { it.id == targetId }) { "收藏夹不存在" }
    val transferred = source.items.filter { it.albumId in albumIds }
    return folders.map { folder ->
        when {
            folder.id == targetId -> folder.copy(items = normalizedFavoriteItems(folder.items + transferred))
            move && folder.id == sourceId -> folder.copy(items = folder.items.filterNot { it.albumId in albumIds })
            else -> folder
        }
    }
}

internal fun mergeFavoriteFolders(
    folders: List<ComicFavoriteFolder>,
    targetId: String
): List<ComicFavoriteFolder> {
    require(folders.any { it.id == targetId }) { "收藏夹不存在" }
    val all = normalizedFavoriteItems(folders.flatMap { it.items })
    return folders.map { it.copy(items = if (it.id == targetId) all else emptyList()) }
}

internal fun favoriteListText(items: List<ComicLibraryItem>): String =
    normalizedFavoriteItems(items).joinToString("\n") {
        "JM${it.albumId}\t${it.title.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')}"
    }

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

internal fun upsertComicBrowseHistory(
    history: List<ComicBrowseHistoryEntry>,
    item: ComicLibraryItem,
    visitedAt: Long,
    maxItems: Int = MAX_COMIC_BROWSE_HISTORY,
    newEventId: String = UUID.randomUUID().toString()
): List<ComicBrowseHistoryEntry> {
    if (item.albumId.isBlank() || maxItems <= 0) return history.take(maxItems.coerceAtLeast(0))
    val timestamp = maxOf(visitedAt, history.maxOfOrNull { it.visitedAt } ?: visitedAt)
    val browsedItem = item.copy(
        chapterId = "",
        chapterTitle = "",
        pageIndex = 0,
        updatedAt = timestamp
    )
    val previous = history.firstOrNull()
    val entry = if (previous?.item?.albumId == item.albumId) {
        previous.copy(item = browsedItem, visitedAt = timestamp)
    } else {
        ComicBrowseHistoryEntry(newEventId, browsedItem, timestamp)
    }
    val remaining = if (previous?.item?.albumId == item.albumId) history.drop(1) else history
    return (listOf(entry) + remaining).take(maxItems)
}

internal const val MAX_SAVED_CHAPTER_PROGRESS = 500

internal fun upsertChapterProgress(
    chapters: List<ComicLibraryItem>,
    progress: ComicLibraryItem,
    maxItems: Int = MAX_SAVED_CHAPTER_PROGRESS
): List<ComicLibraryItem> {
    val latestRecordedAt = chapters.maxOfOrNull { it.updatedAt } ?: progress.updatedAt
    val newestProgress = progress.copy(
        pageIndex = progress.pageIndex.coerceAtLeast(0),
        updatedAt = progress.updatedAt.coerceAtLeast(latestRecordedAt)
    )
    return (listOf(newestProgress) + chapters.filterNot {
        it.albumId == progress.albumId && it.chapterId == progress.chapterId
    })
        .sortedByDescending { it.updatedAt }
        .take(maxItems.coerceAtLeast(0))
}

class ComicLibraryStore(private val preferences: SharedPreferences) {
    fun addFavorites(items: List<ComicLibraryItem>) = addFavorites(DEFAULT_COMIC_FOLDER, items)

    fun addFavorites(folderId: String, items: List<ComicLibraryItem>) {
        synchronized(preferences) {
            val folders = folders()
            require(folders.any { it.id == folderId }) { "收藏夹不存在" }
            writeFolders(folders.map {
                if (it.id == folderId) it.copy(items = normalizedFavoriteItems(it.items + items)) else it
            })
        }
    }

    fun favorites(): List<ComicLibraryItem> = readItems(KEY_FAVORITES)

    fun folders(): List<ComicFavoriteFolder> {
        val raw = preferences.getString(KEY_FOLDERS, null)
        if (raw == null) return listOf(ComicFavoriteFolder(DEFAULT_COMIC_FOLDER, "默认收藏夹", favorites()))
        return runCatching {
            val data = JSONArray(raw)
            val rows = (0 until data.length()).mapNotNull { index ->
                val row = data.optJSONObject(index) ?: return@mapNotNull null
                val id = row.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ComicFavoriteFolder(id, row.optString("name"), decodeItems(row.optJSONArray("items") ?: JSONArray()))
            }.distinctBy { it.id }
            if (rows.any { it.id == DEFAULT_COMIC_FOLDER }) rows
            else listOf(ComicFavoriteFolder(DEFAULT_COMIC_FOLDER, "默认收藏夹")) + rows
        }.getOrElse { listOf(ComicFavoriteFolder(DEFAULT_COMIC_FOLDER, "默认收藏夹", favorites())) }
    }

    fun createFolder(name: String, copyFrom: String? = null): String = synchronized(preferences) {
        val trimmed = validFolderName(name)
        val folders = folders()
        val items = copyFrom?.let { source ->
            requireNotNull(folders.find { it.id == source }) { "收藏夹不存在" }.items
        }.orEmpty()
        val id = UUID.randomUUID().toString()
        writeFolders(folders + ComicFavoriteFolder(id, trimmed, items))
        id
    }

    fun renameFolder(folderId: String, name: String) = synchronized(preferences) {
        val trimmed = validFolderName(name)
        val folders = folders()
        require(folders.any { it.id == folderId }) { "收藏夹不存在" }
        writeFolders(folders.map { if (it.id == folderId) it.copy(name = trimmed) else it })
    }

    fun deleteFolder(folderId: String) = synchronized(preferences) {
        require(folderId != DEFAULT_COMIC_FOLDER) { "默认收藏夹不能删除" }
        writeFolders(folders().filterNot { it.id == folderId })
    }

    fun removeFavorites(folderId: String, albumIds: Set<String>) = synchronized(preferences) {
        writeFolders(folders().map {
            if (it.id == folderId) it.copy(items = it.items.filterNot { item -> item.albumId in albumIds }) else it
        })
    }

    fun transferFavorites(sourceId: String, targetId: String, albumIds: Set<String>, move: Boolean) =
        synchronized(preferences) {
            writeFolders(transferFavoriteItems(folders(), sourceId, targetId, albumIds, move))
        }

    fun mergeFavorites(targetId: String) = synchronized(preferences) {
        writeFolders(mergeFavoriteFolders(folders(), targetId))
    }

    fun history(): List<ComicLibraryItem> = readItems(KEY_HISTORY)

    fun browseHistory(): List<ComicBrowseHistoryEntry> = readBrowseHistory()

    fun chapterProgress(albumId: String, chapterId: String): ComicLibraryItem? {
        if (albumId.isBlank() || chapterId.isBlank()) return null
        return readItems(KEY_CHAPTER_PROGRESS).firstOrNull {
            it.albumId == albumId && it.chapterId == chapterId
        } ?: history().firstOrNull {
            it.albumId == albumId && it.chapterId == chapterId
        }
    }

    fun isFavorite(albumId: String): Boolean =
        favorites().any { it.albumId == albumId }

    fun toggleFavorite(item: ComicLibraryItem): Boolean = synchronized(preferences) {
        if (isFavorite(item.albumId)) {
            writeFolders(folders().map { folder ->
                folder.copy(items = folder.items.filterNot { it.albumId == item.albumId })
            })
            false
        } else {
            addFavorites(listOf(item))
            true
        }
    }

    fun recordProgress(item: ComicLibraryItem) {
        if (item.albumId.isBlank() || item.chapterId.isBlank()) return
        synchronized(preferences) {
            val progress = item.copy(
                pageIndex = item.pageIndex.coerceAtLeast(0),
                updatedAt = System.currentTimeMillis()
            )
            preferences.edit {
                putString(KEY_HISTORY, encodeItems(upsertReadingHistory(history(), progress)))
                putString(
                    KEY_CHAPTER_PROGRESS,
                    encodeItems(upsertChapterProgress(readItems(KEY_CHAPTER_PROGRESS), progress))
                )
            }
        }
    }

    fun recordBrowse(item: ComicLibraryItem) {
        if (item.albumId.isBlank()) return
        synchronized(preferences) {
            preferences.edit {
                putString(
                    KEY_BROWSE_HISTORY,
                    encodeBrowseHistory(
                        upsertComicBrowseHistory(
                            browseHistory(),
                            item,
                            System.currentTimeMillis()
                        )
                    )
                )
            }
        }
    }

    fun removeHistory(albumId: String) = removeHistory(setOf(albumId))

    fun removeHistory(albumIds: Set<String>) {
        synchronized(preferences) {
            preferences.edit {
                putString(KEY_HISTORY, encodeItems(history().filterNot { it.albumId in albumIds }))
            }
        }
    }

    fun clearHistory() = synchronized(preferences) {
        preferences.edit { remove(KEY_HISTORY) }
    }

    fun removeBrowseHistory(eventIds: Set<String>) = synchronized(preferences) {
        if (eventIds.isEmpty()) return@synchronized
        preferences.edit {
            putString(
                KEY_BROWSE_HISTORY,
                encodeBrowseHistory(browseHistory().filterNot { it.eventId in eventIds })
            )
        }
    }

    fun clearBrowseHistory() = synchronized(preferences) {
        preferences.edit { remove(KEY_BROWSE_HISTORY) }
    }

    private fun readItems(key: String): List<ComicLibraryItem> {
        val raw = preferences.getString(key, null) ?: return emptyList()
        return runCatching { decodeItems(JSONArray(raw)) }.getOrDefault(emptyList())
    }

    private fun readBrowseHistory(): List<ComicBrowseHistoryEntry> {
        val raw = preferences.getString(KEY_BROWSE_HISTORY, null) ?: return emptyList()
        return runCatching {
            val data = JSONArray(raw)
            (0 until data.length()).mapNotNull { index ->
                val row = data.optJSONObject(index) ?: return@mapNotNull null
                val eventId = row.optString("eventId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val item = row.toBrowseHistoryItem() ?: return@mapNotNull null
                ComicBrowseHistoryEntry(eventId, item, row.optLong("visitedAt"))
            }.distinctBy { it.eventId }
                .take(MAX_COMIC_BROWSE_HISTORY)
        }.getOrDefault(emptyList())
    }

    private fun validFolderName(name: String): String =
        name.trim().also { require(it.isNotEmpty() && it.length <= 80) { "收藏夹名称需为 1 至 80 个字" } }

    private fun writeFolders(folders: List<ComicFavoriteFolder>) {
        val normalized = folders.map { it.copy(items = normalizedFavoriteItems(it.items)) }
        preferences.edit {
            putString(KEY_FOLDERS, JSONArray().apply {
                normalized.forEach { folder ->
                    put(JSONObject().put("id", folder.id).put("name", folder.name)
                        .put("items", JSONArray(encodeItems(folder.items))))
                }
            }.toString())
            putString(KEY_FAVORITES, encodeItems(normalizedFavoriteItems(normalized.flatMap { it.items })))
        }
    }

    private fun decodeItems(array: JSONArray): List<ComicLibraryItem> =
        (0 until array.length()).mapNotNull { array.optJSONObject(it)?.toLibraryItem() }

    private fun encodeItems(items: List<ComicLibraryItem>): String = JSONArray().apply {
        items.forEach { put(it.toJson()) }
    }.toString()

    private fun encodeBrowseHistory(entries: List<ComicBrowseHistoryEntry>): String = JSONArray().apply {
        entries.take(MAX_COMIC_BROWSE_HISTORY).forEach { entry ->
            put(JSONObject().apply {
                put("eventId", entry.eventId)
                put("albumId", entry.item.albumId)
                put("title", entry.item.title)
                put("coverUrl", entry.item.coverUrl)
                put("visitedAt", entry.visitedAt)
            })
        }
    }.toString()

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

    private fun JSONObject.toBrowseHistoryItem(): ComicLibraryItem? {
        val id = optString("albumId").takeIf { it.isNotBlank() } ?: return null
        val visitedAt = optLong("visitedAt")
        return ComicLibraryItem(
            albumId = id,
            title = optString("title"),
            coverUrl = optString("coverUrl"),
            updatedAt = visitedAt
        )
    }

    private companion object {
        const val KEY_FAVORITES = "comic_favorites"
        const val KEY_FOLDERS = "comic_favorite_folders"
        const val KEY_HISTORY = "comic_reading_history"
        const val KEY_CHAPTER_PROGRESS = "comic_chapter_progress"
        const val KEY_BROWSE_HISTORY = "comic_browse_history"
    }
}
