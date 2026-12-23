package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.dualdeck.hanjm.data.HanimeVideoDetail
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.VideoFilters
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VideoNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun previewPreservesOtherFiltersAndEpisodesOpenTheirOwnVideo() {
        var filters by mutableStateOf(VideoFilters(mapOf("tags[]" to setOf("Sample"))))
        var opened = ""
        val detail = HanimeVideoDetail("1", "First", null, null, null, null, emptyList(), emptyList(),
            seriesName = "Collection",
            episodes = listOf(HanimeVideoItem("1", "First", ""), HanimeVideoItem("2", "Second", "")))
        compose.setContent {
            MaterialTheme {
                Column {
                    QuickVideoFilters(filters) { filters = it }
                    EpisodeSelector(detail) { opened = it.videoCode }
                }
            }
        }
        compose.onNodeWithText("新番预告").performClick()
        compose.runOnIdle {
            assertEquals(setOf("新番預告"), filters.terms["genre"])
            assertEquals(setOf("Sample"), filters.terms["tags[]"])
        }
        compose.onNodeWithText("First").performClick()
        compose.runOnIdle { assertEquals("", opened) }
        compose.onNodeWithText("Second").performClick()
        compose.runOnIdle { assertEquals("2", opened) }
        compose.onNodeWithText("全部").performClick()
        compose.runOnIdle { assertEquals(VideoFilters(), filters) }
    }
}
