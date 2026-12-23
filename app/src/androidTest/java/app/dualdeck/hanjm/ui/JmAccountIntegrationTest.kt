package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.dualdeck.hanjm.data.*
import io.github.jukomu.jmcomic.api.enums.FavoriteFolderType
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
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

    private class FakeAccount : JmAccount {
        override val member = MutableStateFlow<JmMember?>(null)
        var state = Reaction(false, false)
        var writes = 0
        var fail = false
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
            if (page == 2) return JmShelf(listOf(ComicSummary("8", "Second page", listOf("Artist"), emptyList(), "")),
                mapOf("2" to "分组"), false)
            val title = if (history) "Past item" else if (folder == "2") "Folder item" else "All"
            return JmShelf(listOf(ComicSummary("7", title, emptyList(), emptyList(), "")),
                mapOf("2" to "分组"), !history && folder == "0")
        }
        override suspend fun editFolder(owner: JmMember, type: FavoriteFolderType, folder: String,
            name: String, album: String) = Unit
    }
}
