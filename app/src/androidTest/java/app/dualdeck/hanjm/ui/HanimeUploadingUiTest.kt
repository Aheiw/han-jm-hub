package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.dualdeck.hanjm.data.HanimeRepository
import app.dualdeck.hanjm.data.HanimeVideoItem
import app.dualdeck.hanjm.data.VideoShelf
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HanimeUploadingUiTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun pendingUploadCardsShowStatusAndOnlyAvailablePreviewEntersVideoRoute() {
        val opened = CopyOnWriteArrayList<HanimeVideoItem>()
        val repository = repository()
        rule.setContent {
            HanimeAccountShelf(
                repository = repository,
                initialOwner = "805",
                shelf = VideoShelf.UPLOADING,
                page = 1,
                playlistCode = null,
                playlistTitle = "",
                grid = rememberLazyGridState(),
                modifier = Modifier.fillMaxSize(),
                onBack = {},
                onPage = {},
                onPlaylist = {},
                onTitle = {},
                onWebsite = {},
                onVideo = { opened.add(it) }
            )
        }

        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("Playable upload").fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithText("Unavailable upload").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("排队中").assertIsDisplayed()
        rule.onNodeWithText("待处理").assertIsDisplayed()
        rule.onNodeWithText("暂不可预览").assertIsNotEnabled()

        rule.onNodeWithText("Playable upload").assertIsDisplayed()
        rule.onNodeWithText("预览").performClick()
        rule.waitUntil(5_000) { opened.isNotEmpty() }
        assertEquals("501", opened.single().videoCode)
        assertEquals(
            "https://t33.cdn2020.com/files/pending.mp4?token=fixture",
            opened.single().remoteVideoUrl
        )
    }

    private fun repository() = HanimeRepository(
        client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when (request.url.encodedPath) {
                "/user/805/uploading" -> uploadingPage
                else -> ""
            }
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .message("OK")
                .code(200)
                .body(body.toResponseBody())
                .build()
        }.build(),
        writeCookie = { _, _ -> },
        siteCookies = { "hanime1_session=fixture" }
    )

    private companion object {
        val uploadingPage = """
            <a id="user-modal-trigger" href="/user/805"></a>
            <div class="user-tab-item-wrapper" id="user-tab-item-501">
              <div class="video-item-container">
                <a class="video-link" href="https://t33.cdn2020.com/files/pending.mp4?token=fixture">
                  <img class="main-thumb" src="/pending.jpg">
                </a>
                <div class="title">Playable upload</div>
                <div class="duration">02:30</div>
                <div class="subtitle">Creator • 1min ago</div>
                <div class="stats-container"><div class="stat-item">排隊</div></div>
              </div>
            </div>
            <div class="user-tab-item-wrapper" id="user-tab-item-502">
              <div class="video-item-container">
                <a class="video-link" href="https://127.0.0.1/private.mp4">
                  <img class="main-thumb" src="/private.jpg">
                </a>
                <div class="title">Unavailable upload</div>
                <div class="duration">01:00</div>
                <div class="subtitle">Creator • 2min ago</div>
                <div class="stats-container"><div class="stat-item">待處理</div></div>
              </div>
            </div>
            <input id="skip-page-input" oninput="validateNumberInput(this, 1, 1)">
        """.trimIndent()
    }
}
