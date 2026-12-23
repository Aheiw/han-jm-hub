package app.dualdeck.hanjm.ui

import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.dualdeck.hanjm.MainActivity
import org.junit.Rule
import org.junit.Test

class ReaderWidthTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun widthFollowsWindowAndRemembersOverrides() {
        val prefs = rule.activity.getSharedPreferences("reader_settings", 0)
        val keys = listOf("compact_false", "portrait_false", "wide_false", "wide_true").map { "reader_width_$it" }
        val old = prefs.all
        val size = mutableStateOf(390 to 844)
        val paged = mutableStateOf(false)
        try {
            prefs.edit().apply { keys.forEach { remove(it) } }.apply()
            rule.runOnIdle {
                rule.activity.setContent {
                    val config = Configuration(LocalConfiguration.current).apply {
                        screenWidthDp = size.value.first
                        screenHeightDp = size.value.second
                        smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
                    }
                    CompositionLocalProvider(LocalConfiguration provides config) {
                        val width = rememberReaderWidth(paged.value)
                        Text("width=${width.percent}")
                        ReaderWidthButton(width)
                    }
                }
            }
            fun expect(percent: Int) { rule.onNodeWithText("width=$percent").assertExists() }
            expect(100)
            size.value = 800 to 1120
            expect(70)
            size.value = 1120 to 800
            expect(50)
            rule.onNodeWithContentDescription("漫画大小").performClick()
            rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
                .performSemanticsAction(SemanticsActions.SetProgress) { it(65f) }
            expect(65)
            paged.value = true
            expect(100)
            paged.value = false
            expect(65)
            rule.onNodeWithText("自动适配").performClick()
            expect(50)
            rule.onNodeWithText("100%").performClick()
            expect(100)
        } finally {
            prefs.edit().apply {
                keys.forEach { key -> (old[key] as? Int)?.let { putInt(key, it) } ?: remove(key) }
            }.apply()
        }
    }
}
