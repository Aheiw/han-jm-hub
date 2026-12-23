package app.dualdeck.hanjm.ui

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderThumbnailDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun thumbnailsLoadAndSelectingOneJumpsToThatPage() {
        val loaded = AtomicInteger()
        val selectedPage = mutableIntStateOf(-1)
        val bitmap = Bitmap.createBitmap(24, 36, Bitmap.Config.ARGB_8888)
        compose.setContent {
            MaterialTheme {
                ReaderThumbnailDialog(
                    chapterKey = "fixture",
                    pageCount = 3,
                    currentPage = 0,
                    loadPage = { _, _ ->
                        loaded.incrementAndGet()
                        bitmap
                    },
                    onJumpToPage = { selectedPage.intValue = it },
                    onDismiss = {}
                )
            }
        }
        compose.waitUntil(5_000) { loaded.get() >= 1 }
        compose.onNodeWithText("页面预览").assertIsDisplayed()
        compose.onNodeWithContentDescription("预览第 2 页").performClick()
        compose.runOnIdle { assertEquals(1, selectedPage.intValue) }
    }
}
