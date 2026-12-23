package app.dualdeck.hanjm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.*
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LocalLibraryManagerTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferences = context.getSharedPreferences("test_local_library_${UUID.randomUUID()}", 0)
    private val store = ComicLibraryStore(preferences)
    private var savedVideoPreferences: Map<String, String?>? = null

    @After fun cleanup() {
        preferences.edit().clear().commit()
        savedVideoPreferences?.let { saved ->
            val videoPreferences = context.getSharedPreferences("video_library", 0)
            videoPreferences.edit().apply {
                saved.forEach { (key, value) ->
                    if (value == null) remove(key) else putString(key, value)
                }
            }.commit()
        }
    }

    @Test fun folderOperationsPersistAndDoNotOverwriteIndependentChapterProgress() {
        val a = ComicLibraryItem("a", "First", "")
        val b = ComicLibraryItem("b", "Second", "")
        store.addFavorites(listOf(a, b))
        store.recordProgress(a.copy(chapterId = "one", pageIndex = 3))
        store.recordProgress(a.copy(chapterId = "two", pageIndex = 7))
        val folder = store.createFolder("Named")
        store.transferFavorites(DEFAULT_COMIC_FOLDER, folder, setOf("a"), move = true)
        val copy = store.createFolder("Copy", folder)
        store.renameFolder(copy, "Renamed")
        store.removeFavorites(folder, setOf("a"))
        assertEquals(listOf("a"), store.folders().single { it.id == copy }.items.map { it.albumId })
        store.mergeFavorites(folder)
        store.deleteFolder(copy)
        val restored = ComicLibraryStore(preferences)
        assertEquals(setOf("a", "b"), restored.favorites().map { it.albumId }.toSet())
        assertEquals(2, restored.folders().single { it.id == folder }.items.size)
        assertEquals(3, restored.chapterProgress("a", "one")?.pageIndex)
        assertEquals(7, restored.chapterProgress("a", "two")?.pageIndex)
        assertTrue(restored.toggleFavorite(a).not())
        assertFalse(restored.isFavorite("a"))
        assertTrue(restored.folders().all { folderItem -> folderItem.items.none { it.albumId == "a" } })
    }

    @Test fun nativeFolderManagerCreatesRenamesAndCopiesSelectedComic() {
        store.addFavorites(listOf(ComicLibraryItem("a", "First", "")))
        compose.setContent { MaterialTheme { LocalLibraryManager(library = store, history = false, onBack = {}, onComic = {}) } }
        compose.onNodeWithContentDescription("新建收藏夹").performClick()
        compose.onNodeWithText("名称").performTextInput("Named")
        compose.onNodeWithText("保存").performClick()
        compose.onNodeWithContentDescription("收藏夹操作").performClick()
        compose.onNodeWithText("重命名").performClick()
        compose.onNodeWithText("名称").performTextReplacement("Named Changed")
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle { assertTrue(store.folders().any { it.name == "Named Changed" }) }
        compose.onNodeWithText("Named Changed").performClick()
        compose.onNodeWithText("默认收藏夹 · 1").performClick()
        compose.onNodeWithContentDescription("多选收藏").performClick()
        compose.onNodeWithText("First").performClick()
        compose.onNodeWithText("复制", substring = false).performClick()
        compose.onNodeWithText("Named Changed").performClick()
        compose.runOnIdle {
            assertEquals(1, store.folders().single { it.name == "Named Changed" }.items.size)
            assertEquals(1, store.folders().single { it.id == DEFAULT_COMIC_FOLDER }.items.size)
        }
    }

    @Test fun nativeHistoryManagerBatchDeletionAndClearLeaveFavoritesAlone() {
        val a = ComicLibraryItem("a", "First", "", chapterId = "one")
        val b = ComicLibraryItem("b", "Second", "", chapterId = "two")
        store.addFavorites(listOf(a))
        store.recordProgress(a.copy(pageIndex = 3))
        store.recordProgress(b.copy(pageIndex = 8))
        store.recordBrowse(a)
        store.recordBrowse(b)
        compose.setContent {
            MaterialTheme { LocalLibraryManager(library = store, history = true, includeVideos = false, onBack = {}, onComic = {}) }
        }
        compose.onNodeWithText("今天 · 2").assertExists()
        compose.onNodeWithContentDescription("多选历史").performClick()
        compose.onNodeWithText("First").performClick()
        compose.onNodeWithContentDescription("删除所选历史").performClick()
        compose.onNodeWithText("确认删除").performClick()
        compose.runOnIdle {
            assertEquals(listOf("b"), store.browseHistory().map { it.item.albumId })
            assertEquals(setOf("a", "b"), store.history().map { it.albumId }.toSet())
            assertEquals(3, store.chapterProgress("a", "one")?.pageIndex)
            assertEquals(8, store.chapterProgress("b", "two")?.pageIndex)
        }
        compose.onNodeWithContentDescription("清空本地历史").performClick()
        compose.onNodeWithText("确认删除").performClick()
        compose.runOnIdle {
            assertTrue(store.browseHistory().isEmpty())
            assertEquals(setOf("a", "b"), store.history().map { it.albumId }.toSet())
            assertEquals(3, store.chapterProgress("a", "one")?.pageIndex)
            assertEquals(8, store.chapterProgress("b", "two")?.pageIndex)
            assertEquals(listOf("a"), store.favorites().map { it.albumId })
        }
    }

    @Test fun comicBrowseHistoryShowsReturnVisitAndRetryDoesNotAddAnotherEvent() {
        val a = ComicLibraryItem("a", "First", "", chapterId = "one", pageIndex = 6)
        val b = ComicLibraryItem("b", "Second", "", chapterId = "two", pageIndex = 9)
        store.recordProgress(a)
        store.recordProgress(b)
        store.recordBrowse(a)
        store.recordBrowse(b)
        store.recordBrowse(a)

        compose.setContent {
            MaterialTheme {
                LocalLibraryManager(library = store, history = true, includeVideos = false, onBack = {}, onComic = {})
            }
        }
        compose.onNodeWithText("今天 · 3").assertExists()
        assertEquals(2, compose.onAllNodesWithText("First").fetchSemanticsNodes().size)
        compose.onNodeWithText("Second").assertExists()
        compose.runOnIdle {
            assertEquals(listOf("a", "b", "a"), store.browseHistory().map { it.item.albumId })
        }

        compose.onNodeWithContentDescription("多选历史").performClick()
        compose.onAllNodesWithText("First")[0].performClick()
        compose.onNodeWithContentDescription("删除所选历史").performClick()
        compose.onNodeWithText("确认删除").performClick()
        compose.runOnIdle {
            assertEquals(listOf("b", "a"), store.browseHistory().map { it.item.albumId })
            assertEquals(6, store.chapterProgress("a", "one")?.pageIndex)
            assertEquals(9, store.chapterProgress("b", "two")?.pageIndex)
        }

        store.recordBrowse(a)
        val visitBeforeRetry = store.browseHistory()
        val newestVisitId = visitBeforeRetry.first().eventId
        store.recordBrowse(a)
        val afterRetry = ComicLibraryStore(preferences).browseHistory()
        assertEquals(listOf("a", "b", "a"), afterRetry.map { it.item.albumId })
        assertEquals(newestVisitId, afterRetry.first().eventId)
        assertEquals(6, store.chapterProgress("a", "one")?.pageIndex)
        assertEquals(9, store.chapterProgress("b", "two")?.pageIndex)
    }

    @Test fun videoHistoryAddsTimesAndSupportsRemovalWithoutChangingStars() {
        val video = VideoLibrary(preferences)
        fun detail(id: String) = HanimeVideoDetail(id, "Video $id", null, null, null, null, emptyList(), emptyList())
        video.update(detail("one"), true)
        video.update(detail("two"), true)
        video.update(detail("one"), false)
        assertTrue(video.historyEntries().all { it.watchedAt > 0L })
        video.removeHistory(setOf("one"))
        assertEquals(listOf("two"), VideoLibrary(preferences).read(true).map { it.videoCode })
        video.clearHistory()
        assertTrue(video.read(true).isEmpty())
        assertEquals(listOf("one"), video.read(false).map { it.videoCode })
    }

    @Test fun chapterResumeKeepsIndependentPositionsAcrossReturningToAAndStoreRecreation() {
        val a = ComicLibraryItem("album", "Comic", "", chapterId = "A", pageIndex = 4)
        val b = a.copy(chapterId = "B", pageIndex = 9)
        store.recordProgress(a)
        store.recordProgress(b)
        assertEquals(4, store.chapterProgress("album", "A")?.pageIndex)
        assertEquals(9, store.chapterProgress("album", "B")?.pageIndex)

        store.recordProgress(a.copy(pageIndex = 6))
        val reopened = ComicLibraryStore(preferences)
        assertEquals(6, reopened.chapterProgress("album", "A")?.pageIndex)
        assertEquals(9, reopened.chapterProgress("album", "B")?.pageIndex)
    }

    @Test fun videoHistoryScreenGroupsByDateAndDeletesOnlySelectedLocalVideo() {
        val videoPreferences = context.getSharedPreferences("video_library", 0)
        savedVideoPreferences = listOf("history", "stars").associateWith {
            videoPreferences.getString(it, null)
        }
        videoPreferences.edit().remove("history").remove("stars").commit()
        val videos = VideoLibrary(videoPreferences)
        fun detail(id: String) = HanimeVideoDetail(id, "Video $id", null, null, null, null, emptyList(), emptyList())
        videos.update(detail("one"), history = true)
        videos.update(detail("two"), history = true)
        videos.update(detail("one"), history = false)

        compose.setContent {
            MaterialTheme {
                LocalLibraryManager(library = store, history = true, onBack = {}, onComic = {})
            }
        }
        compose.onNodeWithText("今天 · 2").assertExists()
        compose.onNodeWithText("Video one").assertExists()
        compose.onNodeWithText("Video two").assertExists()
        assertEquals(2, compose.onAllNodesWithText("视频 · ", substring = true).fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("多选历史").performClick()
        compose.onNodeWithText("Video one").performClick()
        compose.onNodeWithContentDescription("删除所选历史").performClick()
        compose.onNodeWithText("确认删除").performClick()

        compose.onNodeWithText("Video one").assertDoesNotExist()
        compose.onNodeWithText("Video two").assertExists()
        compose.runOnIdle {
            assertEquals(listOf("two"), VideoLibrary(videoPreferences).read(history = true).map { it.videoCode })
            assertEquals(listOf("one"), VideoLibrary(videoPreferences).read(history = false).map { it.videoCode })
        }

        compose.onNodeWithContentDescription("清空本地历史").performClick()
        compose.onNodeWithText("确认删除").performClick()
        compose.runOnIdle {
            assertTrue(VideoLibrary(videoPreferences).read(history = true).isEmpty())
            assertEquals(listOf("one"), VideoLibrary(videoPreferences).read(history = false).map { it.videoCode })
        }
    }
}
