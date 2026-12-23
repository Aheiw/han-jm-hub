package app.dualdeck.hanjm.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Window
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.LocalChapter
import app.dualdeck.hanjm.data.OfflineLibrary
import app.dualdeck.hanjm.data.Transfer
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class OfflineReaderImmersiveTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun downloadedChapterHidesAppChromeAndTapsToggleReaderControls() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "98${System.currentTimeMillis()}${System.nanoTime()}"
        val chapter = LocalChapter(id, "Offline reader fixture", 1, 1, Transfer.COMPLETE)
        val chapterPrefs = context.getSharedPreferences("offline_chapters", 0)
        val progressPrefs = context.getSharedPreferences("offline_progress", 0)
        val queueSettings = context.getSharedPreferences("download_queue_settings", 0)
        val originalQueueFilter = queueSettings.getString("filter", null)
        queueSettings.edit().putString("filter", "ALL").commit()
        chapterPrefs.all.forEach { (storedId, raw) ->
            val staleFixture = storedId.startsWith("98") &&
                (raw as? String)?.let { value ->
                    runCatching { LocalChapter.decode(value).title == "Offline reader fixture" }
                        .getOrDefault(false)
                } == true
            if (staleFixture) {
                chapterPrefs.edit().remove(storedId).commit()
                progressPrefs.edit().remove(storedId).commit()
                File(context.filesDir, "chapters/$storedId").deleteRecursively()
            }
        }
        val folder = File(context.filesDir, "chapters/$id")
        val bitmap = Bitmap.createBitmap(100, 1200, Bitmap.Config.ARGB_8888)
        val bytes = try {
            bitmap.eraseColor(Color.CYAN)
            ByteArrayOutputStream().also {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }.toByteArray()
        } finally {
            bitmap.recycle()
        }
        folder.mkdirs()
        File(folder, "0.page").writeBytes(bytes)
        check(chapterPrefs.edit().putString(id, chapter.encode()).commit())
        val library = OfflineLibrary(context)
        val showing = mutableStateOf(true)
        val readerModes = CopyOnWriteArrayList<Boolean>()
        val readerActive = mutableStateOf(false)
        lateinit var window: Window
        try {
            compose.setContent {
                if (showing.value) {
                    window = (LocalContext.current as Activity).window
                    ReaderSystemBars(readerActive.value, window)
                    MaterialTheme {
                        OfflineScreen(
                            modifier = androidx.compose.ui.Modifier,
                            libraryOverride = library,
                            onReaderModeChange = {
                                readerModes.add(it)
                                readerActive.value = it
                            },
                            back = {}
                        )
                    }
                }
            }
            compose.onNodeWithText(chapter.title).performClick()
            compose.waitUntil(10_000) {
                runCatching {
                    compose.onNodeWithContentDescription("第 1 页").assertIsDisplayed()
                }.isSuccess
            }
            compose.onNodeWithText(chapter.title).assertDoesNotExist()
            compose.onNodeWithText("1 / 1").assertDoesNotExist()
            compose.onNodeWithContentDescription("返回").assertDoesNotExist()
            assertEquals(true, readerModes.lastOrNull())
            assertReaderSystemBarsVisible(compose, window, false)

            compose.onRoot().performTouchInput { click() }
            compose.settleReaderSingleTap()
            compose.onNodeWithText(chapter.title).assertIsDisplayed()
            compose.onNodeWithText("1 / 1").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").assertIsDisplayed()
            compose.onNodeWithContentDescription("第 1 页").assertIsDisplayed()
            assertReaderSystemBarsVisible(compose, window, false)

            compose.onRoot().performTouchInput { click() }
            compose.settleReaderSingleTap()
            compose.onNodeWithText(chapter.title).assertDoesNotExist()
            compose.onNodeWithText("1 / 1").assertDoesNotExist()
            compose.onNodeWithContentDescription("返回").assertDoesNotExist()
            compose.onNodeWithContentDescription("第 1 页").assertIsDisplayed()
            compose.onRoot().performTouchInput { click() }
            compose.settleReaderSingleTap()
            compose.onNodeWithText(chapter.title).assertIsDisplayed()
            compose.onNodeWithText("1 / 1").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("下载与离线").assertIsDisplayed()
            assertEquals(false, readerModes.lastOrNull())
            assertReaderSystemBarsVisible(compose, window, true)
        } finally {
            compose.runOnIdle { showing.value = false }
            compose.waitForIdle()
            compose.runOnIdle { library.releaseForTests() }
            chapterPrefs.edit().remove(id).commit()
            progressPrefs.edit().remove(id).commit()
            folder.deleteRecursively()
            queueSettings.edit().apply {
                if (originalQueueFilter == null) remove("filter") else putString("filter", originalQueueFilter)
            }.commit()
        }
    }
}
