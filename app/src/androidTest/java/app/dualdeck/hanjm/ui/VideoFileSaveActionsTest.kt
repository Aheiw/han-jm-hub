package app.dualdeck.hanjm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.dualdeck.hanjm.data.VideoFileSave
import app.dualdeck.hanjm.data.VideoFileSaveStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VideoFileSaveActionsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun offlineQueueShowsSaveProgressFailureAndRetryWithoutRestartingDownload() {
        val selected = mutableStateOf<VideoFileSave?>(null)
        var saves = 0
        var retries = 0
        compose.setContent {
            MaterialTheme {
                VideoFileSaveActions(selected.value, { saves++ }, { retries++ })
            }
        }
        compose.onNodeWithText("仅保存在应用内").assertIsDisplayed()
        compose.onNodeWithContentDescription("另存视频文件").performClick()
        compose.runOnIdle { assertEquals(1, saves) }

        val file = VideoFileSave("content://fixture/tree", "Fixture.mp4", "video/mp4")
        compose.runOnIdle { selected.value = file.copy(status = VideoFileSaveStatus.SAVING) }
        compose.onNodeWithText("正在保存到目录").assertIsDisplayed()
        compose.onNodeWithContentDescription("另存视频文件").assertIsNotEnabled()
        compose.onNodeWithContentDescription("重试保存视频文件").assertDoesNotExist()

        compose.runOnIdle {
            selected.value = file.copy(status = VideoFileSaveStatus.FAILED, failure = "目录不可用")
        }
        compose.onNodeWithText("保存失败：目录不可用").assertIsDisplayed()
        compose.onNodeWithContentDescription("重试保存视频文件").performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            assertEquals(1, saves)
            selected.value = file.copy(status = VideoFileSaveStatus.COMPLETE)
        }
        compose.onNodeWithText("已保存到所选目录").assertIsDisplayed()
        compose.onNodeWithContentDescription("重试保存视频文件").assertDoesNotExist()
        compose.onNodeWithContentDescription("另存视频文件").performClick()
        compose.runOnIdle { assertEquals(2, saves) }
    }
}
