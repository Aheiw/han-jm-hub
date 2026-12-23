package app.dualdeck.hanjm.ui

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.mutableStateOf
import app.dualdeck.hanjm.data.DiscussionPage
import app.dualdeck.hanjm.data.DiscussionPost
import app.dualdeck.hanjm.data.DiscussionPublishResult
import app.dualdeck.hanjm.data.DiscussionSort
import app.dualdeck.hanjm.data.HanimeCommentVote
import app.dualdeck.hanjm.data.afterHanimeVote
import app.dualdeck.hanjm.data.HanimeReportRejectedException
import app.dualdeck.hanjm.data.HanimeReportUncertainException
import app.dualdeck.hanjm.data.HANIME_REPORT_REASONS
import app.dualdeck.hanjm.data.VideoActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DiscussionTest {
    @get:Rule val rule = createComposeRule()

    @Test fun hanimeCommentControlsFollowAccountLoginAndLogoutWithoutReopeningDetail() {
        val account = mutableStateOf<VideoActions?>(null)
        val post = DiscussionPost(
            "88", "Author", "", "Body",
            voteUpCount = 0,
            hanimeVote = HanimeCommentVote("88", "comment", 0, 0, false, false)
        )
        rule.setContent {
            val actions = account.value
            DiscussionPanel(
                load = { DiscussionPage(listOf(post), null) },
                publish = if (actions == null) null else { _, _ -> null },
                report = if (actions == null) null else { _, _ -> },
                vote = if (actions == null) null else { comment, positive ->
                    comment.afterHanimeVote(positive)
                }
            )
        }

        rule.onNodeWithText("写评论").assertDoesNotExist()
        rule.onNodeWithText("赞").assertDoesNotExist()
        rule.runOnIdle { account.value = VideoActions("7", liked = false, later = false) }
        rule.onNodeWithText("写评论").assertExists()
        rule.onNodeWithText("赞").assertExists()
        rule.runOnIdle { account.value = null }
        rule.onNodeWithText("写评论").assertDoesNotExist()
        rule.onNodeWithText("赞").assertDoesNotExist()
    }

    @Test fun hanimeCommentsShowAvatarAndVotesAndOfferUpstreamSortAndVotingActions() {
        val older = DiscussionPost(
            "1", "Older", "2小時前", "Older body", voteUpCount = 2, replyCount = 1
        )
        val newer = DiscussionPost(
            "2", "Newer", "5分鐘前", "Newer body",
            avatarUrl = "https://img.example/avatar.jpg",
            voteUpCount = 8,
            replyCount = 4,
            hanimeVote = HanimeCommentVote("88", "comment", 8, 8, liked = false, disliked = false)
        )
        rule.setContent {
            DiscussionPanel(
                load = { DiscussionPage(listOf(older, newer), null) },
                vote = { post, positive -> post.afterHanimeVote(positive) },
                sortOptions = listOf(
                    DiscussionSort.DEFAULT,
                    DiscussionSort.NEWEST,
                    DiscussionSort.OLDEST,
                    DiscussionSort.MOST_REPLIES,
                    DiscussionSort.MOST_LIKES,
                    DiscussionSort.MOST_DISLIKES
                )
            )
        }
        rule.onNodeWithContentDescription("Newer头像").assertExists()
        rule.onNodeWithText("赞 8").assertExists()
        rule.onNodeWithText("默认排序").performClick()
        rule.onNodeWithText("最新优先").performClick()
        val newerY = rule.onNodeWithText("Newer body").fetchSemanticsNode().boundsInRoot.top
        val olderY = rule.onNodeWithText("Older body").fetchSemanticsNode().boundsInRoot.top
        assertTrue(newerY < olderY)
        rule.onAllNodesWithText("赞").onFirst().performClick()
        rule.onNodeWithText("取消赞").assertExists()
        rule.onNodeWithText("赞 9").assertExists()
    }

    @Test fun replyIsNotRetriedWhenResultIsUncertain() {
        val posts = mutableListOf<Pair<String?, String>>()
        rule.setContent {
            DiscussionSheet(close = {}, load = {
                DiscussionPage(listOf(DiscussionPost("51", "Demo", "", "Body")), null)
            }, publish = { parent, text ->
                posts.add(parent to text)
                if (parent != null) error("timeout")
                null
            })
        }
        rule.onNodeWithText("回复").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("first")
        rule.onNodeWithText("发布").performClick()
        rule.onNodeWithText("刷新评论").performClick()
        rule.onNodeWithText("写评论").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("second")
        rule.onNodeWithText("发布").performClick()
        rule.runOnIdle { assertEquals(listOf("51" to "first", null to "second"), posts) }
    }

    @Test fun postedHanimeCommentIsInsertedWithoutReloadingTheFirstPage() {
        var loads = 0
        val original = DiscussionPost("31", "Existing", "", "Existing body")
        val posted = DiscussionPost("99", "Me", "now", "Just posted")
        rule.setContent {
            DiscussionPanel(
                load = {
                    loads++
                    DiscussionPage(listOf(original), null, total = 100)
                },
                publish = { parent, text ->
                    assertEquals(null, parent)
                    assertEquals("new text", text)
                    DiscussionPublishResult(comment = posted, commentCount = 101)
                }
            )
        }

        rule.onNodeWithText("写评论").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("new text")
        rule.onNodeWithText("发布").performClick()

        rule.onNodeWithText("Just posted").assertExists()
        rule.onNodeWithText("Existing body").assertExists()
        rule.onNodeWithText("101 条").assertExists()
        rule.runOnIdle { assertEquals(1, loads) }
    }

    @Test fun postedHanimeReplyUsesForeignIdAndAppearsExpanded() {
        var publishParent: String? = null
        val loadedParents = mutableListOf<String>()
        val parent = DiscussionPost(
            "31", "Parent", "", "Parent body", replies = null,
            hanimeVote = HanimeCommentVote("88", "comment", 0, 0, false, false)
        )
        val reply = DiscussionPost(
            "0", "Me", "now", "Just replied",
            hanimeVote = HanimeCommentVote("901", "reply", 0, 0, false, false),
            hanimeParentId = "88"
        )
        rule.setContent {
            DiscussionPanel(
                load = { DiscussionPage(listOf(parent), null) },
                loadReplies = { id ->
                    loadedParents += id
                    assertEquals("88", id)
                    emptyList()
                },
                publish = { id, _ ->
                    publishParent = id
                    DiscussionPublishResult(comment = reply, parentCommentId = "88")
                }
            )
        }

        rule.onNodeWithText("查看回复").performClick()
        rule.onNodeWithText("收起回复").assertExists()
        rule.onNodeWithText("回复").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("hello")
        rule.onNodeWithText("发布").performClick()

        rule.onNodeWithText("Just replied").assertExists()
        rule.runOnIdle {
            assertEquals("88", publishParent)
            assertEquals(listOf("88"), loadedParents)
        }
    }

    @Test fun jmStylePanelWithoutReportCallbackDoesNotShowReportAction() {
        val post = DiscussionPost(
            "51", "Demo", "", "Body", reportableId = "comment-51", reportableType = "video_comment"
        )
        rule.setContent {
            DiscussionPanel(load = { DiscussionPage(listOf(post), null) })
        }
        rule.onNodeWithText("举报").assertDoesNotExist()
    }

    @Test fun hanimeReportActionCoversTopLevelAndReply() {
        val reply = DiscussionPost(
            "0", "Reply", "", "Reply body", reportableId = "reply-52", reportableType = "video_comment"
        )
        val post = DiscussionPost(
            "52", "Demo", "", "Body", replies = listOf(reply),
            reportableId = "comment-52", reportableType = "video_comment"
        )
        rule.setContent {
            DiscussionPanel(
                load = { DiscussionPage(listOf(post), null) },
                report = { _, _ -> throw HanimeReportUncertainException("结果未确认") }
            )
        }
        rule.onNodeWithText("查看回复").performClick()
        assertEquals(2, rule.onAllNodesWithText("举报").fetchSemanticsNodes().size)
    }

    @Test fun uncertainReportLocksTargetAndCannotBeSubmittedTwice() {
        val submittedReasons = mutableListOf<String>()
        val post = DiscussionPost(
            "53", "Demo", "", "Body", reportableId = "comment-53", reportableType = "video_comment"
        )
        rule.setContent {
            DiscussionPanel(
                load = { DiscussionPage(listOf(post), null) },
                report = { _, reason ->
                    submittedReasons.add(reason)
                    throw HanimeReportUncertainException("举报结果未确认，请勿重复提交")
                }
            )
        }

        rule.onNodeWithText("举报").performClick()
        HANIME_REPORT_REASONS.forEach { rule.onNodeWithText(it.label).assertExists() }
        rule.onNodeWithText(HANIME_REPORT_REASONS[2].label).performClick()
        rule.onNodeWithText("提交举报").performClick()
        rule.onNodeWithText("举报结果未确认，请勿重复提交").assertExists()
        rule.onNodeWithText("关闭").performClick()
        rule.onNodeWithText("举报结果未确认").assertIsNotEnabled()
        rule.runOnIdle { assertEquals(listOf(HANIME_REPORT_REASONS[2].key), submittedReasons) }
    }

    @Test fun explicitRejectionLeavesReportAvailableForRetry() {
        var submitted = 0
        val post = DiscussionPost(
            "54", "Demo", "", "Body", reportableId = "comment-54", reportableType = "video_comment"
        )
        rule.setContent {
            DiscussionPanel(
                load = { DiscussionPage(listOf(post), null) },
                report = { _, _ ->
                    submitted++
                    if (submitted == 1) throw HanimeReportRejectedException("HTTP 403")
                    throw HanimeReportUncertainException("结果未确认")
                }
            )
        }

        rule.onNodeWithText("举报").performClick()
        rule.onNodeWithText(HANIME_REPORT_REASONS.first().label).performClick()
        rule.onNodeWithText("提交举报").performClick()
        rule.onNodeWithText("HTTP 403").assertExists()
        rule.onNodeWithText("提交举报").performClick()
        rule.onNodeWithText("关闭").assertExists()
        rule.runOnIdle { assertEquals(2, submitted) }
    }
}
