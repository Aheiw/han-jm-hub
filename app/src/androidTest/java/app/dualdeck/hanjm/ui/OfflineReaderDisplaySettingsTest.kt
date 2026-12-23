package app.dualdeck.hanjm.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import android.view.Window
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.LocalChapter
import app.dualdeck.hanjm.data.OfflineLibrary
import app.dualdeck.hanjm.data.Transfer
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class OfflineReaderDisplaySettingsTest {
    @get:Rule val compose = createComposeRule()

    private class Fixture(
        val chapter: LocalChapter,
        val library: OfflineLibrary,
        val settings: android.content.SharedPreferences,
        val showing: androidx.compose.runtime.MutableState<Boolean>
    )

    @Test
    fun offlineReaderUsesSharedBrightnessAndAwakeSettingsAndRestoresScreenOnExit() {
        withFixture { fixture ->
            fixture.settings.edit().putFloat("brightness", 0.24f).putBoolean("awake", true).commit()
            lateinit var window: Window
            lateinit var view: View
            var originalBrightness = -1f
            var originalAwake = false
            compose.setContent {
                window = (LocalContext.current as Activity).window
                view = LocalView.current
                if (fixture.showing.value) {
                    MaterialTheme {
                        OfflineScreen(Modifier, libraryOverride = fixture.library, back = {})
                    }
                }
            }
            compose.runOnIdle {
                originalBrightness = window.attributes.screenBrightness
                originalAwake = view.keepScreenOn
            }

            compose.onNodeWithText(fixture.chapter.title).performClick()
            awaitFirstPage()
            compose.runOnIdle {
                assertEquals(0.24f, window.attributes.screenBrightness, 0.001f)
                assertEquals(true, view.keepScreenOn)
            }
            compose.onRoot().performTouchInput { click() }
            compose.settleReaderSingleTap()
            compose.onNodeWithContentDescription("关闭常亮").assertIsDisplayed()
            compose.onNodeWithContentDescription("阅读亮度").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("下载与离线").assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(originalBrightness, window.attributes.screenBrightness, 0.001f)
                assertEquals(originalAwake, view.keepScreenOn)
            }
        }
    }

    @Test
    fun offlineChangesPersistForFollowingReadersAndFollowSystemRestoresEntryBrightness() {
        withFixture { fixture ->
            fixture.settings.edit().putFloat("brightness", 0.3f).putBoolean("awake", false).commit()
            lateinit var window: Window
            var originalBrightness = -1f
            compose.setContent {
                window = (LocalContext.current as Activity).window
                MaterialTheme {
                    if (fixture.showing.value) {
                        OfflineScreen(Modifier, libraryOverride = fixture.library, back = {})
                    }
                }
            }
            compose.runOnIdle { originalBrightness = window.attributes.screenBrightness }
            compose.onNodeWithText(fixture.chapter.title).performClick()
            awaitFirstPage()
            compose.onRoot().performTouchInput { click() }
            compose.settleReaderSingleTap()
            compose.onNodeWithContentDescription("保持常亮").performClick()
            compose.onNodeWithContentDescription("关闭常亮").assertIsDisplayed()
            compose.onNodeWithContentDescription("阅读亮度").performClick()
            compose.onNodeWithContentDescription("阅读亮度比例")
                .performSemanticsAction(SemanticsActions.SetProgress) { it(0.72f) }
            compose.runOnIdle {
                assertEquals(0.72f, fixture.settings.getFloat("brightness", -1f), 0.001f)
                assertEquals(true, fixture.settings.getBoolean("awake", false))
                assertEquals(0.72f, window.attributes.screenBrightness, 0.001f)
            }

            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText(fixture.chapter.title).performClick()
            awaitFirstPage()
            compose.runOnIdle {
                assertEquals(0.72f, window.attributes.screenBrightness, 0.001f)
            }
            compose.onRoot().performTouchInput { click() }
            compose.settleReaderSingleTap()
            compose.onNodeWithContentDescription("关闭常亮").assertIsDisplayed()
            compose.onNodeWithContentDescription("阅读亮度").performClick()
            compose.onNodeWithText("跟随系统").performClick()
            compose.runOnIdle {
                assertEquals(false, fixture.settings.contains("brightness"))
                assertEquals(originalBrightness, window.attributes.screenBrightness, 0.001f)
            }
            compose.runOnIdle { fixture.showing.value = false }
            compose.waitForIdle()
            compose.runOnIdle {
                assertEquals(originalBrightness, window.attributes.screenBrightness, 0.001f)
            }
        }
    }

    private fun awaitFirstPage() {
        compose.waitUntil(10_000) {
            runCatching {
                compose.onNodeWithContentDescription("第 1 页").assertIsDisplayed()
            }.isSuccess
        }
    }

    private fun withFixture(block: (Fixture) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "96${System.currentTimeMillis()}"
        val chapter = LocalChapter(id, "Offline display fixture", 1, 1, Transfer.COMPLETE)
        val chapterPrefs = context.getSharedPreferences("offline_chapters", 0)
        val progressPrefs = context.getSharedPreferences("offline_progress", 0)
        val settings = context.getSharedPreferences("reader_settings", 0)
        val queueSettings = context.getSharedPreferences("download_queue_settings", 0)
        val originalQueueFilter = queueSettings.getString("filter", null)
        queueSettings.edit().putString("filter", "ALL").commit()
        chapterPrefs.all.forEach { (storedId, raw) ->
            val staleFixture = storedId.startsWith("96") &&
                (raw as? String)?.let { value ->
                    runCatching { LocalChapter.decode(value).title == "Offline display fixture" }
                        .getOrDefault(false)
                } == true
            if (staleFixture) {
                chapterPrefs.edit().remove(storedId).commit()
                progressPrefs.edit().remove(storedId).commit()
                File(context.filesDir, "chapters/$storedId").deleteRecursively()
            }
        }
        val originalBrightness = settings.all["brightness"] as? Float
        val originalAwake = settings.all["awake"] as? Boolean
        val originalPaged = settings.all["paged"] as? Boolean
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
        settings.edit().putBoolean("paged", false).commit()
        val library = OfflineLibrary(context)
        val fixture = Fixture(chapter, library, settings, mutableStateOf(true))
        try {
            block(fixture)
        } finally {
            compose.runOnIdle { fixture.showing.value = false }
            compose.waitForIdle()
            compose.runOnIdle { library.releaseForTests() }
            chapterPrefs.edit().remove(id).commit()
            progressPrefs.edit().remove(id).commit()
            settings.edit().apply {
                if (originalBrightness == null) remove("brightness")
                else putFloat("brightness", originalBrightness)
                if (originalAwake == null) remove("awake") else putBoolean("awake", originalAwake)
                if (originalPaged == null) remove("paged") else putBoolean("paged", originalPaged)
            }.commit()
            queueSettings.edit().apply {
                if (originalQueueFilter == null) remove("filter") else putString("filter", originalQueueFilter)
            }.commit()
            folder.deleteRecursively()
        }
    }
}
