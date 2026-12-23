package app.dualdeck.hanjm.ui

import android.app.Activity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderOrientationEffectTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun readerOrientationSelectionIsRestoredWhenReadingEnds() {
        val active = mutableStateOf(false)
        val mode = mutableStateOf(ReaderOrientationMode.AUTO)
        lateinit var activity: Activity

        compose.setContent {
            activity = LocalContext.current as Activity
            ReaderOrientationEffect(active.value, mode.value)
        }

        val previous = compose.runOnIdle { activity.requestedOrientation }
        compose.runOnIdle {
            mode.value = ReaderOrientationMode.PORTRAIT
            active.value = true
        }
        compose.waitUntil(5_000) {
            compose.runOnIdle {
                activity.requestedOrientation == ReaderOrientationMode.PORTRAIT.requestedOrientation
            }
        }

        compose.runOnIdle { active.value = false }
        compose.waitUntil(5_000) {
            compose.runOnIdle { activity.requestedOrientation == previous }
        }
        assertEquals(previous, compose.runOnIdle { activity.requestedOrientation })
    }
}
