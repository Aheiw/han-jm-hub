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
    @Test fun playlistCreateEditDeleteAndEntryRemovalStayScopedToOwner() = runBlocking {
        var playlists = linkedMapOf("my_2" to ("Old title" to "Old description"))
        var requestToken = ""
        val removed = mutableListOf<String>()
        var createPosts = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.header("Cookie") == "session=sample")
            val body = when {
                request.url.encodedPath == "/user/7/playlists" -> {
                    requestToken = "owner-token"
                    val links = playlists.entries.joinToString("") { (code, details) ->
                        """<div class="user-tab-item-wrapper"><a class="video-link" href="/playlist?list=$code"></a>
                            <div class="title">${details.first}</div></div>"""
                    }
                    """<a id="user-modal-trigger" href="/user/7"></a><input name="_token" value="$requestToken">
                        $links"""
                }
                request.url.encodedPath == "/playlist" -> {
                    val code = checkNotNull(request.url.queryParameter("list"))
                    val (title, description) = checkNotNull(playlists[code])
                    val item = if ("55" in removed) "" else """
                        <div id="playlist-item-55" class="user-tab-item-wrapper">
                            <a href="/watch?v=91"><img src="/cover.jpg"><h4 class="video-title">Video 91</h4></a>
                        </div>"""
                    """<a id="user-modal-trigger" href="/user/7"></a><input name="_token" value="$requestToken">
                        <input name="playlist-title" value="$title"><p class="playlist-description">$description</p>
                        <div class="playlist-video-list">$item</div>"""
                }
                request.url.encodedPath == "/createPlaylist" -> {
                    check(request.header("X-CSRF-TOKEN") == "owner-token")
                    val form = request.body as FormBody
                    val values = (0 until form.size).associate { form.name(it) to form.value(it) }
                    assertEquals("New title", values["playlist-title"])
                    assertEquals("New description", values["playlist-description"])
                    assertEquals("91", values["create-playlist-video-id"])
                    createPosts++
                    playlists["new_3"] = values.getValue("playlist-title") to values.getValue("playlist-description")
                    "ok"
                }
                request.url.encodedPath == "/playlist/my_2" -> {
                    check(request.method == "POST")
                    val form = request.body as FormBody
                    val values = (0 until form.size).associate { form.name(it) to form.value(it) }
                    assertEquals("PUT", values["_method"])
                    if (values["playlist-delete"] == "on") playlists.remove("my_2")
                    else playlists["my_2"] = values.getValue("playlist-title") to values.getValue("playlist-description")
                    Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Found").code(302)
                        .header("Location", "/user/7/playlists").body("".toResponseBody()).build()
                }
                request.url.encodedPath == "/playlist/items/55" -> {
                    check(request.method == "DELETE")
                    check(request.header("Accept") == "application/json")
                    removed += request.url.encodedPath.substringAfterLast('/')
                    """{"success":true}"""
                }
                else -> error("Unexpected ${request.method} ${request.url}")
            }
            if (body is Response) body else Response.Builder().request(request)
                .protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(body.toString().toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }

        assertEquals("new_3", repo.createPlaylist("7", "New title", "New description", "91").code)
        assertEquals(1, createPosts)
        repo.modifyPlaylist("7", "my_2", "Edited title", "Edited description", delete = false)
        val edited = repo.managedPlaylist("7", "my_2", 1)
        assertEquals("Edited title", edited.title)
        assertEquals("Edited description", edited.description)
        assertEquals("55", edited.itemIds.getValue("91"))
        repo.removePlaylistVideo("7", "my_2", "91", 1)
        assertEquals(listOf("55"), removed)
        repo.modifyPlaylist("7", "my_2", "Edited title", "", delete = true)
        assertFalse(playlists.containsKey("my_2"))
        assertTrue(runCatching { repo.modifyPlaylist("8", "new_3", "Other", "", false) }.isFailure)
    }

    @Test fun manualCookiesValidateAndLogoutOnlyClearsHanimeAuthenticationCookies() = runBlocking {
        val writes = mutableListOf<String>()
        var stored = "hanime1_session=old; theme=dark"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.header("Cookie") == stored)
            val body = """<a id="user-modal-trigger" href="/user/7"></a>"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(body.toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client,
            writeCookie = { _, value ->
                writes += value
                if ("Max-Age=0" in value) stored = stored.split(';')
                    .filterNot { it.substringBefore('=').trim().equals(value.substringBefore('='), true) }
                    .joinToString(";").trim()
                else if (value.startsWith("hanime1_session=")) stored = value.substringBefore(';')
            },
            siteCookies = { stored }
        )
        assertEquals("7", repo.useManualCookies("hanime1_session=manual; theme=dark"))
        assertTrue(writes.any { it.startsWith("hanime1_session=manual;") })
        val beforeLogout = writes.size
        repo.logout()
        assertTrue(writes.drop(beforeLogout).any { it.startsWith("hanime1_session=; Max-Age=0") })
        assertFalse(writes.drop(beforeLogout).any { it.startsWith("theme=;") })
        assertTrue(runCatching { HanimeManagementParser.cookiePairs("session=bad\r\nother=bad") }.isFailure)
        assertTrue(runCatching { HanimeManagementParser.cookiePairs("session") }.isFailure)
    }

    @Test fun uncertainCommentVoteCannotBeSubmittedTwice() = runBlocking {
        var posts = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.method == "POST") {
                posts++
                throw java.io.IOException("connection lost after send")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body("""<input name="_token" value="fresh-token"><input name="like-user-id" value="7">"""
                    .toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }
        val comment = DiscussionPost(
            id = "31", author = "Demo", date = "", text = "Body",
            hanimeVote = HanimeCommentVote("1989", "comment", 1, 1, false, false)
        )
        val expected = VideoActions("7", null, null)
        assertTrue(runCatching { repo.voteComment("123", expected, comment, true) }
            .exceptionOrNull() is HanimeVoteUncertainException)
        assertTrue(runCatching { repo.voteComment("123", expected, comment, true) }
            .exceptionOrNull() is HanimeVoteUncertainException)
        assertEquals(1, posts)
    }

    @Test fun profileMutationReconciliationDistinguishesAppliedAndUnappliedResults() = runBlocking {
        val names = mutableMapOf("701" to "Before applied", "702" to "Before retry")
        val postCounts = mutableMapOf("701" to 0, "702" to 0)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val owner = Regex("""/user/([0-9]+)(?:/edit)?""").find(request.url.encodedPath)
                ?.groupValues?.get(1) ?: error("Unexpected ${request.url}")
            val body = if (request.method == "GET") {
                """<a id="user-modal-trigger" href="/user/$owner"></a>
                    <input name="_token" value="token"><input name="name" value="${names.getValue(owner)}">"""
            } else {
                val form = request.body as FormBody
                val target = (0 until form.size).first { form.name(it) == "name" }.let(form::value)
                val count = postCounts.getValue(owner) + 1
                postCounts[owner] = count
                if (owner == "701" || count > 1) names[owner] = target
                if (owner == "701" && count == 1 || owner == "702" && count == 1) {
                    throw java.io.IOException("connection lost after send")
                }
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("Found").code(302)
                    .header("Location", "/user/$owner/edit").body("".toResponseBody()).build()
            }
            if (body is Response) body else Response.Builder().request(request)
                .protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(body.toString().toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }

        assertTrue(runCatching { repo.updateAccountName("701", "Applied") }
            .exceptionOrNull() is HanimeMutationUncertainException)
        assertEquals(
            HanimeMutationResolution.APPLIED,
            repo.reconcileAccountMutations("701").single().resolution
        )
        assertFalse(repo.hasUnresolvedAccountMutations("701"))
        repo.updateAccountName("701", "Applied")
        assertEquals(1, postCounts.getValue("701"))

        assertTrue(runCatching { repo.updateAccountName("702", "Retry") }
            .exceptionOrNull() is HanimeMutationUncertainException)
        assertEquals(
            HanimeMutationResolution.NOT_APPLIED,
            repo.reconcileAccountMutations("702").single().resolution
        )
        repo.updateAccountName("702", "Retry")
        assertEquals(2, postCounts.getValue("702"))
        assertEquals("Retry", names.getValue("702"))
    }

    @Test fun refreshingCommentStateResolvesAnUncertainVoteBeforeAnotherPost() = runBlocking {
        var liked = false
        var disliked = false
        var votePosts = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when (request.url.encodedPath) {
                "/" -> """<a id="user-modal-trigger" href="/user/703"></a>"""
                "/watch" -> """<input name="_token" value="fresh-token"><input name="like-user-id" value="703">"""
                "/loadComment" -> {
                    val up = if (liked) "1" else "0"
                    val down = if (disliked) "1" else "0"
                    """{"comments":"<div class='comment-item-block' data-comment-id='31'><div class='comment-index-text'><a>Demo</a><span>刚刚</span></div><div class='comment-index-text'>Body</div><div id='comment-like-form-wrapper'><input name='foreign_id' value='1989'><input name='comment-likes-count' value='1'><input name='comment-likes-sum' value='1'><input name='like-comment-status' value='$up'><input name='unlike-comment-status' value='$down'><span style=''></span><span style=''>${if (liked) 2 else 1}</span></div></div>"}"""
                }
                "/commentLike" -> {
                    val form = request.body as FormBody
                    val values = (0 until form.size).associate { form.name(it) to form.value(it) }
                    val positive = values.getValue("is_positive") == "1"
                    val selected = if (positive) liked else disliked
                    liked = positive && !selected
                    disliked = !positive && !selected
                    votePosts++
                    if (votePosts == 1) throw java.io.IOException("connection lost after server update")
                    "ok"
                }
                else -> error("Unexpected ${request.method} ${request.url}")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(body.toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }
        val expected = VideoActions("703", null, null)
        val initial = DiscussionPost(
            id = "31",
            author = "Demo",
            date = "",
            text = "Body",
            hanimeVote = HanimeCommentVote("1989", "comment", 1, 1, false, false)
        )

        assertTrue(runCatching { repo.voteComment("123", expected, initial, true) }
            .exceptionOrNull() is HanimeVoteUncertainException)
        assertTrue(runCatching { repo.voteComment("123", expected, initial, true) }
            .exceptionOrNull() is HanimeVoteUncertainException)
        assertEquals(1, votePosts)

        val refreshed = repo.comments("123", 0).posts.single()
        assertTrue(refreshed.hanimeVote!!.liked)
        val updated = repo.voteComment("123", expected, refreshed, true)
        assertFalse(updated.hanimeVote!!.liked)
        assertEquals(2, votePosts)
    }

    @Test fun cloudHistoryRemovalRequiresTheEntryToDisappearOnReadback() = runBlocking {
        var present = true
        var deletes = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when (request.url.encodedPath) {
                "/user/704/edit" ->
                    """<a id="user-modal-trigger" href="/user/704"></a><input name="_token" value="token"><input name="name" value="Demo">"""
                "/user/704/histories" -> {
                    val item = if (present) """<div class="user-tab-item-wrapper">
                        <a href="/watch?v=123"><img src="/cover.jpg"><h4 class="video-title">Video 123</h4></a>
                    </div>""" else ""
                    """<a id="user-modal-trigger" href="/user/704"></a><div class="horizontal-row">$item</div>"""
                }
                "/user/tab-item/123" -> {
                    check(request.method == "DELETE")
                    deletes++
                    """{"success":true}"""
                }
                else -> error("Unexpected ${request.method} ${request.url}")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(body.toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }

        assertTrue(runCatching { repo.deleteCloudHistory("704", "123") }
            .exceptionOrNull() is HanimeMutationUncertainException)
        assertEquals(1, deletes)
        assertEquals(
            HanimeMutationResolution.NOT_APPLIED,
            repo.reconcileAccountMutations("704").single().resolution
        )
        assertFalse(repo.hasUnresolvedAccountMutations("704"))

        present = false
        repo.deleteCloudHistory("704", "123")
        assertEquals(2, deletes)
    }

    @Test fun failedReconciliationDoesNotUnlockAnUncertainProfileWrite() = runBlocking {
        var failReads = false
        var posts = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.method == "POST") {
                posts++
                failReads = true
                throw java.io.IOException("response lost after send")
            }
            if (failReads) throw java.io.IOException("refresh unavailable")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body("""<a id="user-modal-trigger" href="/user/705"></a>
                    <input name="_token" value="token"><input name="name" value="Before">"""
                    .toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }

        assertTrue(runCatching { repo.updateAccountName("705", "After") }
            .exceptionOrNull() is HanimeMutationUncertainException)
        assertEquals(
            HanimeMutationResolution.UNKNOWN,
            repo.reconcileAccountMutations("705").single().resolution
        )
        assertTrue(repo.hasUnresolvedAccountMutations("705"))
        failReads = false
        assertTrue(runCatching { repo.updateAccountName("705", "Another target") }
            .exceptionOrNull() is HanimeMutationUncertainException)
        assertEquals(1, posts)
        assertEquals(
            HanimeMutationResolution.NOT_APPLIED,
            repo.reconcileAccountMutations("705").single().resolution
        )
    }

    @Test fun commentVoteUsesHanimeFieldsAndCurrentAccountToken() = runBlocking {
        var votePosts = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.header("Cookie") == "session=sample")
            val body = when (request.url.encodedPath) {
                "/watch" -> """<input name="_token" value="fresh-token"><input name="like-user-id" value="7">"""
                    .toResponseBody()
                "/loadReplies" ->
                    """{"replies":"<div id='reply-start-31'><div class='comment-item-block'><div class='comment-index-text'><a>Demo</a><span>刚刚</span></div><div class='comment-index-text'>Body</div></div><div id='comment-like-form-wrapper'><input name='foreign_id' value='88'><input name='comment-likes-count' value='12'><input name='comment-likes-sum' value='20'><input name='like-comment-status' value='1'><input name='unlike-comment-status' value='0'><span style=''></span><span style=''>9</span></div></div>"}"""
                        .toResponseBody()
                "/commentLike" -> {
                    votePosts++
                    check(request.header("Referer") == "https://hanime1.me/watch?v=123")
                    check(request.header("X-CSRF-TOKEN") == "fresh-token")
                    val form = request.body as FormBody
                    val values = (0 until form.size).associate { form.name(it) to form.value(it) }
                    assertEquals(
                        mapOf(
                            "_token" to "fresh-token",
                            "foreign_type" to "reply",
                            "foreign_id" to "88",
                            "is_positive" to "1",
                            "comment-likes-count" to "12",
                            "comment-likes-sum" to "20",
                            "like-comment-status" to "0",
                            "unlike-comment-status" to "1"
                        ),
                        values
                    )
                    "ok".toResponseBody()
                }
                else -> error("Unexpected ${request.method} ${request.url}")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(body).build()
        }.build()
        val repository = HanimeRepository(client) { "session=sample" }
        val comment = DiscussionPost(
            id = "31",
            author = "Demo",
            date = "",
            text = "Body",
            voteUpCount = 8,
            hanimeParentId = "31",
            hanimeVote = HanimeCommentVote(
                foreignId = "88",
                foreignType = "reply",
                likesCount = 12,
                likesSum = 20,
                liked = false,
                disliked = true
            )
        )

        val updated = repository.voteComment("123", VideoActions("7", null, null), comment, positive = true)

        assertEquals(9, updated.voteUpCount)
        assertEquals(1, votePosts)
        assertTrue(updated.hanimeVote!!.liked)
        assertFalse(updated.hanimeVote!!.disliked)
    }

    @Test fun reportReasonsMatchHanimeSubmissionKeys() {
        assertEquals(
            listOf(
                "煽動仇恨或惡意內容",
                "暴力或令人反感的內容",
                "廣告內容或垃圾內容",
                "其他檢舉理由"
            ),
            HANIME_REPORT_REASONS.map { it.key }
        )
        assertEquals(
            listOf(
                "煽动仇恨或恶意内容",
                "暴力或令人反感的内容",
                "广告内容或垃圾内容",
                "其他检举理由"
            ),
            HANIME_REPORT_REASONS.map { it.label }
        )
    }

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
        VideoShelf.entries.filterNot { it == VideoShelf.PLAYLISTS || it == VideoShelf.UPLOADING }.forEach { shelf ->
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

    @Test fun reportUsesHanimeFormAndDoesNotResubmitAnUnconfirmedResponse() = runBlocking {
        var reportPosts = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.header("Cookie") == "session=sample")
            val body = if (request.method == "GET") {
                check(request.url.encodedPath == "/watch")
                """<input name="_token" value="fresh-token"><input name="like-user-id" value="7">"""
            } else {
                reportPosts++
                check(request.url.encodedPath == "/user/7/report")
                check(request.header("Referer") == "https://hanime1.me/watch?v=123")
                check(request.header("X-CSRF-TOKEN") == "fresh-token")
                val form = request.body as FormBody
                val values = (0 until form.size).associate { form.name(it) to form.value(it) }
                assertEquals("fresh-token", values["_token"])
                assertEquals("", values["redirect-url"])
                assertEquals("comment-88", values["reportable-id"])
                assertEquals("video_comment", values["reportable-type"])
                assertEquals(HANIME_REPORT_REASONS[2].key, values["reason"])
                "ok"
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(body.toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }
        val post = DiscussionPost(
            "31", "Demo", "", "Body", reportableId = "comment-88", reportableType = "video_comment"
        )

        val first = runCatching {
            repo.reportComment("123", VideoActions("7", null, null), post, HANIME_REPORT_REASONS[2].key)
        }.exceptionOrNull()
        assertTrue(first is HanimeReportUncertainException)
        val duplicate = runCatching {
            repo.reportComment("123", VideoActions("7", null, null), post, HANIME_REPORT_REASONS[2].key)
        }.exceptionOrNull()
        assertTrue(duplicate is HanimeReportUncertainException)
        assertEquals(1, reportPosts)
    }

    @Test fun explicitReportRejectionCanBeRetried() = runBlocking {
        var reportPosts = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.method == "POST") reportPosts++
            val code = if (request.method == "POST" && reportPosts == 1) 403 else 200
            val body = if (request.method == "GET") {
                """<input name="_token" value="fresh-token"><input name="like-user-id" value="7">"""
            } else "response"
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .message(if (code == 403) "Forbidden" else "OK").code(code)
                .body(body.toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }
        val post = DiscussionPost(
            "31", "Demo", "", "Body", reportableId = "comment-89", reportableType = "video_comment"
        )
        val expected = VideoActions("7", null, null)

        val rejected = runCatching {
            repo.reportComment("123", expected, post, HANIME_REPORT_REASONS.first().key)
        }.exceptionOrNull()
        assertTrue(rejected is HanimeReportRejectedException)
        val unconfirmed = runCatching {
            repo.reportComment("123", expected, post, HANIME_REPORT_REASONS.first().key)
        }.exceptionOrNull()
        assertTrue(unconfirmed is HanimeReportUncertainException)
        assertEquals(2, reportPosts)
    }

    @Test fun reportTimeoutIsLockedAgainstDuplicateSubmission() = runBlocking {
        var reportPosts = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.method == "POST") {
                reportPosts++
                throw java.io.IOException("timeout")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body("""<input name="_token" value="fresh-token"><input name="like-user-id" value="7">"""
                    .toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }
        val post = DiscussionPost(
            "31", "Demo", "", "Body", reportableId = "comment-90", reportableType = "video_comment"
        )
        val expected = VideoActions("7", null, null)

        assertTrue(runCatching {
            repo.reportComment("123", expected, post, HANIME_REPORT_REASONS.last().key)
        }.exceptionOrNull() is HanimeReportUncertainException)
        assertTrue(runCatching {
            repo.reportComment("123", expected, post, HANIME_REPORT_REASONS.last().key)
        }.exceptionOrNull() is HanimeReportUncertainException)
        assertEquals(1, reportPosts)
    }

    @Test fun reportRedirectIsUncertainAndCannotBeSubmittedAgain() = runBlocking {
        var reportPosts = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.method == "POST") {
                reportPosts++
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .message("Found").code(302).header("Location", "/watch?v=123")
                    .body("".toResponseBody()).build()
            } else {
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                    .body("""<input name="_token" value="fresh-token"><input name="like-user-id" value="7">"""
                        .toResponseBody()).build()
            }
        }.build()
        val repo = HanimeRepository(client) { "session=sample" }
        val post = DiscussionPost(
            "31", "Demo", "", "Body",
            reportableId = "target-redirect-91",
            reportableType = "video_comment"
        )
        val expected = VideoActions("7", null, null)

        assertTrue(runCatching {
            repo.reportComment("123", expected, post, HANIME_REPORT_REASONS.first().key)
        }.exceptionOrNull() is HanimeReportUncertainException)
        assertTrue(runCatching {
            repo.reportComment("123", expected, post, HANIME_REPORT_REASONS.first().key)
        }.exceptionOrNull() is HanimeReportUncertainException)
        assertEquals(1, reportPosts)
    }
}
