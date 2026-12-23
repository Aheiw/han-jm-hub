package app.dualdeck.hanjm.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.BatchParseHistoryStore
import app.dualdeck.hanjm.data.ComicDetail
import app.dualdeck.hanjm.data.RepositoryDebugFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class ComicBatchHistoryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun submittedBatchPersistsAndCanBeReusedRemovedAndCleared() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("test_batch_parse_history", 0)
        val history = BatchParseHistoryStore(preferences)
        history.clear()
        try {
            history.record("123456\n789012")
            history.record("345678")
            val restored = BatchParseHistoryStore(preferences)
            assertEquals(listOf("345678", "123456\n789012"), restored.read().map { it.text })
            var selected = ""
            compose.setContent {
                ComicBatchHistoryButton(restored, enabled = true) { selected = it }
            }
            compose.onNodeWithContentDescription("批量解析历史").performClick()
            compose.onNodeWithText("查找编号或文本").performTextInput("789012")
            compose.onNodeWithText("123456\n789012").performClick()
            compose.runOnIdle { assertEquals("123456\n789012", selected) }
            compose.onNodeWithContentDescription("批量解析历史").performClick()
            val removeId = restored.read().first().id
            compose.onNodeWithContentDescription("删除解析记录 $removeId").performClick()
            compose.onNodeWithText("删除", useUnmergedTree = true).performClick()
            compose.runOnIdle { assertEquals(listOf("123456\n789012"), restored.read().map { it.text }) }
            compose.onNodeWithText("清空记录").performClick()
            compose.onNodeWithText("取消").performClick()
            compose.runOnIdle { assertEquals(1, restored.read().size) }
            compose.onNodeWithText("清空记录").performClick()
            compose.onNodeWithText("清空", useUnmergedTree = true).performClick()
            compose.runOnIdle { assertTrue(BatchParseHistoryStore(preferences).read().isEmpty()) }
            compose.onNodeWithText("暂无解析记录").assertExists()
        } finally {
            history.clear()
        }
    }

    @Test fun onlySubmittedTextIsRecordedAndReuseRestoresTheReviewedBatch() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("batch_parse_history", 0)
        val saved = preferences.getString("entries", null)
        val history = BatchParseHistoryStore(preferences)
        val requested = CopyOnWriteArrayList<String>()
        history.clear()
        RepositoryDebugFixtures.comicAlbum = { id ->
            requested += id
            ComicDetail(id, "Book $id", "", emptyList(), emptyList(), "", emptyList())
        }
        try {
            compose.setContent { ComicBatch(close = {}, save = {}, open = {}) }
            val text = "123456 123456\n789012"
            compose.onNodeWithTag("batch_ids_input").performTextInput(text)
            compose.runOnIdle { assertTrue(history.read().isEmpty()) }
            compose.onNodeWithText("查询 2 项").performClick()
            compose.waitUntil(10_000) { requested.size == 2 }
            compose.waitForIdle()
            compose.runOnIdle {
                assertEquals(listOf("123456", "789012"), requested.toList())
                assertEquals(listOf(text), BatchParseHistoryStore(preferences).read().map { it.text })
            }
            compose.onNodeWithTag("batch_ids_input").performTextReplacement("345678")
            compose.onNodeWithContentDescription("批量解析历史").performClick()
            compose.onNodeWithText(text).performClick()
            compose.onNodeWithTag("batch_ids_input").assertTextContains(text)
            compose.runOnIdle { assertEquals(2, requested.size) }
        } finally {
            RepositoryDebugFixtures.comicAlbum = null
            preferences.edit().apply {
                if (saved == null) remove("entries") else putString("entries", saved)
            }.commit()
        }
    }
}
