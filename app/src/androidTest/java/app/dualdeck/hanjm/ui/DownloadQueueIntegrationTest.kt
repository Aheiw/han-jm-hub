package app.dualdeck.hanjm.ui

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.media3.database.DatabaseProvider
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.*
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class DownloadQueueIntegrationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun titleSortingUsesDisplayedTitlesRatherThanContentIds() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runId = UUID.randomUUID().toString().replace("-", "")
        val fixture = QueueContext(context, runId)
        val chapters = listOf(
            LocalChapter("97000000001", "Zulu", 1, 0, Transfer.PAUSED),
            LocalChapter("97000000002", "Alpha", 1, 0, Transfer.PAUSED)
        )
        fixture.getSharedPreferences("download_queue_settings", 0).edit()
            .putString("sort", DownloadQueueSort.TITLE.name)
            .putBoolean("descending", false).commit()
        val databaseName = "queue-title-sort-$runId.db"
        val library = OfflineLibrary(fixture,
            videoCacheDirectory = File(fixture.cacheDir, "videos"),
            databaseProvider = QueueDatabase(context, databaseName))
        fun assertBefore(first: String, second: String) {
            val firstBounds = compose.onNodeWithText(first).fetchSemanticsNode().boundsInRoot
            val secondBounds = compose.onNodeWithText(second).fetchSemanticsNode().boundsInRoot
            assertTrue("$first should appear before $second",
                firstBounds.top < secondBounds.top ||
                    (firstBounds.top == secondBounds.top && firstBounds.left < secondBounds.left))
        }
        try {
            compose.setContent {
                CompositionLocalProvider(LocalContext provides fixture) {
                    MaterialTheme {
                        DownloadQueue(library, chapters, emptyList(), emptyMap(),
                            openComic = {}, openVideo = {},
                            requestDelete = { it() }, extraControls = {})
                    }
                }
            }
            compose.onNodeWithText("Alpha").assertIsDisplayed()
            compose.onNodeWithText("Zulu").assertIsDisplayed()
            assertBefore("Alpha", "Zulu")
            compose.onNodeWithContentDescription("切换降序").performClick()
            assertBefore("Zulu", "Alpha")
        } finally {
            instrumentation.runOnMainSync { library.releaseForTests() }
            fixture.clean()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun failedLocalFileRestoreShowsReasonAndDoesNotOpenReader() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runId = UUID.randomUUID().toString().replace("-", "")
        val fixture = QueueContext(context, runId)
        val local = LocalChapter("archive-$runId", "Damaged archive", 1, 1,
            Transfer.COMPLETE, localDocument = true)
        fixture.getSharedPreferences("offline_local_documents", 0).edit()
            .putString(local.id, local.encode()).commit()
        val databaseName = "queue-local-file-$runId.db"
        val library = OfflineLibrary(fixture, videoCacheDirectory = File(fixture.cacheDir, "videos"),
            databaseProvider = QueueDatabase(context, databaseName))
        var opened = false
        try {
            compose.setContent {
                val chapters by library.chapters.collectAsState()
                MaterialTheme {
                    DownloadQueue(library, chapters, emptyList(), emptyMap(),
                        openComic = { opened = true }, openVideo = {},
                        requestDelete = { it() }, extraControls = {})
                }
            }
            compose.onNodeWithText("本地文件 1").performClick()
            compose.onNodeWithText(local.title).performClick()
            compose.onNodeWithText("文件缺失或损坏，无法打开；请检查文件完整性。")
                .assertIsDisplayed()
            compose.runOnIdle { assertFalse(opened) }
            assertTrue(library.chapters.value.isEmpty())
        } finally {
            instrumentation.runOnMainSync { library.releaseForTests() }
            context.stopService(android.content.Intent(context, TransferService::class.java))
            fixture.clean()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun searchStatusSelectionAndIndependentGroupsStayNative() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runId = UUID.randomUUID().toString()
        val fixture = QueueContext(context, runId)
        val first = LocalChapter("97000000001", "Alpha", 2, 2, Transfer.COMPLETE)
        val paused = LocalChapter("97000000002", "Beta", 2, 0, Transfer.PAUSED)
        val failed = LocalChapter("97000000003", "Gamma", 2, 0, Transfer.FAILED)
        val preferences = fixture.getSharedPreferences("offline_chapters", 0)
        preferences.edit().apply {
            listOf(first, paused, failed).forEach { putString(it.id, it.encode()) }
        }.commit()
        val databaseName = "queue-test-$runId.db"
        val database = QueueDatabase(context, databaseName)
        val library = OfflineLibrary(fixture, videoCacheDirectory = File(fixture.cacheDir, "videos"),
            databaseProvider = database, pages = { listOf(suspend { awaitCancellation() }) })
        try {
            compose.setContent {
                CompositionLocalProvider(LocalContext provides fixture) {
                    val chapters by library.chapters.collectAsState()
                    MaterialTheme {
                        DownloadQueue(library, chapters, emptyList(), emptyMap(),
                            openComic = {}, openVideo = {}, requestDelete = { it() }, extraControls = {})
                    }
                }
            }
            compose.onNodeWithText("Alpha").assertIsDisplayed()
            compose.onNodeWithContentDescription("搜索下载").performClick()
            compose.onNodeWithText("搜索下载").performTextInput("Beta")
            compose.onNode(hasText("Beta") and !hasSetTextAction()).assertIsDisplayed()
            compose.onNodeWithText("Alpha").assertDoesNotExist()
            compose.onNodeWithContentDescription("清空下载搜索").performClick()
            compose.onAllNodesWithText("已暂停 1").onFirst().performClick()
            compose.onNodeWithText("Alpha").assertDoesNotExist()
            compose.onNodeWithContentDescription("多选下载任务").performClick()
            compose.onNodeWithContentDescription("全选当前下载").performClick()
            compose.onNodeWithContentDescription("继续所选下载").performClick()
            compose.waitUntil(5_000) { library.chapters.value.any {
                it.id == paused.id && it.state == Transfer.ACTIVE
            } }
            compose.onNodeWithContentDescription("暂停所选下载").performClick()
            compose.waitUntil(5_000) { library.chapters.value.any {
                it.id == paused.id && it.state == Transfer.PAUSED
            } }
            compose.onNodeWithContentDescription("退出下载多选").performClick()
            compose.onNodeWithContentDescription("管理视频分组").performClick()
            compose.onNodeWithText("新分组名称").performTextInput("Private")
            compose.onNodeWithContentDescription("创建视频分组").performClick()
            assertEquals("Private", library.videoGroupCatalog.value.single().name)
            compose.onNodeWithContentDescription("折叠视频分组").performClick()
            assertTrue(library.videoGroupCatalog.value.single().collapsed)
            compose.onNodeWithContentDescription("重命名视频分组").performClick()
            compose.onNodeWithText("分组名称").performTextReplacement("New name")
            compose.onNodeWithText("保存").performClick()
            assertEquals("New name", library.videoGroupCatalog.value.single().name)
            compose.onNodeWithContentDescription("删除视频分组").performClick()
            compose.onNodeWithText("删除分组").performClick()
            assertTrue(library.videoGroupCatalog.value.isEmpty())
            compose.onNodeWithText("完成").performClick()
        } finally {
            instrumentation.runOnMainSync {
                library.pauseAll()
                library.releaseForTests()
            }
            context.stopService(android.content.Intent(context, TransferService::class.java))
            fixture.clean()
            context.deleteDatabase(databaseName)
        }
    }

    private class QueueContext(base: Context, runId: String) : ContextWrapper(base) {
        private val prefix = "download_queue_$runId"
        private val root = File(base.cacheDir, prefix)
        private val preferences = mutableSetOf<String>()
        override fun getApplicationContext(): Context = this
        override fun getFilesDir() = File(root, "files").apply { mkdirs() }
        override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences {
            val key = "${prefix}_$name"
            preferences += key
            return baseContext.getSharedPreferences(key, mode)
        }
        fun clean() {
            preferences.forEach { baseContext.deleteSharedPreferences(it) }
            root.deleteRecursively()
        }
    }

    private class QueueDatabase(context: Context, name: String) :
        SQLiteOpenHelper(context, name, null, 1), DatabaseProvider {
        override fun onCreate(db: SQLiteDatabase) = Unit
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
