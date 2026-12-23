package app.dualdeck.hanjm.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SearchHistoryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun perSiteHistoryIsOptionalBoundedAndClearable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = context.getSharedPreferences("test_search_history", 0)
        val history = SearchHistory(store)
        history.setRecording(false)
        history.record(SearchArea.COMIC, "private")
        history.setRecording(true)
        assertTrue(history.read(SearchArea.COMIC).isEmpty())
        repeat(32) { history.record(SearchArea.COMIC, "book$it") }
        history.record(SearchArea.COMIC, " book20 ")
        history.record(SearchArea.VIDEO, "video")
        val restored = SearchHistory(store)
        assertEquals(30, restored.read(SearchArea.COMIC).size)
        assertEquals("book20", restored.read(SearchArea.COMIC).first())
        assertEquals(listOf("video"), restored.read(SearchArea.VIDEO))
        var selected = ""
        compose.setContent { SearchHistoryButton(restored, SearchArea.COMIC) { selected = it } }
        compose.onNodeWithContentDescription("搜索历史").performClick()
        compose.onNodeWithContentDescription("删除记录 book20").performClick()
        compose.onNodeWithText("book31").performClick()
        compose.runOnIdle {
            assertEquals("book31", selected)
            assertEquals(29, restored.read(SearchArea.COMIC).size)
            restored.setRecording(false)
            restored.setRecording(true)
            assertTrue(SearchArea.entries.all { restored.read(it).isEmpty() })
            restored.setRecording(false)
        }
    }
}
