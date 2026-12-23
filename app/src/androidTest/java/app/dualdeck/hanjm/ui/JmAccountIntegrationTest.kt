package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.dualdeck.hanjm.data.*
import io.github.jukomu.jmcomic.api.enums.FavoriteFolderType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class JmAccountIntegrationTest {
    @get:Rule val rule = createComposeRule()
    private val fake = FakeAccount()

    @Test fun encryptedLoginRequiresOptInAndLogoutPreventsRestore() = kotlinx.coroutines.runBlocking {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        fun newLogin() = JmLogin(context, fake, "fixture_login")
        val login = newLogin()
        login.clear()
        try {
            login.signIn("test", "fixture", false)
            fake.member.value = null
            newLogin().restore()
            assertEquals(null, fake.member.value)
            login.signIn("test", "fixture", true)
            fake.member.value = null
            val restored = newLogin()
            assertEquals(true, restored.restore())
            assertEquals("test", fake.member.value?.name)
            context.getSharedPreferences("fixture_login_settings", 0).edit()
                .putBoolean("remember", false).putBoolean("changedInReader", true).apply()
            assertEquals(true, restored.restore())
            assertEquals(null, fake.member.value)
            login.signIn("test", "fixture", true)
            restored.signOut()
            newLogin().restore()
            assertEquals(null, fake.member.value)
            assertEquals(false, login.saved)
        } finally {
            login.clear()
        }
    }

    @Test fun cloudSearchScansLaterPagesAndResetsWhenFolderChanges() {
        fake.member.value = JmMember("sample")
        rule.setContent { JmAccountScreen(fake) {} }
        rule.onNodeWithContentDescription("搜索云收藏").performClick()
        rule.onNodeWithTag("jm-shelf-search").performTextInput("artist")
        rule.onNodeWithContentDescription("查找收藏").performClick()
        rule.onNodeWithText("Second page").assertIsDisplayed()
        rule.onNodeWithText("All").assertDoesNotExist()
        rule.onNodeWithText("分组").performClick()
        rule.onNodeWithText("Folder item").assertIsDisplayed()
        rule.onNodeWithTag("jm-shelf-search").assertDoesNotExist()
    }

    @Test fun cloudFolderManagementCreatesRenamesMovesAndDeletes() {
        fake.member.value = JmMember("sample")
        rule.setContent { MaterialTheme { JmAccountScreen(fake) {} } }

        rule.onNodeWithContentDescription("管理收藏夹").performClick()
        rule.onNodeWithText("新建").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("ToRead")
        rule.onNodeWithText("保存").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithText("ToRead").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("ToRead", fake.folderNames["3"])

        rule.onNode(
            hasText("移动到收藏夹") and hasAnyAncestor(hasTestTag("jm-favorite-7"))
        ).performClick()
        rule.onNode(hasText("ToRead") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(3_000) {
            "7" in fake.folderItems["3"].orEmpty() && "7" !in fake.folderItems["0"].orEmpty()
        }
        rule.onNodeWithText("All").assertDoesNotExist()
        rule.onNodeWithText("ToRead").performClick()
        rule.onNodeWithText("ToRead").assertIsSelected()
        rule.onNodeWithText("All").assertIsDisplayed()

        rule.onNodeWithContentDescription("管理收藏夹").performClick()
        rule.onNodeWithText("重命名").performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("Later")
        rule.onNodeWithText("保存").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithText("Later").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("Later", fake.folderNames["3"])
        assertEquals(listOf("7"), fake.folderItems["3"])

        rule.onNodeWithContentDescription("管理收藏夹").performClick()
        rule.onNodeWithText("删除").performClick()
        rule.onNodeWithText("删除").performClick()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithText("Later").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(false, fake.folderNames.containsKey("3"))
        assertEquals(false, fake.folderItems.containsKey("3"))
        rule.onNodeWithText("全部").assertIsSelected()
    }

    @Test fun feedToLoginFavoriteAndBack() {
        val item = ComicSummary("7", "Test book", listOf("Author"), listOf("Art"), "")
        val detail = ComicDetail("7", item.title, "Description", item.authors, item.tags, "",
            listOf(ChapterSummary("8", "First", 1)))
        val retained = ComicRetainedState().also { it.album.value = detail }
        val discovery = DiscoveryState()
        val request = mutableStateOf<FeedOpenRequest.Comic?>(null)
        val inComic = mutableStateOf(false)
        rule.setContent {
            val holder = rememberSaveableStateHolder()
            if (inComic.value) {
                ComicScreen(retained, account = fake, openRequest = request.value,
                    onOpenRequestHandled = { request.value = null }, onReturnToFeed = { inComic.value = false })
            } else holder.SaveableStateProvider("feed") {
                MixedFeedScreen(retained = discovery, onOpenVideo = {}, onOpenComic = {
                    request.value = FeedOpenRequest.Comic(1, it)
                    inComic.value = true
                }, videoSearch = { _, _ -> HanimeSearchPage(emptyList(), 1) },
                    comicSearch = { _, _ -> ComicSearchPage(listOf(item), 1, 1) })
            }
        }
        rule.filterBy("jmcomic-tag:Art")
        rule.onNodeWithText("Test book").performClick()
        rule.onNodeWithText("登录 JM").performClick()
        rule.onNodeWithTag("jm-name").performTextInput("sample")
        rule.onNodeWithTag("jm-password").performTextInput("example")
        rule.onNodeWithText("登录").performClick()
        rule.onNodeWithText("First").assertIsDisplayed()
        rule.onNodeWithContentDescription("加入云收藏").performClick()
        rule.onNodeWithContentDescription("取消云收藏").assertIsDisplayed()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.filterBy("jmcomic-tag:Art", checkOnly = true)
        rule.onNodeWithText("Test book").assertIsDisplayed()
        assertEquals(1, fake.writes)
    }

    @Test fun loginFolderHistoryAndLogout() {
        var opened: String? = null
        rule.setContent { MaterialTheme { JmAccountScreen(fake) { opened = it.id } } }
        rule.onNodeWithTag("jm-name").performTextInput("sample")
        rule.onNodeWithTag("jm-password").performTextInput("example")
        rule.onNodeWithText("登录").performClick()
        rule.onNodeWithText("sample").assertIsDisplayed()
        rule.onNodeWithText("分组").performClick()
        rule.onNodeWithText("Folder item").performClick()
        assertEquals("7", opened)
        rule.onNodeWithText("云历史").performClick()
        rule.onNodeWithText("Past item").assertIsDisplayed()
        rule.onNodeWithText("退出登录").performClick()
        rule.onNodeWithTag("jm-password").assertTextEquals("密码", "")
        rule.onNodeWithText("Past item").assertDoesNotExist()
    }

    @Test fun cloudToggleFailureRequiresReadBeforeNextWrite() {
        fake.member.value = JmMember("sample")
        rule.setContent { MaterialTheme { Row { JmActions("7", {}, fake) } } }
        rule.onNodeWithContentDescription("加入云收藏").performClick()
        rule.onNodeWithContentDescription("取消云收藏").assertIsDisplayed()
        fake.fail = true
        rule.onNodeWithContentDescription("取消云收藏").performClick()
        rule.onNodeWithText("重查收藏").performClick()
        rule.onNodeWithContentDescription("取消云收藏").assertIsDisplayed()
        assertEquals(2, fake.writes)
        rule.runOnIdle { fake.member.value = JmMember("second"); fake.state = Reaction(false, false) }
        rule.onNodeWithContentDescription("加入云收藏").assertIsDisplayed()
    }

    @Test fun cloudFavoritesSupportWholeFolderBatchMoveAndPerItemFailures() {
        fake.member.value = JmMember("sample")
        rule.setContent { MaterialTheme { JmAccountScreen(fake) {} } }
        rule.onNodeWithContentDescription("多选收藏").performClick()
        rule.onNodeWithText("全选").performClick()
        rule.waitUntil(3000) { rule.onAllNodesWithText("2 项").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("移动").performClick()
        rule.onNodeWithTag("jm-move-target-2").performClick()
        rule.waitUntil(3000) {
            rule.onAllNodesWithText("完成 1 项，失败 1 项").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Second page：模拟移动失败").assertIsDisplayed()
        assertEquals(listOf("7:0->2", "8:0->2"), fake.moves)
        assertEquals(listOf("8"), fake.folderItems["0"])
        assertEquals(listOf("7"), fake.folderItems["2"])
    }

    @Test fun cloudFavoriteRemovalRequiresConfirmationAndDoesNotRetryUncertainItem() {
        fake.member.value = JmMember("sample")
        fake.failRemovalFor = "7"
        rule.setContent { MaterialTheme { JmAccountScreen(fake) {} } }
        rule.onNodeWithContentDescription("多选收藏").performClick()
        rule.onNodeWithTag("jm-select-7").performClick()
        rule.onNodeWithText("取消收藏").performClick()
        rule.onNodeWithText("保留").assertIsDisplayed()
        assertEquals(0, fake.removals.size)
        rule.onNodeWithText("确认取消收藏").performClick()
        rule.waitUntil(3000) {
            rule.onAllNodesWithText("完成 0 项，失败 1 项").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("All：模拟取消失败").assertIsDisplayed()
        assertEquals(listOf("7:0"), fake.removals)
        assertEquals(listOf("7", "8"), fake.folderItems["0"])
    }

    @Test fun cloudFavoriteBatchCanSaveToTheLocalBookshelf() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val library = ComicLibraryStore(context.getSharedPreferences("dual_deck_preferences", 0))
        val wasSaved = library.isFavorite("7")
        fake.member.value = JmMember("sample")
        try {
            rule.setContent { MaterialTheme { JmAccountScreen(fake) {} } }
            rule.onNodeWithContentDescription("多选收藏").performClick()
            rule.onNodeWithTag("jm-select-7").performClick()
            rule.onNodeWithText("加入书架").performClick()
            rule.waitUntil(3000) {
                rule.onAllNodesWithText("完成 1 项，失败 0 项").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(true, library.isFavorite("7"))
        } finally {
            if (!wasSaved && library.isFavorite("7")) {
                library.toggleFavorite(ComicLibraryItem("7", "All", ""))
            }
        }
    }

    @Test fun selectedCloudFavoriteAddsEveryChapterToTheRealDownloadQueue() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val library = OfflineLibrary.get(context)
        val suffix = kotlin.math.abs(System.nanoTime() % 1_000_000).toString().padStart(6, '0')
        val prefix = "${System.currentTimeMillis()}$suffix"
        val chapterIds = listOf("${prefix}1", "${prefix}2")
        val pageGate = CompletableDeferred<Unit>()
        val albumRequests = CopyOnWriteArrayList<String>()
        val pageRequests = CopyOnWriteArrayList<String>()
        val previousAlbum = RepositoryDebugFixtures.comicAlbum
        val previousChapterImages = RepositoryDebugFixtures.comicChapterImages
        check(chapterIds.none { id -> library.chapters.value.any { it.id == id } })
        fake.member.value = JmMember("sample")
        RepositoryDebugFixtures.comicAlbum = { id ->
            albumRequests += id
            check(id == "7")
            ComicDetail(
                id = id,
                title = "All",
                description = "",
                authors = listOf("Artist"),
                tags = listOf("Art"),
                coverUrl = "",
                chapters = listOf(
                    ChapterSummary(chapterIds[0], "First chapter", 1),
                    ChapterSummary(chapterIds[1], "Second chapter", 2)
                )
            )
        }
        RepositoryDebugFixtures.comicChapterImages = { chapterId ->
            pageRequests += chapterId
            pageGate.await()
            emptyList()
        }
        try {
            rule.setContent { MaterialTheme { JmAccountScreen(fake) {} } }
            rule.onNodeWithContentDescription("多选收藏").performClick()
            rule.onNodeWithTag("jm-select-7").performClick()
            rule.onNodeWithText("下载").performClick()
            rule.onNodeWithText("加入下载").performClick()

            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("完成 1 项，失败 0 项")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("所选作品已全部处理。").assertIsDisplayed()
            rule.waitUntil(5_000) {
                chapterIds.all { id -> library.chapters.value.any { it.id == id } }
            }

            assertEquals(listOf("7"), albumRequests.toList())
            assertEquals(chapterIds.toSet(), library.chapters.value
                .filter { it.id in chapterIds }.map { it.id }.toSet())
            chapterIds.forEachIndexed { index, id ->
                val queued = library.chapters.value.single { it.id == id }
                assertEquals("7", queued.albumId)
                assertEquals("All", queued.albumTitle)
                assertEquals(if (index == 0) "First chapter" else "Second chapter", queued.chapterTitle)
                assertEquals(index + 1, queued.sortOrder)
            }
            rule.waitUntil(5_000) { pageRequests.isNotEmpty() }
            assertTrue(pageRequests.single() in chapterIds)
        } finally {
            pageGate.cancel()
            rule.runOnIdle {
                chapterIds.forEach { id ->
                    library.chapters.value.firstOrNull { it.id == id }?.let(library::remove)
                }
            }
            rule.waitUntil(5_000) {
                chapterIds.none { id -> library.chapters.value.any { it.id == id } }
            }
            RepositoryDebugFixtures.comicAlbum = previousAlbum
            RepositoryDebugFixtures.comicChapterImages = previousChapterImages
            fake.member.value = null
        }
    }

    @Test fun batchActionsKeepCloudIdentityAndReportLocalSaveDownloadResults() =
        kotlinx.coroutines.runBlocking {
            val owner = JmMember("sample")
            fake.member.value = owner
            val items = listOf(
                ComicSummary("7", "All", emptyList(), emptyList(), ""),
                ComicSummary("8", "Second page", emptyList(), emptyList(), "")
            )
            val saved = mutableListOf<String>()
            val saveResult = executeJmFavoriteBatch(
                fake, owner, items, JmFavoriteBatchAction.SAVE_LOCAL, "0",
                saveLocal = { saved += it.id }
            )
            assertEquals(listOf("7", "8"), saved)
            assertEquals(2, saveResult.succeeded)

            val downloaded = mutableListOf<String>()
            val downloadResult = executeJmFavoriteBatch(
                fake, owner, items, JmFavoriteBatchAction.DOWNLOAD, "0",
                download = {
                    downloaded += it.id
                    if (it.id == "8") error("模拟下载失败")
                }
            )
            assertEquals(listOf("7", "8"), downloaded)
            assertEquals(1, downloadResult.succeeded)
            assertEquals("Second page", downloadResult.failures.single().comic.title)
            assertEquals("模拟下载失败", downloadResult.failures.single().reason)

            fake.member.value = owner
            fake.switchAccountAfterRemoval = true
            val removeResult = executeJmFavoriteBatch(
                fake, owner, items, JmFavoriteBatchAction.REMOVE, "0"
            )
            assertEquals(1, removeResult.succeeded)
            assertEquals("账号已切换，未执行", removeResult.failures.single().reason)
            assertEquals(listOf("8"), fake.folderItems["0"])
        }

    private class FakeAccount : JmAccount {
        override val member = MutableStateFlow<JmMember?>(null)
        var state = Reaction(false, false)
        var writes = 0
        var fail = false
        var failMoveFor: String? = "8"
        var failRemovalFor: String? = null
        var switchAccountAfterRemoval = false
        val moves = mutableListOf<String>()
        val removals = mutableListOf<String>()
        val folderNames = linkedMapOf("2" to "分组")
        val folderItems = linkedMapOf(
            "0" to mutableListOf("7", "8"),
            "2" to mutableListOf("7")
        )
        override suspend fun signIn(name: String, password: String) { member.value = JmMember(name) }
        override suspend fun signOut() { member.value = null }
        override suspend fun reaction(owner: JmMember, album: String) = state
        override suspend fun toggle(owner: JmMember, album: String, expected: Reaction, favorite: Boolean): Reaction {
            writes++
            check(!fail)
            state = state.copy(favorite = !state.favorite)
            return state
        }
        override suspend fun shelf(owner: JmMember, folder: String, page: Int, history: Boolean): JmShelf {
            check(member.value === owner) { "账号已切换" }
            require(page > 0)
            if (history) return JmShelf(
                if (page == 1) listOf(ComicSummary("7", "Past item", emptyList(), emptyList(), ""))
                else emptyList(),
                emptyMap(),
                false
            )
            val items = folderItems[folder].orEmpty()
            val comics = items.drop(page - 1).take(1).map { id ->
                if (id == "8") ComicSummary(id, "Second page", listOf("Artist"), emptyList(), "")
                else ComicSummary(id, if (folder == "2") "Folder item" else "All", emptyList(), emptyList(), "")
            }
            return JmShelf(comics, folderNames.toMap(), page < items.size)
        }
        override suspend fun editFolder(owner: JmMember, type: FavoriteFolderType, folder: String,
            name: String, album: String) {
            check(member.value === owner) { "账号已切换" }
            when (type) {
                FavoriteFolderType.ADD -> {
                    require(name.isNotBlank())
                    val id = ((folderItems.keys.mapNotNull(String::toIntOrNull).maxOrNull() ?: 0) + 1).toString()
                    folderNames[id] = name.trim()
                    folderItems[id] = mutableListOf()
                }
                FavoriteFolderType.EDIT -> {
                    check(folder in folderNames)
                    require(name.isNotBlank())
                    folderNames[folder] = name.trim()
                }
                FavoriteFolderType.DELETE -> {
                    check(folderNames.remove(folder) != null)
                    folderItems.remove(folder)
                }
                FavoriteFolderType.MOVE -> {
                    check(folder in folderNames)
                    if (failMoveFor == album) error("模拟移动失败")
                    folderItems.values.forEach { it.remove(album) }
                    checkNotNull(folderItems[folder]).add(album)
                }
            }
        }
        override suspend fun removeFavorite(owner: JmMember, folder: String, album: String) {
            check(member.value === owner) { "账号已切换" }
            removals += "$album:$folder"
            if (failRemovalFor == album) error("模拟取消失败")
            checkNotNull(folderItems[folder]).remove(album)
            if (switchAccountAfterRemoval) {
                switchAccountAfterRemoval = false
                member.value = JmMember("other")
            }
        }
        override suspend fun moveFavorite(
            owner: JmMember, sourceFolder: String, targetFolder: String, album: String
        ) {
            check(member.value === owner) { "账号已切换" }
            moves += "$album:$sourceFolder->$targetFolder"
            if (failMoveFor == album) error("模拟移动失败")
            val source = checkNotNull(folderItems[sourceFolder])
            val target = checkNotNull(folderItems[targetFolder])
            check(source.remove(album))
            if (album !in target) target.add(album)
        }
    }
}
