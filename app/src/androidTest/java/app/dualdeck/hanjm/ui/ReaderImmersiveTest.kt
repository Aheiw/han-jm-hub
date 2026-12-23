package app.dualdeck.hanjm.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Window
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.BoundedPageByteCache
import app.dualdeck.hanjm.data.ChapterSummary
import app.dualdeck.hanjm.data.ComicDetail
import app.dualdeck.hanjm.data.ComicLibraryItem
import app.dualdeck.hanjm.data.ComicLibraryStore
import app.dualdeck.hanjm.data.imagePageCacheKey
import io.github.jukomu.jmcomic.api.model.JmImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

internal fun ComposeTestRule.settleReaderSingleTap() {
    // A single tap waits for the reader's double-tap zoom gesture window.
    mainClock.advanceTimeBy(400)
    waitForIdle()
}

internal fun assertReaderSystemBarsVisible(
    compose: ComposeTestRule,
    window: Window,
    visible: Boolean
) {
    compose.waitUntil(5_000) {
        compose.runOnIdle {
            val insets = ViewCompat.getRootWindowInsets(window.decorView)
            insets?.isVisible(WindowInsetsCompat.Type.statusBars()) == visible &&
                insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) == visible
        }
    }
    compose.runOnIdle {
        val insets = checkNotNull(ViewCompat.getRootWindowInsets(window.decorView))
        assertEquals("Status bar visibility", visible, insets.isVisible(WindowInsetsCompat.Type.statusBars()))
        assertEquals("Navigation bar visibility", visible, insets.isVisible(WindowInsetsCompat.Type.navigationBars()))
    }
}

class ReaderImmersiveTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun readerStartsWithoutBarsAndTapsToggleControlsWithoutLosingPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runId = UUID.randomUUID().toString()
        val albumId = "immersive-album-$runId"
        val chapterId = "immersive-chapter-$runId"
        val title = "Immersive chapter"
        val image = JmImage(
            chapterId, "test-scramble", "1.png",
            "https://example.invalid/immersive/$runId/1.png", null, 1
        )
        val cache = BoundedPageByteCache(File(context.cacheDir, "jm-reader-pages"))
        val cacheKey = imagePageCacheKey(image).storageKey()
        val bitmap = Bitmap.createBitmap(100, 2400, Bitmap.Config.ARGB_8888)
        val bytes = try {
            bitmap.eraseColor(Color.CYAN)
            ByteArrayOutputStream().also {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }.toByteArray()
        } finally {
            bitmap.recycle()
        }
        cache.put(cacheKey, bytes)
        val retained = ComicRetainedState().apply {
            album.value = ComicDetail(
                albumId, "Immersive book", "", emptyList(), emptyList(), "",
                listOf(ChapterSummary(chapterId, title, 1))
            )
            readerImages.value = listOf(image)
            readerImagesOwner.value = ReaderImagesOwner(albumId, chapterId)
        }
        val settings = context.getSharedPreferences("reader_settings", 0)
        val originalPaged = settings.all["paged"] as? Boolean
        settings.edit().putBoolean("paged", false).commit()
        val visible = mutableStateOf(true)
        val readerActive = mutableStateOf(false)
        val readerModes = CopyOnWriteArrayList<Boolean>()
        lateinit var window: Window
        try {
            compose.setContent {
                window = (LocalContext.current as Activity).window
                ReaderSystemBars(readerActive.value, window)
                if (visible.value) ComicScreen(
                    retainedState = retained,
                    resumeRequest = ComicLibraryItem(
                        albumId = albumId,
                        title = "Immersive book",
                        coverUrl = "",
                        chapterId = chapterId,
                        chapterTitle = title
                    ),
                    onReaderModeChange = {
                        readerModes.add(it)
                        readerActive.value = it
                    }
                )
            }
            val pageDescription = "$title 第1页"
            compose.waitUntil(10_000) {
                runCatching {
                    compose.onNodeWithContentDescription(pageDescription).assertIsDisplayed()
                }.isSuccess
            }
            assertEquals(true, readerModes.lastOrNull())
            assertReaderSystemBarsVisible(compose, window, false)
            compose.onNodeWithText(title).assertDoesNotExist()
            compose.onNodeWithText("1 / 1").assertDoesNotExist()
            compose.onNodeWithText("上一章").assertDoesNotExist()
            compose.onNodeWithText("下一章").assertDoesNotExist()
            compose.onNodeWithContentDescription("返回").assertDoesNotExist()
            compose.onNodeWithContentDescription("漫画大小").assertDoesNotExist()
            compose.onNodeWithText("本地书架").assertDoesNotExist()
            compose.onNodeWithText("账号与收藏").assertDoesNotExist()

            compose.onRoot().performTouchInput { click() }
            compose.settleReaderSingleTap()
            compose.onNodeWithText(title).assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").assertIsDisplayed()
            compose.onNodeWithContentDescription("漫画大小").assertIsDisplayed()
            compose.onNodeWithText("1 / 1").assertIsDisplayed()
            compose.onNodeWithText("上一章").assertIsDisplayed()
            compose.onNodeWithText("下一章").assertIsDisplayed()
            compose.onNodeWithContentDescription(pageDescription).assertIsDisplayed()
            assertReaderSystemBarsVisible(compose, window, false)

            compose.onRoot().performTouchInput { click() }
            compose.settleReaderSingleTap()
            compose.onNodeWithText(title).assertDoesNotExist()
            compose.onNodeWithContentDescription("返回").assertDoesNotExist()
            compose.onNodeWithContentDescription("漫画大小").assertDoesNotExist()
            compose.onNodeWithText("1 / 1").assertDoesNotExist()
            compose.onNodeWithContentDescription(pageDescription).assertIsDisplayed()
            assertEquals(true, readerModes.lastOrNull())

            compose.onRoot().performTouchInput { click() }
            compose.settleReaderSingleTap()
            compose.onNodeWithText(title).assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("漫画书架").assertIsDisplayed()
            assertEquals(false, readerModes.lastOrNull())
            assertReaderSystemBarsVisible(compose, window, true)
            assertTrue(readerModes.contains(true))
        } finally {
            compose.runOnIdle { visible.value = false }
            compose.waitForIdle()
            ComicLibraryStore(context.getSharedPreferences("dual_deck_preferences", 0))
                .removeHistory(albumId)
            cache.get(cacheKey)?.let {
                cache.removeIfUnchanged(cacheKey, it, cache.generation())
            }
            settings.edit().apply {
                if (originalPaged == null) remove("paged") else putBoolean("paged", originalPaged)
            }.commit()
        }
    }
}
