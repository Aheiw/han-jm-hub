package app.dualdeck.hanjm.data

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal const val HANIME_DOWNLOAD_SETTINGS_PREFS = "hanime_download_settings"

internal val HANIME_DOWNLOAD_SPEED_LIMITS = longArrayOf(
    0L, 128L * 1024, 256L * 1024, 512L * 1024,
    1024L * 1024, 2048L * 1024, 4096L * 1024,
    8192L * 1024, 10240L * 1024
)

internal data class HanimeDownloadSettings(
    val maxParallelVideos: Int = 2,
    val speedLimitIndex: Int = 0,
    val autoGroupBySeries: Boolean = true,
    val collapseNewGroups: Boolean = false
) {
    val maxBytesPerSecond: Long
        get() = HANIME_DOWNLOAD_SPEED_LIMITS[
            speedLimitIndex.coerceIn(HANIME_DOWNLOAD_SPEED_LIMITS.indices)
        ]

    fun normalized() = copy(
        maxParallelVideos = maxParallelVideos.coerceIn(1, MAX_PARALLEL_VIDEO_DOWNLOADS),
        speedLimitIndex = speedLimitIndex.coerceIn(HANIME_DOWNLOAD_SPEED_LIMITS.indices)
    )

    companion object {
        const val MAX_PARALLEL_VIDEO_DOWNLOADS = 10
    }
}

internal fun videoDownloadSpeedLabel(index: Int): String {
    val bytes = HANIME_DOWNLOAD_SPEED_LIMITS[index.coerceIn(HANIME_DOWNLOAD_SPEED_LIMITS.indices)]
    return when {
        bytes == 0L -> "不限速"
        bytes < 1024L * 1024 -> "${bytes / 1024} KB/s"
        bytes % (1024L * 1024) == 0L -> "${bytes / (1024L * 1024)} MB/s"
        else -> "%.1f MB/s".format(bytes / (1024.0 * 1024))
    }
}

internal fun SharedPreferences.readHanimeDownloadSettings(): HanimeDownloadSettings =
    HanimeDownloadSettings(
        maxParallelVideos = getInt("max_parallel_videos", 2),
        speedLimitIndex = getInt("speed_limit_index", 0),
        autoGroupBySeries = getBoolean("auto_group_by_series", true),
        collapseNewGroups = getBoolean("collapse_new_groups", false)
    ).normalized()

internal fun SharedPreferences.writeHanimeDownloadSettings(settings: HanimeDownloadSettings) {
    val value = settings.normalized()
    edit()
        .putInt("max_parallel_videos", value.maxParallelVideos)
        .putInt("speed_limit_index", value.speedLimitIndex)
        .putBoolean("auto_group_by_series", value.autoGroupBySeries)
        .putBoolean("collapse_new_groups", value.collapseNewGroups)
        .apply()
}

internal data class VideoDownloadGroup(val name: String, val collapsed: Boolean = false)
internal data class LocalDocumentVerification(
    val valid: Boolean, val missingPages: Int, val invalidPages: Int, val sizeBytes: Long
)

internal class VideoDownloadGroups(
    private val preferences: SharedPreferences,
    initialNames: Collection<String> = emptyList(),
    private val collapseByDefault: Boolean = false
) {
    private val records = MutableStateFlow(
        runCatching {
            val values = JSONArray(preferences.getString("groups", "[]"))
            (0 until values.length()).map { index ->
                values.getJSONObject(index).run {
                    VideoDownloadGroup(getString("name"), optBoolean("collapsed"))
                }
            }.filter { it.name.isNotBlank() }.distinctBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
    )
    val groups = records.asStateFlow()

    init {
        initialNames.filter(String::isNotBlank).forEach { create(it) }
    }

    fun create(rawName: String, collapsed: Boolean = collapseByDefault): Boolean {
        val name = normalize(rawName) ?: return false
        if (records.value.any { it.name.equals(name, ignoreCase = true) }) return false
        save(records.value + VideoDownloadGroup(name, collapsed))
        return true
    }

    fun rename(oldName: String, rawName: String): String? {
        val name = normalize(rawName) ?: return null
        if (records.value.none { it.name == oldName } ||
            records.value.any { it.name != oldName && it.name.equals(name, ignoreCase = true) }
        ) return null
        save(records.value.map { if (it.name == oldName) it.copy(name = name) else it })
        return name
    }

    fun remove(name: String) {
        save(records.value.filterNot { it.name == name })
    }

    fun toggle(name: String) {
        save(records.value.map { if (it.name == name) it.copy(collapsed = !it.collapsed) else it })
    }

    private fun save(values: List<VideoDownloadGroup>) {
        records.value = values
        preferences.edit().putString("groups", JSONArray().apply {
            values.forEach { put(JSONObject().put("name", it.name).put("collapsed", it.collapsed)) }
        }.toString()).apply()
    }

    private fun normalize(value: String): String? = value.trim()
        .takeIf { it.isNotEmpty() && it.length <= 120 && it.none(Char::isISOControl) }
}

internal enum class DownloadQueueFilter(val title: String) {
    ALL("全部"), ACTIVE("进行中"), PAUSED("已暂停"), FAILED("失败"), COMPLETE("已完成");

    fun matches(state: Transfer): Boolean = when (this) {
        ALL -> true
        ACTIVE -> state == Transfer.ACTIVE || state == Transfer.QUEUED
        PAUSED -> state == Transfer.PAUSED
        FAILED -> state == Transfer.FAILED
        COMPLETE -> state == Transfer.COMPLETE
    }
}

internal enum class DownloadQueueSort(val title: String) {
    TIME("加入时间"), TITLE("标题"), PROGRESS("进度")
}

internal fun <T> sortDownloadQueue(
    items: List<T>,
    key: (T) -> String,
    createdAt: (T) -> Long,
    progress: (T) -> Float,
    sort: DownloadQueueSort,
    descending: Boolean
): List<T> {
    val comparator = when (sort) {
        DownloadQueueSort.TIME -> compareBy(createdAt)
        DownloadQueueSort.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER, key)
        DownloadQueueSort.PROGRESS -> compareBy(progress)
    }
    return items.sortedWith(comparator.let { if (descending) it.reversed() else it }.thenBy(key))
}
