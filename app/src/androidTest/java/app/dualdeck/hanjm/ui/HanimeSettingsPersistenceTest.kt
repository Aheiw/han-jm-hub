package app.dualdeck.hanjm.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class HanimeSettingsPersistenceTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun playbackSettingsRemainSelectedAfterLeavingAndReopening() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        val before = preferences.all.toMap()
        preferences.edit().clear().commit()
        val visible = mutableStateOf(true)
        rule.setContent {
            if (visible.value) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HanimePlayerSettingsContent()
                }
            }
        }
        try {
            rule.onNodeWithText("1.0x").performScrollTo().performClick()
            rule.onNodeWithText("1.5x").performClick()
            rule.onNodeWithText("2.5倍").performScrollTo().performClick()
            rule.onNodeWithText("3.0倍").performClick()
            toggle("始终显示底部进度")
            rule.onNodeWithText("画质优先").performScrollTo().performClick()
            toggle("GPU Next 渲染")
            toggle("插帧")
            toggle("去色带")
            rule.onNodeWithText("MPV 自定义参数").performScrollTo()
                .performTextReplacement("scale,bilinear;deband,no")
            toggle("倒计时显示关键帧提示")

            rule.runOnIdle { visible.value = false }
            rule.waitForIdle()
            rule.runOnIdle { visible.value = true }

            rule.onNodeWithText("1.5x").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("3.0倍").performScrollTo().assertIsDisplayed()
            rule.onNodeWithText("画质优先").performScrollTo().assertIsSelected()
            switch("始终显示底部进度").performScrollTo().assertIsOff()
            switch("GPU Next 渲染").performScrollTo().assertIsOn()
            switch("插帧").performScrollTo().assertIsOn()
            switch("去色带").performScrollTo().assertIsOff()
            rule.onNodeWithText("scale,bilinear;deband,no")
                .performScrollTo().assertIsDisplayed()
            switch("倒计时显示关键帧提示").performScrollTo().assertIsOn()
            rule.runOnIdle {
                val stored = readHanimeMpvSettings(context)
                assertEquals(1.5f, stored.defaultSpeed)
                assertEquals(3f, stored.longPressSpeedMultiplier)
                assertFalse(stored.showBottomProgress)
                assertEquals("gpu-hq", stored.profile)
                assertTrue(stored.gpuNextRenderer)
                assertTrue(stored.interpolation)
                assertFalse(stored.deband)
                assertEquals("scale,bilinear;deband,no", stored.customParameters)
                assertTrue(stored.showCountdownPrompt)
            }
        } finally {
            rule.runOnIdle { visible.value = false }
            preferences.edit().clear().apply {
                before.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is Long -> putLong(key, value)
                        is Float -> putFloat(key, value)
                        is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                    }
                }
            }.commit()
        }
    }

    private fun switch(title: String) =
        rule.onNode(isToggleable() and hasAnySibling(hasText(title)))

    private fun toggle(title: String) {
        switch(title).performScrollTo().performClick()
    }
}
