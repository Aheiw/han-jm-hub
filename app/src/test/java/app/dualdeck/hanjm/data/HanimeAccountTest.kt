package app.dualdeck.hanjm.data

import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class HanimeAccountTest {
    @Test fun advancedSearchSendsRepeatedFieldsAndNeverFallsBackToHome() = runBlocking {
        var calls = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            val url = chain.request().url
            check(url.encodedPath == "/search")
            check(url.queryParameterValues("tags[]") == listOf("A&B", "C"))
            check(url.queryParameter("brands[]") == "Test")
            check(url.queryParameter("broad") == "on")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body("<body></body>".toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { null }
        repo.search("", 1, catalog = true, filters = VideoFilters(
            mapOf("tags[]" to setOf("A&B", "C"), "brands[]" to setOf("Test")), true))
        assertEquals(1, calls)
    }

    @Test fun pagedListsAreScopedToTheActiveMember() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.url.encodedPath.startsWith("/user/7/") || request.url.encodedPath == "/subscriptions")
            check(request.url.queryParameter("page") == "2")
            if (request.url.encodedPath.endsWith("/histories")) check(request.url.queryParameter("sort") == "latest")
            val card = """<div class="user-tab-item-wrapper"><a href="/watch?v=12"><img src="/sample.png">
                <h4 class="video-title">Test</h4></a></div>"""
            val html = """<a id="user-modal-trigger" href="/user/7"></a>
                <div class="content-padding-new"><div class="video-item-container" title="Subscribed">
                <a class="video-link" href="/watch?v=15"><img class="main-thumb" src="/s.png"></a></div></div>
                <div class="horizontal-row">$card$card</div><ul class="pagination"><a href="?page=5">5</a></ul>"""
            assertTrue(runCatching { HanimeSiteParser.parseAccountList(html, "8") }.isFailure)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(html.toResponseBody()).build()
        }.build()
        val repository = HanimeRepository(client) { "session=sample" }
        VideoShelf.entries.filterNot { it == VideoShelf.PLAYLISTS }.forEach { shelf ->
            val page = repository.shelf("7", shelf, 2)
            assertEquals(if (shelf == VideoShelf.SUBSCRIPTIONS) "15" else "12", page.items.single().videoCode)
            assertEquals(5, page.totalPages)
        }
    }

    @Test fun playlistsArePagedAndCheckedAgainstTheOwner() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val html = when (request.url.encodedPath) {
                "/user/7/playlists" -> {
                    check(request.url.queryParameter("page") == "3")
                    """<div class="user-tab-item-wrapper"><a class="video-link" href="/playlist?list=my_2"></a>
                        <div class="title">My list</div></div>
                        <ul class="pagination"><a href="?page=4">4</a></ul>"""
                }
                else -> {
                    check(request.url.encodedPath == "/playlist" && request.url.queryParameter("list") == "my_2")
                    """<div class="playlist-video-list"><div class="user-tab-item-wrapper">
                        <a href="/watch?v=91"><img src="/sample.png"><h4 class="video-title">V</h4></a>
                        </div></div>"""
                }
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(("<a id='user-modal-trigger' href='/user/7'></a>" + html).toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }
        val (directory, pages) = repo.playlists("7", 3)
        assertEquals(4, pages)
        assertEquals(PlaylistChoice("my_2", "My list", false), directory.single())
        assertEquals("91", repo.shelf("7", VideoShelf.PLAYLISTS, 1, "my_2").items.single().videoCode)
        assertTrue(runCatching { repo.shelf("8", VideoShelf.PLAYLISTS, 1, "my_2") }.isFailure)
    }

    @Test fun playlistToggleChecksMembershipAndDoesNotWriteTwice() = runBlocking {
        var member = false
        var posts = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.method == "POST") {
                val form = request.body as FormBody
                val values = (0 until form.size).associate { form.name(it) to form.value(it) }
                check(request.url.encodedPath == "/save" && values["input_id"] == "my_2")
                check(values["video_id"] == "17" && values["is_checked"] == (!member).toString())
                posts++
                member = !member
            }
            val html = """<h1>Video</h1><input name="_token" value="sample">
                <input name="like-user-id" value="7">
                <div class="playlist-checkbox-wrapper"><span>My list</span>
                <input id="my_2" ${if (member) "checked" else ""}></div>"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(html.toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }
        val before = checkNotNull(repo.video("17").actions)
        val added = repo.changeList("17", before, false, "my_2")
        assertTrue(added.playlists.single().selected)
        assertEquals(added, repo.changeList("17", before, false, "my_2"))
        assertTrue(runCatching { repo.changeList("17", added, false, "unknown") }.isFailure)
        assertEquals(before, repo.changeList("17", added, false, "my_2"))
        assertEquals(2, posts)
    }

    @Test fun accountIsReadOnlyFromSiteProfileLink() {
        fun id(link: String) = HanimeSiteParser.profileId("<a id='user-modal-trigger' href='$link'></a>")
        assertEquals("7", id("/user/7"))
        assertNull(id("https://example.org/user/7"))
        assertNull(id("/login"))
    }

    @Test fun togglesAreConfirmedAndChangedAccountIsRejected() = runBlocking {
        var liked = false
        var later = false
        val writes = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.url.host == "hanime1.me")
            if (request.method == "POST") {
                val form = request.body as FormBody
                val values = (0 until form.size).associate { form.name(it) to form.value(it) }
                check(values["_token"] == "sample")
                writes.add(request.url.encodedPath)
                when (request.url.encodedPath) {
                    "/like" -> liked = values["like-status"] == ""
                    "/save" -> later = values["is_checked"] == "true"
                }
            }
            val page = """
                <h1>Video</h1><input name="_token" value="sample">
                <input name="like-user-id" value="7">
                <input name="like-status" value="${if (liked) "1" else ""}">
                <div id="playlist-save-checkbox"><input ${if (later) "checked" else ""}></div>
            """
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(page.toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { null }
        val initial = checkNotNull(repo.video("17").actions)
        val likedState = repo.changeList("17", initial, true)
        assertEquals(VideoActions("7", true, false), likedState)
        assertEquals(likedState, repo.changeList("17", initial, true))
        assertEquals(VideoActions("7", true, true), repo.changeList("17", likedState, false))
        assertTrue(runCatching { repo.changeList("17", initial.copy(user = "8"), true) }.isFailure)
        assertEquals(listOf("/like", "/save"), writes)
    }

    @Test fun privateRequestsDoNotFollowRedirects() = runBlocking {
        var requests = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .message("Redirect").code(302).header("Location", "https://example.org")
                .body("".toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }
        assertTrue(runCatching { repo.video("17") }.isFailure)
        assertEquals(1, requests)
    }
}
