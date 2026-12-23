package app.dualdeck.hanjm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.dualdeck.hanjm.data.HanimeRepository
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class HanimeAccountProfileUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun loginPasswordCanBeShownAndForgotPasswordUsesTheSiteResetPage() {
        val fixture = ProfileFixture()
        val websites = CopyOnWriteArrayList<String>()
        compose.setContent {
            MaterialTheme {
                HanimeAccountDialog(fixture.repository, null, {}, websites::add, {})
            }
        }

        compose.onNodeWithContentDescription("显示密码").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("隐藏密码").assertIsDisplayed()
        compose.onNodeWithContentDescription("隐藏密码").performClick()
        compose.onNodeWithContentDescription("显示密码").assertIsDisplayed()
        compose.onNodeWithText("忘记密码").performClick()

        compose.runOnIdle {
            assertEquals(listOf("https://hanime1.me/password/reset"), websites.toList())
        }
    }

    @Test
    fun signedInProfileShowsUpstreamDetailsAndAllPasswordFieldsCanBeShown() {
        val fixture = ProfileFixture()
        val websites = CopyOnWriteArrayList<String>()
        compose.setContent {
            MaterialTheme {
                HanimeAccountDialog(fixture.repository, "9", {}, websites::add, {})
            }
        }

        compose.waitUntil(20_000) {
            compose.onAllNodesWithText("订阅者 37 · 投稿 12").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithText("Fixture nickname")[0].assertIsDisplayed()
        compose.onNodeWithText("订阅者 37 · 投稿 12").assertIsDisplayed()
        compose.onNodeWithText("加入于 2024 年 5 月").assertExists()
        compose.onNodeWithTag("hanime_account_avatar").assertExists()

        compose.onNodeWithText("修改密码").performScrollTo().performClick()
        listOf("原密码", "新密码", "确认新密码").forEach { label ->
            compose.onNodeWithContentDescription("显示$label").performScrollTo().performClick()
            compose.onNodeWithContentDescription("隐藏$label").assertExists()
        }
        compose.onNodeWithText("忘记密码").performScrollTo().performClick()

        compose.runOnIdle {
            assertEquals(listOf("https://hanime1.me/password/reset"), websites.toList())
        }
    }

    private class ProfileFixture {
        private val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when (request.url.encodedPath) {
                "/" -> """<a id="user-modal-trigger" href="/user/9"></a>"""
                "/user/9/edit" -> """
                    <a id="user-modal-trigger" href="/user/9"></a>
                    <input name="_token" value="fixture-token">
                    <input name="name" value="Fixture nickname">
                    <input id="email" value="fixture@example.invalid">
                    <div class="profile-sub-stats-id">ID: 9</div>
                    <img id="playlist-avatar" src="/avatar/9.jpg">
                    <div class="profile-sub-stats-new-line">37 subscribers 12 videos</div>
                    <span id="user-modal-created">加入于 2024 年 5 月</span>
                """.trimIndent()
                else -> error("Unexpected fixture request: ${request.method} ${request.url}")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("Fixture").body(body.toResponseBody()).build()
        }.build()

        val repository = HanimeRepository(
            client = client,
            siteCookies = { "hanime1_session=fixture" }
        )
    }
}
