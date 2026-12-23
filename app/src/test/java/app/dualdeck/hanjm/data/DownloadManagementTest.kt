package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadManagementTest {
    @Test
    fun statusFiltersKeepQueuedTasksWithActiveAndNeverMixCompleted() {
        assertEquals(Transfer.entries.toSet(),
            Transfer.entries.filter(DownloadQueueFilter.ALL::matches).toSet())
        assertEquals(setOf(Transfer.QUEUED, Transfer.ACTIVE),
            Transfer.entries.filter(DownloadQueueFilter.ACTIVE::matches).toSet())
        assertEquals(listOf(Transfer.COMPLETE),
            Transfer.entries.filter(DownloadQueueFilter.COMPLETE::matches))
        assertEquals(listOf(Transfer.PAUSED),
            Transfer.entries.filter(DownloadQueueFilter.PAUSED::matches))
        assertTrue(DownloadQueueFilter.FAILED.matches(Transfer.FAILED))
        assertFalse(DownloadQueueFilter.FAILED.matches(Transfer.QUEUED))
    }

    @Test
    fun sortingChangesOnlyTheRequestedFieldAndDirection() {
        data class Item(val id: String, val title: String, val time: Long, val progress: Float)
        val items = listOf(
            Item("a", "Zulu", 1, .4f),
            Item("b", "Alpha", 3, .2f),
            Item("c", "Mango", 2, .9f)
        )
        assertEquals(listOf("a", "c", "b"), sortDownloadQueue(
            items, Item::title, Item::time, Item::progress, DownloadQueueSort.TIME, false
        ).map(Item::id))
        assertEquals(listOf("b", "c", "a"), sortDownloadQueue(
            items, Item::title, Item::time, Item::progress, DownloadQueueSort.TITLE, false
        ).map(Item::id))
        assertEquals(listOf("c", "a", "b"), sortDownloadQueue(
            items, Item::title, Item::time, Item::progress, DownloadQueueSort.PROGRESS, true
        ).map(Item::id))
    }

    @Test
    fun videoDownloadSettingsClampLimitsAndKeepUpstreamSpeedChoices() {
        val normalized = HanimeDownloadSettings(
            maxParallelVideos = 99,
            speedLimitIndex = -3,
            autoGroupBySeries = false,
            collapseNewGroups = true
        ).normalized()

        assertEquals(10, normalized.maxParallelVideos)
        assertEquals(0, normalized.speedLimitIndex)
        assertEquals(0L, normalized.maxBytesPerSecond)
        assertFalse(normalized.autoGroupBySeries)
        assertTrue(normalized.collapseNewGroups)
        assertEquals("不限速", videoDownloadSpeedLabel(0))
        assertEquals("128 KB/s", videoDownloadSpeedLabel(1))
        assertEquals("10 MB/s", videoDownloadSpeedLabel(HANIME_DOWNLOAD_SPEED_LIMITS.lastIndex))
    }
}
