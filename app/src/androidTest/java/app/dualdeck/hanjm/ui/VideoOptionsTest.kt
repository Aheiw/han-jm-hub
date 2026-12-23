package app.dualdeck.hanjm.ui

import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.data.VideoDiscussion
import app.dualdeck.hanjm.data.HanimeRepository
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VideoOptionsTest {
    @Test fun subscriptionsCommentsAndRepliesCheckOwnerBeforePosting() = runBlocking {
        var subscribed = false
        val writes = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val html = if (request.method == "POST") {
                val form = request.body as FormBody
                val values = (0 until form.size).associate { form.name(it) to form.value(it) }
                check(values["_token"] == "fixture")
                writes.add(request.url.encodedPath)
                when (request.url.encodedPath) {
                    "/subscribe" -> {
                        check(values["subscribe-user-id"] == "7" && values["subscribe-artist-id"] == "12")
                        subscribed = values["subscribe-status"] == ""
                    }
                    "/createComment" -> {
                        check(values["comment-text"] == "Demo" && values["comment-foreign-id"] == "23")
                        check(values["comment-user-id"] == "7")
                    }
                    "/replyComment" -> check(values["reply-comment-id"] == "90")
                }
                if (request.url.encodedPath == "/replyComment") {
                    """{"single_video_comment":"<div><div class='comment-index-text'><a>Demo</a><span>now</span></div><div class='comment-index-text'>Reply</div></div><div id='comment-like-form-wrapper'><input name='foreign_id' value='91'><input name='comment-likes-count' value='0'><input name='comment-likes-sum' value='0'></div>","comment_id":"90"}"""
                } else {
                    """{"single_video_comment":"<div class='comment-item-block' data-comment-id='31'><div class='comment-index-text'><a>Demo</a><span>now</span></div><div class='comment-index-text'>Demo</div><div id='comment-like-form-wrapper'><input name='foreign_id' value='90'><input name='comment-likes-count' value='0'><input name='comment-likes-sum' value='0'></div></div>","comment_count":101}"""
                }
            } else """<h1>Sample</h1><input name="_token" value="fixture">
                <input name="like-user-id" value="7"><div id="video-artist-name">Studio</div>
                <form id="video-subscribe-form"><input name="subscribe-user-id" value="7">
                <input name="subscribe-artist-id" value="12">
                <input name="subscribe-status" value="${if (subscribed) "1" else ""}"></form>"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK").code(200)
                .body(html.toResponseBody()).build()
        }.build()
        val repo = HanimeRepository(client) { null }
        val before = checkNotNull(repo.video("23").actions)
        val after = repo.subscribe("23", before)
        assertTrue(after.subscription?.subscribed == true)
        assertEquals(after, repo.subscribe("23", before))
        val comment = repo.publish("23", after, null, "Demo")
        val reply = repo.publish("23", after, "90", "Reply")
        assertEquals("Demo", comment.comment?.text)
        assertEquals(101, comment.commentCount)
        assertEquals("Reply", reply.comment?.text)
        assertEquals("90", reply.parentCommentId)
        assertTrue(runCatching { repo.publish("23", after.copy(user = "8"), null, "Demo") }.isFailure)
        assertEquals(listOf("/subscribe", "/createComment", "/replyComment"), writes)
    }

    @Test fun allFilterResourcesHaveLabelsAndKeys() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        for (group in FilterGroup.entries) {
            val options = group.options(assets)
            assertTrue(group.name, options.isNotEmpty())
            assertTrue(options.all { it.key.isNotBlank() && it.value.isNotBlank() })
        }
    }

    @Test fun commentPaginationAndRepliesKeepTheParentId() {
        val text = """<div class="comment-index-text"><a>Demo</a><span>Today</span></div>
            <div class="comment-index-text">Message</div>"""
        val report = """<span class="report-btn" data-reportable-id="report-31"
            data-reportable-type="video_comment"></span>"""
        val post = """<div class="comment-item-block" data-comment-id="31">$text$report<div class="load-replies-btn"></div></div>"""
        val marker = """<div id="comment-scroll-sentinel" data-has-more="1" data-next-offset="100"></div>"""
        val first = VideoDiscussion.page(JSONObject().put("comments", post + marker).toString(), 0)
        assertEquals("31", first.posts.single().id)
        assertEquals("report-31", first.posts.single().reportableId)
        assertEquals("video_comment", first.posts.single().reportableType)
        assertNull(first.posts.single().replies)
        assertEquals(100, first.next)
        val page = VideoDiscussion.page(JSONObject().put("items_html", post).put("has_more", true)
            .put("next_offset", 100).toString(), 100)
        assertNull(page.next)
        val replies = VideoDiscussion.replies(JSONObject().put("replies",
            """<div id="reply-start-31"><div>$text$report</div><form></form></div>""").toString())
        assertEquals("Message", replies.single().text)
        assertEquals("report-31", replies.single().reportableId)
        assertEquals("video_comment", replies.single().reportableType)
    }
}
