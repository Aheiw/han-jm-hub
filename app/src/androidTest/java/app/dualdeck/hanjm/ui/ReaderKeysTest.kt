package app.dualdeck.hanjm.ui

import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.dualdeck.hanjm.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReaderKeysTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun keysOnlyTurnPagesWhileReading() {
        val activity = rule.activity
        val prefs = activity.getSharedPreferences("reader_settings", 0)
        val before = prefs.all["volume"] as? Boolean
        val mode = mutableStateOf<Boolean?>(false)
        try {
            rule.runOnIdle {
                prefs.edit().putBoolean("volume", true).apply()
                activity.setContent {
                    val list = rememberLazyListState()
                    val pager = rememberPagerState { 3 }
                    mode.value?.let { paged ->
                        ReaderKeys(paged, 3, pager, list)
                        if (paged) HorizontalPager(pager) { Text("Page $it", Modifier.fillMaxSize()) }
                        else LazyColumn(state = list) {
                            items(3) { Text("Page $it", Modifier.fillParentMaxSize()) }
                        }
                    }
                }
            }
            fun press(key: Int) {
                rule.runOnIdle {
                    checkNotNull(activity.turnPage)
                    assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)))
                    assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key)))
                }
            }
            for (paged in listOf(false, true)) {
                rule.runOnIdle { mode.value = paged }
                rule.onNodeWithText("Page 0").assertIsDisplayed()
                press(KeyEvent.KEYCODE_VOLUME_DOWN)
                rule.onNodeWithText("Page 1").assertIsDisplayed()
                press(KeyEvent.KEYCODE_VOLUME_UP)
                rule.onNodeWithText("Page 0").assertIsDisplayed()
            }
            rule.runOnIdle { mode.value = null }
            rule.runOnIdle { assertNull(activity.turnPage) }
        } finally {
            val edit = prefs.edit()
            if (before == null) edit.remove("volume") else edit.putBoolean("volume", before)
            edit.apply()
        }
    }

    @Test fun automaticReadingUsesVolumeKeysForSpeedWhenVolumePagingIsDisabled() {
        val activity = rule.activity
        val prefs = activity.getSharedPreferences("reader_settings", 0)
        val before = prefs.all["volume"] as? Boolean
        try {
            prefs.edit().putBoolean("volume", false).commit()
            lateinit var autoPlay: ReaderAutoPlayState
            activity.setContent {
                val list = rememberLazyListState()
                val pager = rememberPagerState { 3 }
                autoPlay = remember { ReaderAutoPlayState(10f, true, {}, {}) }
                val keyModifier = ReaderKeys(true, 3, pager, list, autoPlay)
                androidx.compose.foundation.layout.Box(keyModifier)
            }
            rule.waitForIdle()
            rule.runOnIdle {
                assertNull(activity.turnPage)
                assertFalse(checkNotNull(activity.readerAutoKeyEvent).let { handle ->
                    handle(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)) &&
                        handle(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP))
                })
                assertEquals(10f, autoPlay.intervalSeconds, 0f)
                autoPlay.toggle()
                val handle = checkNotNull(activity.readerAutoKeyEvent)
                assertTrue(handle(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
                assertEquals(11f, autoPlay.intervalSeconds, 0f)
                autoPlay.stop()
                assertTrue(handle(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP)))
                assertFalse(autoPlay.playing)
            }
        } finally {
            val edit = prefs.edit()
            if (before == null) edit.remove("volume") else edit.putBoolean("volume", before)
            edit.apply()
        }
    }
}
