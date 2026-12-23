package app.dualdeck.hanjm.ui

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import app.dualdeck.hanjm.data.HanimeMutationResolution
import app.dualdeck.hanjm.data.HanimeMutationReview
import app.dualdeck.hanjm.data.HanimeMutationUncertainException
import app.dualdeck.hanjm.data.HanimeRepository
import app.dualdeck.hanjm.data.VideoShelf
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class HanimeAccountIntegrationTest {
    @get:Rule val rule = createComposeRule()

    @Test fun nativeLoginEditsTheProfileAndLogoutRequiresConfirmation() {
        val fixture = AccountFixture("801")
        val changes = CopyOnWriteArrayList<String?>()
        val websites = CopyOnWriteArrayList<String>()
        rule.setContent {
            HanimeAccountDialog(fixture.repository, null, {}, websites::add, changes::add)
        }
        rule.onNodeWithText("邮箱").performTextInput("fixture@example.invalid")
        rule.onNodeWithText("密码").performTextInput("fixture-password")
        rule.onNodeWithText("登录", useUnmergedTree = true).performClick()
        awaitText("昵称")
        rule.onNodeWithText("昵称").performTextReplacement("New nickname")
        rule.onNodeWithText("保存昵称").performClick()
        awaitText("昵称已更新")
        assertEquals("New nickname", fixture.name)
        assertEquals(1, fixture.writes.count { it == "POST /login" })
        assertEquals(1, fixture.writes.count { it == "POST /user/801" })
        rule.onNodeWithText("退出登录").performScrollTo().performClick()
        rule.onAllNodesWithText("取消").onLast().performClick()
        rule.onNodeWithText("昵称").assertExists()
        assertTrue(fixture.cookies.containsKey("hanime1_session"))
        rule.onNodeWithText("退出登录").performClick()
        rule.onAllNodesWithText("退出登录").onLast().performClick()
        awaitText("邮箱")
        assertFalse(fixture.cookies.containsKey("hanime1_session"))
        assertEquals(listOf("801", "801", null), changes.toList())
        assertTrue(websites.isEmpty())
    }

    @Test fun rejectedNativeLoginAndManualCookiesStayInsideTheAccountDialog() {
        val fixture = AccountFixture("802")
        val changes = CopyOnWriteArrayList<String?>()
        val websites = CopyOnWriteArrayList<String>()
        rule.setContent {
            HanimeAccountDialog(fixture.repository, null, {}, websites::add, changes::add)
        }
        rule.onNodeWithText("邮箱").performTextInput("fixture@example.invalid")
        rule.onNodeWithText("密码").performTextInput("wrong-password")
        rule.onNodeWithText("登录", useUnmergedTree = true).performClick()
        awaitText("站点请求失败（HTTP 422）")
        assertTrue(changes.isEmpty())
        assertEquals(1, fixture.writes.count { it == "POST /login" })
        rule.onNodeWithText("Cookie").performClick()
        rule.onNode(hasText("Cookie") and hasSetTextAction())
            .performTextInput("hanime1_session=manual")
        rule.onNodeWithText("登录", useUnmergedTree = true).performClick()
        awaitText("昵称")
        assertEquals(listOf("802"), changes.toList())
        assertTrue(websites.isEmpty())
    }

    @Test fun nativePlaylistShelfCreatesEditsRemovesEntriesAndDeletes() {
        val fixture = AccountFixture("803", signedIn = true)
        fixture.playlists["initial"] = "Original list" to "Original description"
        fixture.entries["initial"] = true
        val websites = CopyOnWriteArrayList<String>()
        rule.setContent {
            var selected by remember { mutableStateOf<String?>(null) }
            var title by remember { mutableStateOf("") }
            HanimeAccountShelf(
                repository = fixture.repository,
                initialOwner = "803",
                shelf = VideoShelf.PLAYLISTS,
                page = 1,
                playlistCode = selected,
                playlistTitle = title,
                grid = rememberLazyGridState(),
                modifier = Modifier,
                onBack = { selected = null; title = "" },
                onPage = {},
                onPlaylist = { selected = it.code; title = it.title },
                onTitle = { title = it },
                onWebsite = websites::add,
                onVideo = {}
            )
        }
        awaitText("Original list")
        rule.onNodeWithContentDescription("新建播放列表").performClick()
        rule.onNodeWithText("列表名称").performTextInput("Created list")
        rule.onNodeWithText("描述").performTextInput("Created description")
        rule.onNodeWithText("新建", useUnmergedTree = true).performClick()
        awaitText("Created list")
        assertEquals("Created list" to "Created description", fixture.playlists["created"])
        rule.onNodeWithText("Created list").performClick()
        awaitText("Video 91")
        rule.onNodeWithContentDescription("编辑播放列表").performClick()
        rule.onNodeWithText("列表名称").performTextReplacement("Edited list")
        rule.onNodeWithText("描述").performTextReplacement("Edited description")
        rule.onNodeWithText("保存", useUnmergedTree = true).performClick()
        awaitText("Edited list")
        assertEquals("Edited list" to "Edited description", fixture.playlists["created"])
        rule.onNodeWithContentDescription("移出播放列表").performClick()
        rule.onNodeWithText("取消").performClick()
        assertTrue(fixture.entries["created"] == true)
        rule.onNodeWithContentDescription("移出播放列表").performClick()
        rule.onNodeWithText("移除", useUnmergedTree = true).performClick()
        awaitText("暂无视频")
        assertFalse(fixture.entries["created"] == true)
        assertEquals(1, fixture.writes.count { it == "DELETE /playlist/items/55" })
        rule.onNodeWithContentDescription("编辑播放列表").performClick()
        rule.onNodeWithText("删除列表").performClick()
        rule.onAllNodesWithText("取消").onLast().performClick()
        assertTrue(fixture.playlists.containsKey("created"))
        rule.onNodeWithText("删除列表").performClick()
        rule.onNodeWithText("删除", useUnmergedTree = true).performClick()
        awaitText("Original list")
        rule.onNodeWithText("Edited list").assertDoesNotExist()
        assertFalse(fixture.playlists.containsKey("created"))
        assertTrue(fixture.playlists.containsKey("initial"))
        assertTrue(websites.isEmpty())
    }

    @Test fun uncertainPlaylistWriteMustBeCheckedBeforeTheEditorAllowsRetry() {
        var writes = 0
        var reviews = 0
        var saved = 0
        rule.setContent {
            HanimePlaylistEditor(
                title = "Original",
                description = "",
                existing = true,
                onDismiss = {},
                onSave = { _, _ ->
                    writes++
                    if (writes == 1) throw HanimeMutationUncertainException("Result not confirmed")
                },
                onReconcile = {
                    reviews++
                    listOf(HanimeMutationReview("804:playlist:test", "修改播放列表",
                        HanimeMutationResolution.NOT_APPLIED))
                },
                onSaved = { saved++ }
            )
        }
        rule.onNodeWithText("保存", useUnmergedTree = true).performClick()
        awaitText("Result not confirmed")
        rule.onNodeWithText("保存").assertIsNotEnabled()
        rule.onNodeWithText("列表名称").assertIsNotEnabled()
        assertEquals(1, writes)
        rule.onNodeWithText("核对操作结果").performClick()
        rule.waitUntil(5_000) { reviews == 1 }
        rule.waitForIdle()
        rule.onNodeWithText("保存").assertIsEnabled().performClick()
        rule.waitUntil(5_000) { saved == 1 }
        assertEquals(2, writes)
        assertEquals(1, reviews)
    }

    private fun awaitText(value: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private class AccountFixture(private val owner: String, signedIn: Boolean = false) {
        val cookies = ConcurrentHashMap<String, String>().apply {
            if (signedIn) put("hanime1_session", "fixture")
        }
        val writes = CopyOnWriteArrayList<String>()
        val playlists = ConcurrentHashMap<String, Pair<String, String>>()
        val entries = ConcurrentHashMap<String, Boolean>()
        @Volatile var name = "Fixture nickname"
        private val identity get() = """<a id="user-modal-trigger" href="/user/$owner"></a>"""
        private val token = """<input name="_token" value="fixture-token">"""
        private val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.method != "GET") writes += "${request.method} ${request.url.encodedPath}"
            val values = (request.body as? FormBody)?.let { form ->
                (0 until form.size).associate { form.name(it) to form.value(it) }
            }.orEmpty()
            val response = when (request.url.encodedPath) {
                "/login" -> if (request.method == "GET") response(request, token)
                    else if (values["password"] != "fixture-password") response(request, "Rejected", 422)
                    else response(request, "", 302, location = "/",
                        cookie = "hanime1_session=fixture; Path=/; Secure; HttpOnly")
                "/" -> response(request, if (cookies.containsKey("hanime1_session")) identity else "")
                "/user/$owner/edit" -> response(request,
                    """$identity$token<input name="name" value="$name">
                        <input name="email" value="fixture@example.invalid">""")
                "/user/$owner" -> {
                    check(values["_token"] == "fixture-token" && values["type"] == "profile")
                    name = values.getValue("name")
                    response(request, "", 302, location = "/user/$owner/edit")
                }
                "/user/$owner/playlists" -> response(request, identity + token +
                    playlists.entries.sortedBy { it.key }.joinToString("") { (code, details) ->
                        """<div class="user-tab-item-wrapper">
                            <a class="video-link" href="/playlist?list=$code"></a>
                            <div class="title">${details.first}</div></div>"""
                    })
                "/createPlaylist" -> {
                    check(values["_token"] == "fixture-token")
                    playlists["created"] = values.getValue("playlist-title") to values.getValue("playlist-description")
                    entries["created"] = true
                    response(request, "ok")
                }
                "/playlist" -> {
                    val code = checkNotNull(request.url.queryParameter("list"))
                    val details = checkNotNull(playlists[code])
                    val card = if (entries[code] == true) """
                        <div id="playlist-item-55" class="user-tab-item-wrapper">
                            <a href="/watch?v=91"><img src="/fixture.jpg"><h4 class="video-title">Video 91</h4></a>
                        </div>""" else ""
                    response(request, """$identity$token<input name="playlist-title" value="${details.first}">
                        <p class="playlist-description">${details.second}</p>
                        <div class="playlist-video-list">$card</div>""")
                }
                "/playlist/created" -> {
                    check(values["_method"] == "PUT")
                    if (values["playlist-delete"] == "on") {
                        playlists.remove("created")
                        entries.remove("created")
                    } else playlists["created"] =
                        values.getValue("playlist-title") to values.getValue("playlist-description")
                    response(request, "", 302, location = "/user/$owner/playlists")
                }
                "/playlist/items/55" -> {
                    check(request.method == "DELETE")
                    entries["created"] = false
                    response(request, """{"success":true}""")
                }
                else -> error("Unexpected fixture request: ${request.method} ${request.url}")
            }
            response
        }.build()
        val repository = HanimeRepository(
            client,
            writeCookie = { _, value ->
                val key = value.substringBefore('=')
                if ("Max-Age=0" in value) cookies.remove(key)
                else cookies[key] = value.substringAfter('=').substringBefore(';')
            },
            siteCookies = { cookies.entries.joinToString("; ") { "${it.key}=${it.value}" } }
        )

        private fun response(
            request: Request, body: String, code: Int = 200,
            location: String? = null, cookie: String? = null
        ): Response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(code).message("Fixture")
            .apply {
                location?.let { header("Location", it) }
                cookie?.let { header("Set-Cookie", it) }
            }.body(body.toResponseBody()).build()
    }
}
