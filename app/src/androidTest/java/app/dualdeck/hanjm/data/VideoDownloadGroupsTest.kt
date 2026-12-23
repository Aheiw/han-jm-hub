package app.dualdeck.hanjm.data

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class VideoDownloadGroupsTest {
    @Test
    fun independentGroupsPersistWithoutAnyVideoAndRejectDuplicateRenames() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "download-group-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, 0)
        try {
            val store = VideoDownloadGroups(preferences, listOf("Series", "Series", ""))
            assertEquals(listOf(VideoDownloadGroup("Series")), store.groups.value)
            assertTrue(store.create("  Collection  "))
            assertFalse(store.create("collection"))
            assertFalse(store.create("\n"))
            assertFalse(store.create("a".repeat(121)))
            assertFalse(store.create("invalid\u0000name"))
            store.toggle("Collection")
            assertEquals(VideoDownloadGroup("Collection", true), store.groups.value.last())
            assertNull(store.rename("Collection", "series"))
            assertEquals("Renamed", store.rename("Collection", " Renamed "))
            assertEquals(
                listOf(VideoDownloadGroup("Series"), VideoDownloadGroup("Renamed", true)),
                VideoDownloadGroups(preferences).groups.value
            )
            store.remove("Renamed")
            assertEquals(listOf(VideoDownloadGroup("Series")),
                VideoDownloadGroups(preferences).groups.value)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun collapsePreferenceAppliesToNewAutoCreatedSeriesGroups() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "download-group-collapse-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, 0)
        try {
            val groups = VideoDownloadGroups(preferences, listOf("Series"), collapseByDefault = true)
            assertEquals(VideoDownloadGroup("Series", collapsed = true), groups.groups.value.single())
            assertTrue(groups.create("Another Series"))
            assertEquals(
                listOf(
                    VideoDownloadGroup("Series", collapsed = true),
                    VideoDownloadGroup("Another Series", collapsed = true)
                ),
                groups.groups.value
            )
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
