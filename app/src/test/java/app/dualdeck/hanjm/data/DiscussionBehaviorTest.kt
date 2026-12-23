package app.dualdeck.hanjm.data

import io.github.jukomu.jmcomic.api.model.JmComment
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscussionBehaviorTest {
    @Test
    fun parsesHanimeAvatarVotesReplyCountAndVoteForm() {
        val html = """
            <div id="comment-start">
              <div class="comment-item-block" data-comment-id="31">
                <img src="/avatars/31.jpg">
                <div class="comment-index-text"><a>Author</a><span>5分鐘前</span></div>
                <div class="comment-index-text">Comment body</div>
                <div class="load-replies-btn">查看 3 条回复</div>
                <span class="report-btn" data-reportable-id="report-31" data-reportable-type="video_comment"></span>
                <div id="comment-like-form-wrapper">
                  <span style="display:none">x</span><span style="display:inline">8</span>
                  <input id="foreign_id" value="88">
                  <input name="comment-likes-count" value="12">
                  <input name="comment-likes-sum" value="20">
                  <input id="is_positive" value="1">
                  <input name="like-comment-status" value="0">
                  <input name="unlike-comment-status" value="1">
                </div>
              </div>
            </div>
            <div id="comment-scroll-sentinel" data-has-more="0" data-next-offset="100"></div>
        """.trimIndent()

        val page = VideoDiscussion.page(JSONObject().put("comments", html).toString(), 0)
        val comment = page.posts.single()

        assertEquals("https://hanime1.me/avatars/31.jpg", comment.avatarUrl)
        assertEquals(8, comment.voteUpCount)
        assertEquals(3, comment.replyCount)
        assertEquals("report-31", comment.reportableId)
        assertEquals(
            HanimeCommentVote("88", "comment", 12, 20, liked = false, disliked = true),
            comment.hanimeVote
        )
    }

    @Test
    fun publishedHanimeCommentUsesUpstreamForeignIdAndParsesCount() {
        val html = """
            <div class="comment-item-block" data-comment-id="31">
              <div class="comment-index-text"><a>Author</a><span>剛剛</span></div>
              <div class="comment-index-text">New comment</div>
              <div id="comment-like-form-wrapper">
                <input name="foreign_id" value="88">
                <input name="comment-likes-count" value="0">
                <input name="comment-likes-sum" value="0">
                <span style=""></span><span style="">0</span>
              </div>
            </div>
        """.trimIndent()

        val result = VideoDiscussion.published(
            JSONObject().put("single_video_comment", html).put("comment_count", 101).toString()
        )

        assertEquals(101, result.commentCount)
        assertEquals("New comment", result.comment?.text)
        assertEquals("88", result.comment?.hanimeReplyTargetId)
        assertEquals("31", result.comment?.id)
    }

    @Test
    fun publishedHanimeReplyKeepsParentAndUsesReplyForeignId() {
        val replyPair = """
            <div>
              <div class="comment-index-text"><a>Author</a><span>剛剛</span></div>
              <div class="comment-index-text">New reply</div>
            </div>
            <div id="comment-like-form-wrapper">
              <input name="foreign_id" value="901">
              <input name="comment-likes-count" value="0">
              <input name="comment-likes-sum" value="0">
              <span style=""></span><span style="">0</span>
            </div>
        """.trimIndent()

        val result = VideoDiscussion.published(
            JSONObject().put("comment_id", "88").put("single_video_comment", replyPair).toString(),
            "88"
        )

        assertEquals("88", result.parentCommentId)
        assertEquals("New reply", result.comment?.text)
        assertEquals("901", result.comment?.hanimeReplyTargetId)
        assertEquals("88", result.comment?.hanimeParentId)
        assertTrue(runCatching {
            VideoDiscussion.published(
                JSONObject().put("comment_id", "wrong").put("single_video_comment", replyPair).toString(),
                "88"
            )
        }.isFailure)
    }

    @Test
    fun replyTargetPrefersHanimeForeignIdAndFallsBackToJmCommentId() {
        val hanime = DiscussionPost(
            "31", "Author", "", "", hanimeVote = HanimeCommentVote("88", "comment", 0, 0, false, false)
        )
        val jm = DiscussionPost("31", "Author", "", "")

        assertEquals("88", hanime.hanimeReplyTargetId)
        assertEquals("31", jm.hanimeReplyTargetId)
    }

    @Test
    fun sortsCommentsByUpstreamDateAndPopularityOptions() {
        val older = DiscussionPost(
            "1", "Older", "2小時前", "", voteUpCount = 2, replyCount = 1
        )
        val newer = DiscussionPost(
            "2", "Newer", "5分鐘前", "", voteUpCount = 8, replyCount = 4
        )
        val posts = listOf(older, newer)

        assertEquals(posts, sortDiscussionPosts(posts, DiscussionSort.DEFAULT))
        assertEquals(listOf(newer, older), sortDiscussionPosts(posts, DiscussionSort.NEWEST))
        assertEquals(listOf(older, newer), sortDiscussionPosts(posts, DiscussionSort.OLDEST))
        assertEquals(listOf(newer, older), sortDiscussionPosts(posts, DiscussionSort.MOST_REPLIES))
        assertEquals(listOf(newer, older), sortDiscussionPosts(posts, DiscussionSort.MOST_LIKES))
        assertEquals(listOf(older, newer), sortDiscussionPosts(posts, DiscussionSort.MOST_DISLIKES))
    }

    @Test
    fun jmCommentKeepsReturnedAvatarAndBothVoteCountsWithoutAddingVoteEndpoint() {
        val comment = JmComment(
            "1", "2", "user", "text", "today", "https://img.example/avatar.jpg",
            "", "7", "", emptyList(), 9, 2
        ).post()

        assertEquals("https://img.example/avatar.jpg", comment.avatarUrl)
        assertEquals(9, comment.voteUpCount)
        assertEquals(2, comment.voteDownCount)
        assertTrue(comment.hanimeVote == null)
    }

    @Test
    fun hanimeVoteTogglesSelectionAndScoreLikeTheUpstreamUi() {
        val comment = DiscussionPost(
            id = "1",
            author = "Author",
            date = "",
            text = "",
            voteUpCount = 4,
            hanimeVote = HanimeCommentVote("88", "comment", 4, 8, liked = false, disliked = false)
        )

        val liked = comment.afterHanimeVote(positive = true)
        assertEquals(5, liked.voteUpCount)
        assertTrue(liked.hanimeVote!!.liked)
        assertFalse(liked.hanimeVote!!.disliked)

        val disliked = liked.afterHanimeVote(positive = false)
        assertEquals(4, disliked.voteUpCount)
        assertFalse(disliked.hanimeVote!!.liked)
        assertTrue(disliked.hanimeVote!!.disliked)

        val cleared = disliked.afterHanimeVote(positive = false)
        assertEquals(5, cleared.voteUpCount)
        assertFalse(cleared.hanimeVote!!.disliked)
    }
}
