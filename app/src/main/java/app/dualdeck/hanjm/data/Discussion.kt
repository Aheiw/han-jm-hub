/*
 * Video discussion parsing adapted from Han1meViewer Parser.kt (Apache-2.0).
 * Copyright (c) 2021 Yenaly Liew. Modified to share a read-only model with JM.
 */
package app.dualdeck.hanjm.data

import io.github.jukomu.jmcomic.api.model.JmComment
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal data class DiscussionPost(
    val id: String, val author: String, val date: String, val text: String,
    val spoiler: Boolean = false, val replies: List<DiscussionPost>? = emptyList(),
    val reportableId: String? = null, val reportableType: String? = null,
    val avatarUrl: String? = null, val voteUpCount: Int? = null, val voteDownCount: Int? = null,
    val replyCount: Int = 0, val hanimeVote: HanimeCommentVote? = null,
    val hanimeParentId: String? = null
) {
    val hanimeReplyTargetId: String
        get() = hanimeVote?.foreignId ?: id

    val reportKey: String?
        get() = if (!reportableId.isNullOrBlank() && !reportableType.isNullOrBlank()) {
            "$reportableType\u0000$reportableId"
        } else null
}

internal data class DiscussionPublishResult(
    val comment: DiscussionPost? = null,
    val commentCount: Int? = null,
    val parentCommentId: String? = null
)

internal data class HanimeCommentVote(
    val foreignId: String,
    val foreignType: String,
    val likesCount: Int,
    val likesSum: Int,
    val liked: Boolean,
    val disliked: Boolean
)

internal enum class DiscussionSort(val label: String) {
    DEFAULT("默认排序"),
    NEWEST("最新优先"),
    OLDEST("最早优先"),
    MOST_REPLIES("最多回复"),
    MOST_LIKES("最多赞"),
    MOST_DISLIKES("最多踩")
}

internal fun sortDiscussionPosts(posts: List<DiscussionPost>, sort: DiscussionSort): List<DiscussionPost> =
    when (sort) {
        DiscussionSort.DEFAULT -> posts
        DiscussionSort.NEWEST -> posts.sortedBy { it.date.relativeMinutes() }
        DiscussionSort.OLDEST -> posts.sortedByDescending { it.date.relativeMinutes() }
        DiscussionSort.MOST_REPLIES -> posts.sortedByDescending { it.replyCount }
        DiscussionSort.MOST_LIKES -> posts.sortedByDescending { it.voteUpCount ?: 0 }
        DiscussionSort.MOST_DISLIKES -> posts.sortedBy { it.voteUpCount ?: 0 }
    }

private fun String.relativeMinutes(): Long {
    val value = trim()
    val number = Regex("""\d+""").find(value)?.value?.toLongOrNull() ?: return 0L
    return when {
        listOf("分鐘前", "分钟前").any(value::contains) -> number
        listOf("小時前", "小时前").any(value::contains) -> number * 60
        listOf("天前").any(value::contains) -> number * 60 * 24
        listOf("週前", "周前").any(value::contains) -> number * 60 * 24 * 7
        listOf("個月前", "个月前").any(value::contains) -> number * 60 * 24 * 30
        listOf("年前").any(value::contains) -> number * 60 * 24 * 365
        else -> 0L
    }
}

internal fun DiscussionPost.afterHanimeVote(positive: Boolean): DiscussionPost {
    val vote = hanimeVote ?: return this
    val wasSelected = if (positive) vote.liked else vote.disliked
    val nextScore = (voteUpCount ?: 0) + if (wasSelected) {
        if (positive) -1 else 1
    } else {
        if (positive) 1 else -1
    }
    return copy(
        voteUpCount = nextScore.coerceAtLeast(0),
        hanimeVote = vote.copy(
            liked = positive && !wasSelected,
            disliked = !positive && !wasSelected
        )
    )
}

internal data class DiscussionPage(val posts: List<DiscussionPost>, val next: Int?, val total: Int? = null)

internal data class HanimeReportReason(val key: String, val label: String)

internal val HANIME_REPORT_REASONS = listOf(
    HanimeReportReason("煽動仇恨或惡意內容", "煽动仇恨或恶意内容"),
    HanimeReportReason("暴力或令人反感的內容", "暴力或令人反感的内容"),
    HanimeReportReason("廣告內容或垃圾內容", "广告内容或垃圾内容"),
    HanimeReportReason("其他檢舉理由", "其他检举理由")
)

internal fun JmComment.post(includeReplies: Boolean = true): DiscussionPost = DiscussionPost(
    commentId.orEmpty(), nickname.orEmpty().ifBlank { username.orEmpty() }, postDate.orEmpty(),
    content.orEmpty(), isSpoiler, if (includeReplies) replys.orEmpty().map { it.post(false) } else emptyList(),
    avatarUrl = photo?.takeIf(String::isNotBlank),
    voteUpCount = voteUp,
    voteDownCount = voteDown
)

internal object VideoDiscussion {
    private fun parseBlock(node: Element, replyIndex: Int? = null, voteNode: Element = node): DiscussionPost? {
        val labels = node.getElementsByClass("comment-index-text")
        val author = labels.firstOrNull()?.selectFirst("a")?.ownText() ?: return null
        val date = labels.firstOrNull()?.selectFirst("span")?.ownText().orEmpty()
        val text = labels.getOrNull(1)?.text() ?: return null
        val id = replyIndex?.toString() ?: node.attr("data-comment-id").ifBlank {
            node.selectFirst("div[id^=reply-section-wrapper]")?.id()?.substringAfterLast("-").orEmpty()
        }
        if (id.isBlank() || !id.all(Char::isDigit)) return null
        val replyButton = node.selectFirst("div[class^=load-replies-btn]")
        val replyCount = Regex("""\d+""").find(replyButton?.text().orEmpty())?.value?.toIntOrNull() ?: 0
        val loadReplies = replyIndex == null && replyButton != null
        val reportButton = node.selectFirst("span.report-btn")
        val voteForm = voteNode.getElementById("comment-like-form-wrapper") ?: voteNode
        val foreignId = voteForm.selectFirst("input[name=foreign_id], #foreign_id")
            ?.attr("value")?.takeIf(String::isNotBlank)
        val likesCount = voteForm.selectFirst("input[name=comment-likes-count]")
            ?.attr("value")?.toIntOrNull()
        val likesSum = voteForm.selectFirst("input[name=comment-likes-sum]")
            ?.attr("value")?.toIntOrNull()
        val isPositive = voteForm.selectFirst("input[name=is_positive], #is_positive")
            ?.attr("value") == "1"
        val liked = voteForm.selectFirst("input[name=like-comment-status]")
            ?.attr("value") == "1"
        val disliked = voteForm.selectFirst("input[name=unlike-comment-status]")
            ?.attr("value") == "1"
        val voteCount = voteForm.select("span[style]").getOrNull(1)?.text()?.toIntOrNull()
        return DiscussionPost(
            id = id,
            author = author,
            date = date,
            text = text,
            replies = if (loadReplies) null else emptyList(),
            reportableId = reportButton?.attr("data-reportable-id")?.takeIf(String::isNotBlank),
            reportableType = reportButton?.attr("data-reportable-type")?.takeIf(String::isNotBlank),
            avatarUrl = node.selectFirst("img")?.let {
                it.absUrl("src").ifBlank { it.attr("src") }.takeIf(String::isNotBlank)
            },
            voteUpCount = voteCount,
            replyCount = replyCount,
            hanimeVote = if (foreignId != null && likesCount != null && likesSum != null) {
                HanimeCommentVote(
                    foreignId = foreignId,
                    foreignType = if (replyIndex == null) "comment" else "reply",
                    likesCount = likesCount,
                    likesSum = likesSum,
                    liked = liked,
                    disliked = disliked
                )
            } else null
        )
    }

    fun page(response: String, offset: Int): DiscussionPage {
        val data = JSONObject(response)
        val first = data.has("comments")
        val body = Jsoup.parse(data.getString(if (first) "comments" else "items_html"), "https://hanime1.me/").body()
        val marker = body.getElementById("comment-scroll-sentinel")
        val more = if (first) marker?.attr("data-has-more") == "1" else data.optBoolean("has_more")
        val next = if (first) marker?.attr("data-next-offset")?.toIntOrNull() else data.optInt("next_offset", -1)
        val posts = body.getElementsByClass("comment-item-block").mapNotNull { parseBlock(it) }
        return DiscussionPage(posts, next?.takeIf { more && it > offset && posts.isNotEmpty() })
    }

    fun replies(response: String, parentId: String? = null): List<DiscussionPost> {
        val root = Jsoup.parse(JSONObject(response).getString("replies"), "https://hanime1.me/").body()
        return root.selectFirst("div[id^=reply-start]")?.children().orEmpty()
            .chunked(2).mapIndexedNotNull { index, pair ->
                pair.firstOrNull()?.let { parseBlock(it, index, pair.getOrNull(1) ?: it)?.copy(hanimeParentId = parentId) }
            }
    }

    fun published(response: String, parentId: String? = null): DiscussionPublishResult {
        val data = JSONObject(response)
        val html = data.optString("single_video_comment")
        require(html.isNotBlank()) { "站点没有确认评论提交结果" }
        val body = Jsoup.parse(html, "https://hanime1.me/").body()
        val comment = if (parentId == null) {
            body.selectFirst(".comment-item-block")?.let { parseBlock(it) }
        } else {
            val basic = body.children().firstOrNull()
            val vote = body.children().getOrNull(1)
            if (basic == null || vote == null) null
            else parseBlock(basic, replyIndex = 0, voteNode = vote)?.copy(hanimeParentId = parentId)
        }
        val returnedParent = data.optString("comment_id").takeIf(String::isNotBlank)
        if (parentId != null) check(returnedParent == parentId) { "站点返回了不同的回复目标" }
        return DiscussionPublishResult(
            comment = comment,
            commentCount = data.optInt("comment_count", -1).takeIf { it >= 0 },
            parentCommentId = returnedParent
        )
    }
}
