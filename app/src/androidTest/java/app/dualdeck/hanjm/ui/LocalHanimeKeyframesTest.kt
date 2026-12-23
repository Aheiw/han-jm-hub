package app.dualdeck.hanjm.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.runtime.mutableStateOf
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.HanimeKeyframe
import app.dualdeck.hanjm.data.HanimeKeyframeStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class LocalHanimeKeyframesTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun addsSeeksAndDeletesLocalKeyframe() {
        val code = "keyframe-test-${UUID.randomUUID()}"
        val soughtPosition = mutableStateOf<Long?>(null)
        rule.setContent {
            LocalHanimeKeyframes(
                videoCode = code,
                currentPositionMs = 83_000L,
                isPlaying = false,
                onSeek = { soughtPosition.value = it }
            )
        }

        rule.onNodeWithText("添加当前位置").performClick()
        rule.onNodeWithText("保存").performClick()
        rule.onNodeWithText("关键帧 (1)").performClick()
        rule.onNodeWithText("1:23").performClick()
        rule.runOnIdle { assertEquals(83_000L, soughtPosition.value) }

        rule.onNodeWithText("关键帧 (1)").performClick()
        rule.onNodeWithContentDescription("删除关键帧").performClick()
        rule.onNodeWithText("删除").performClick()
        rule.onNodeWithText("关键帧 (0)").assertIsDisplayed()
    }

    @Test
    fun editedKeyframeSurvivesLeavingAndReopeningTheScreen() {
        val code = "keyframe-edit-${UUID.randomUUID()}"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val visible = mutableStateOf(true)
        val soughtPosition = mutableStateOf<Long?>(null)
        rule.setContent {
            if (visible.value) {
                LocalHanimeKeyframes(
                    videoCode = code,
                    currentPositionMs = 83_000L,
                    isPlaying = false,
                    onSeek = { soughtPosition.value = it }
                )
            }
        }
        try {
            rule.onNodeWithText("添加当前位置").performClick()
            rule.onNodeWithText("提示").performTextReplacement("Before")
            rule.onNodeWithText("保存").performClick()
            rule.onNodeWithText("关键帧 (1)").performClick()
            rule.onNodeWithContentDescription("编辑关键帧").performClick()
            rule.onNodeWithText("位置 (分:秒)").performTextReplacement("2:05")
            rule.onNodeWithText("提示").performTextReplacement("After")
            rule.onNodeWithText("保存").performClick()
            rule.onNodeWithText("2:05").performClick()

            rule.runOnIdle { visible.value = false }
            rule.waitForIdle()
            rule.runOnIdle { visible.value = true }
            rule.onNodeWithText("关键帧 (1)").performClick()
            rule.onNodeWithText("After").assertIsDisplayed()
            rule.onNodeWithText("Before").assertDoesNotExist()
            rule.onNodeWithText("2:05").performClick()
            rule.runOnIdle {
                assertEquals(125_000L, soughtPosition.value)
                assertEquals(
                    listOf(HanimeKeyframe(125_000L, "After")),
                    HanimeKeyframeStore(context).read(code)
                )
            }
        } finally {
            HanimeKeyframeStore(context).write(code, emptyList())
        }
    }
}
