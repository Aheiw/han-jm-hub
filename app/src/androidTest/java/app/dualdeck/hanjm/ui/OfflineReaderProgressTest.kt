package app.dualdeck.hanjm.ui

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.ComicLibraryItem
import app.dualdeck.hanjm.data.ComicLibraryStore
import app.dualdeck.hanjm.data.LocalChapter
import app.dualdeck.hanjm.data.OfflineLibrary
import app.dualdeck.hanjm.data.Transfer
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class OfflineReaderProgressTest {
    @get:Rule val compose = createComposeRule()

    private data class Fixture(
        val chapter: LocalChapter,
        val library: OfflineLibrary,
        val showing: MutableState<Boolean>,
        val progress: SharedPreferences,
        val store: ComicLibraryStore
    )

    @Test
    fun shortDownloadedLastPageStaysRestoredWhenReaderReopens() {
        withFixture(pageCount = 2, imageHeight = 20, savedOfflinePage = 1) { fixture ->
            show(fixture)
            open(fixture, 2)
            compose.waitForIdle()
            compose.runOnIdle {
                assertEquals("Restoration overwrote the saved last page", 1,
                    fixture.progress.getInt(fixture.chapter.id, -1))
            }
            compose.onNodeWithContentDescription("第 1 页").assertDoesNotExist()
            compose.runOnIdle { fixture.showing.value = false }
            compose.waitForIdle()
            compose.runOnIdle { fixture.showing.value = true }
            open(fixture, 2)
            compose.runOnIdle {
                assertEquals(1, fixture.progress.getInt(fixture.chapter.id, -1))
            }
            compose.onNodeWithContentDescription("第 1 页").assertDoesNotExist()
        }
    }

    @Test
    fun downloadedReaderSharesOnlineProgressAndPreservesItAcrossModeChanges() {
        withFixture(pageCount = 3, imageHeight = 1200, savedOfflinePage = 0) { fixture ->
            fixture.store.recordProgress(
                ComicLibraryItem(
                    albumId = checkNotNull(fixture.chapter.albumId),
                    title = "Shared progress album",
                    coverUrl = "https://example.invalid/cover.png",
                    chapterId = fixture.chapter.id,
                    chapterTitle = "Shared progress chapter",
                    pageIndex = 1
                )
            )
            show(fixture)
            open(fixture, 2)
            compose.onNodeWithContentDescription("第 2 页").performTouchInput { click() }
            compose.settleReaderSingleTap()
            compose.onNodeWithText("2 / 3").assertIsDisplayed()
            compose.onNodeWithText("横向翻页").performClick()
            compose.onNodeWithText("2 / 3").assertIsDisplayed()
            compose.onNodeWithContentDescription("阅读进度")
                .performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
            compose.onNodeWithText("3 / 3").assertIsDisplayed()
            compose.onNodeWithText("纵向滚动").performClick()
            compose.onNodeWithText("3 / 3").assertIsDisplayed()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("下载与离线").assertIsDisplayed()
            val saved = fixture.store.chapterProgress(
                checkNotNull(fixture.chapter.albumId), fixture.chapter.id
            )
            assertEquals(2, saved?.pageIndex)
            assertEquals("https://example.invalid/cover.png", saved?.coverUrl)
            assertEquals(2, fixture.store.history().firstOrNull {
                it.albumId == fixture.chapter.albumId
            }?.pageIndex)
            assertEquals(2, fixture.progress.getInt(fixture.chapter.id, -1))
            open(fixture, 3)
        }
    }

    @Test
    fun longDownloadedPageKeepsItsHeightAndRestoredPosition() {
        withFixture(pageCount = 2, imageHeight = 1200, savedOfflinePage = 1) { fixture ->
            show(fixture)
            open(fixture, 2)
            val image = compose.onNodeWithContentDescription("第 2 页")
            val initial = image.fetchSemanticsNode()
            val viewport = InstrumentationRegistry.getInstrumentation().targetContext
                .resources.displayMetrics.heightPixels
            assertTrue("The long image was reduced to a single screen", initial.size.height > viewport)
            assertEquals(1, fixture.progress.getInt(fixture.chapter.id, -1))
            compose.runOnIdle { fixture.showing.value = false }
            compose.waitForIdle()
            assertEquals(1, fixture.progress.getInt(fixture.chapter.id, -1))
        }
    }

    private fun show(fixture: Fixture) {
        compose.setContent {
            MaterialTheme {
                if (fixture.showing.value) {
                    OfflineScreen(Modifier, libraryOverride = fixture.library, back = {})
                }
            }
        }
    }

    private fun open(fixture: Fixture, page: Int) {
        compose.onNodeWithText(fixture.chapter.title).performClick()
        compose.waitUntil(10_000) {
            runCatching {
                compose.onNodeWithContentDescription("第 $page 页").assertIsDisplayed()
            }.isSuccess
        }
    }

    private fun withFixture(
        pageCount: Int,
        imageHeight: Int,
        savedOfflinePage: Int,
        block: (Fixture) -> Unit
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = "95${System.currentTimeMillis()}${(System.nanoTime() % 10000).toString().padStart(4, '0')}"
        val chapter = LocalChapter(
            id, "Offline progress $id", pageCount, pageCount, Transfer.COMPLETE,
            albumId = "offline-progress-album-$id",
            albumTitle = "Shared progress album",
            chapterTitle = "Shared progress chapter"
        )
        val chapters = context.getSharedPreferences("offline_chapters", 0)
        val progress = context.getSharedPreferences("offline_progress", 0)
        val settings = context.getSharedPreferences("reader_settings", 0)
        val queue = context.getSharedPreferences("download_queue_settings", 0)
        val preferences = context.getSharedPreferences("dual_deck_preferences", 0)
        val savedKeys = listOf("comic_reading_history", "comic_chapter_progress", "comic_browse_history")
        val oldHistory = savedKeys.associateWith { preferences.getString(it, null) }
        val oldPaged = settings.all["paged"] as? Boolean
        val oldFilter = queue.getString("filter", null)
        val folder = File(context.filesDir, "chapters/$id")
        check(!folder.exists())
        check(folder.mkdirs())
        repeat(pageCount) { page ->
            val bitmap = Bitmap.createBitmap(100, imageHeight, Bitmap.Config.ARGB_8888)
            val bytes = try {
                bitmap.eraseColor(if (page % 2 == 0) Color.CYAN else Color.MAGENTA)
                ByteArrayOutputStream().also {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }.toByteArray()
            } finally {
                bitmap.recycle()
            }
            File(folder, "$page.page").writeBytes(bytes)
        }
        check(chapters.edit().putString(id, chapter.encode()).commit())
        check(progress.edit().putInt(id, savedOfflinePage).commit())
        check(settings.edit().putBoolean("paged", false).commit())
        check(queue.edit().putString("filter", "ALL").commit())
        val library = OfflineLibrary(context)
        val fixture = Fixture(chapter, library, mutableStateOf(true), progress, ComicLibraryStore(preferences))
        try {
            block(fixture)
        } finally {
            compose.runOnIdle { fixture.showing.value = false }
            compose.waitForIdle()
            compose.runOnIdle { library.releaseForTests() }
            chapters.edit().remove(id).commit()
            progress.edit().remove(id).commit()
            settings.edit().apply {
                if (oldPaged == null) remove("paged") else putBoolean("paged", oldPaged)
            }.commit()
            queue.edit().apply {
                if (oldFilter == null) remove("filter") else putString("filter", oldFilter)
            }.commit()
            preferences.edit().apply {
                oldHistory.forEach { (key, value) ->
                    if (value == null) remove(key) else putString(key, value)
                }
            }.commit()
            folder.deleteRecursively()
        }
    }
}
