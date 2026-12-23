package app.dualdeck.hanjm.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class HanimeUploadingTest {
    @Test fun uploadingRouteSortAndPagingFollowTheUpstreamAndStayOwnerScoped() = runBlocking {
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request.url.encodedPath
            assertEquals("GET", request.method)
            assertEquals("/user/7/uploading", request.url.encodedPath)
            assertEquals("2", request.url.queryParameter("page"))
            assertEquals("popular", request.url.queryParameter("sort"))
            assertEquals("session=fixture", request.header("Cookie"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(uploadingPage("7", uploadingCard()).toResponseBody()).build()
        }.build()
        val repository = HanimeRepository(client) { "session=fixture" }

        val result = repository.shelf("7", VideoShelf.UPLOADING, 2, historySort = HanimeHistorySort.POPULAR)

        assertEquals(4, result.totalPages)
        assertEquals("501", result.items.single().videoCode)
        assertEquals("Pending title", result.items.single().title)
        assertEquals("排隊", result.items.single().reviewStatus)
        assertEquals("https://t33.cdn2020.com/files/pending.mp4?token=sample", result.items.single().remoteVideoUrl)
        assertEquals("Creator", result.items.single().artist)
        assertEquals("1min ago", result.items.single().uploadTime)
        assertEquals("02:30", result.items.single().duration)
        assertEquals(listOf("/user/7/uploading"), requests)
    }

    @Test fun uploadingParserRejectsOtherMembersAndLoggedOutPages() {
        val html = uploadingPage("7", uploadingCard())
        assertTrue(runCatching {
            HanimeSiteParser.parseAccountList(html, "8", uploading = true)
        }.isFailure)
        assertTrue(runCatching {
            HanimeSiteParser.parseAccountList("<form action='/login'></form>", "7", uploading = true)
        }.isFailure)
    }

    @Test fun unavailableOrUnsafePreviewStaysInTheListWithoutBecomingAWatchRequest() {
        val pending = HanimeSiteParser.parseAccountList(
            uploadingPage("7", uploadingCard("#") + uploadingCard("https://127.0.0.1/private.mp4", "502")),
            "7", uploading = true
        )

        assertEquals(2, pending.items.size)
        assertTrue(pending.items.all { it.reviewStatus == "排隊" && it.remoteVideoUrl == null })
    }

    @Test fun uploadingParserKeepsEmptyPagesAndRemovesDuplicateEntries() {
        val empty = HanimeSiteParser.parseAccountList(uploadingPage("7", ""), "7", uploading = true)
        val duplicate = HanimeSiteParser.parseAccountList(
            uploadingPage("7", uploadingCard() + uploadingCard()), "7", uploading = true
        )

        assertTrue(empty.items.isEmpty())
        assertEquals(4, empty.totalPages)
        assertEquals(1, duplicate.items.size)
    }

    private fun uploadingPage(owner: String, cards: String) =
        """<a id="user-modal-trigger" href="/user/$owner"></a>$cards
            <input id="skip-page-input" oninput="validateNumberInput(this, 1, 4)">"""

    private fun uploadingCard(
        url: String = "https://t33.cdn2020.com/files/pending.mp4?token=sample",
        id: String = "501"
    ) = """
        <div class="user-tab-item-wrapper" id="user-tab-item-$id">
          <div class="video-item-container">
            <a class="video-link" href="$url"><img class="main-thumb" src="/pending.jpg"></a>
            <div class="title">Pending title</div><div class="duration">02:30</div>
            <div class="subtitle">Creator • 1min ago</div>
            <div class="stats-container"><div class="stat-item">排隊</div></div>
          </div>
        </div>
    """.trimIndent()
}
