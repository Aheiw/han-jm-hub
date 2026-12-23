package app.dualdeck.hanjm.ui

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

class DiscoveryStartupTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun ageAcknowledgementOpensMixedDiscovery() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getSharedPreferences("dual_deck_preferences", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("adult_acknowledged", false)
            .commit()

        composeRule.setContent { DualDeckApp() }

        composeRule.onNodeWithText("仅限成年人").assertExists()
        composeRule.onNodeWithText(
            "此应用会打开含成人内容的网站。请确认你已达到所在地法定年龄，并遵守当地法律及网站规则。"
        ).assertExists()
        composeRule.onNodeWithText("此声明仅保存在本机，不构成身份或年龄验证。").assertExists()
        composeRule.onNodeWithText("同时搜索视频和漫画").assertDoesNotExist()
        composeRule.onNodeWithText("我已达到法定年龄").performClick()
        composeRule.onNodeWithText("同时搜索视频和漫画").assertExists()
    }
}
