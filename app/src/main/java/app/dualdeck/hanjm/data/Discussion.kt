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
    val spoiler: Boolean = false, val replies: List<DiscussionPost>? = emptyList()
)

internal data class DiscussionPage(val posts: List<DiscussionPost>, val next: Int?, val total: Int? = null)

internal fun JmComment.post(includeReplies: Boolean = true): DiscussionPost = DiscussionPost(
    commentId.orEmpty(), nickname.orEmpty().ifBlank { username.orEmpty() }, postDate.orEmpty(),
    content.orEmpty(), isSpoiler, if (includeReplies) replys.orEmpty().map { it.post(false) } else emptyList()
)

internal object VideoDiscussion {
    private fun parseBlock(node: Element, replyIndex: Int? = null): DiscussionPost? {
        val labels = node.getElementsByClass("comment-index-text")
        val author = labels.firstOrNull()?.selectFirst("a")?.ownText() ?: return null
        val date = labels.firstOrNull()?.selectFirst("span")?.ownText().orEmpty()
        val text = labels.getOrNull(1)?.text() ?: return null
        val id = replyIndex?.toString() ?: node.attr("data-comment-id").ifBlank {
            node.selectFirst("div[id^=reply-section-wrapper]")?.id()?.substringAfterLast("-").orEmpty()
        }
        if (id.isBlank() || !id.all(Char::isDigit)) return null
        val loadReplies = replyIndex == null && node.selectFirst("div[class^=load-replies-btn]") != null
        return DiscussionPost(id, author, date, text, replies = if (loadReplies) null else emptyList())
    }

    fun page(response: String, offset: Int): DiscussionPage {
        val data = JSONObject(response)
        val first = data.has("comments")
        val body = Jsoup.parse(data.getString(if (first) "comments" else "items_html")).body()
        val marker = body.getElementById("comment-scroll-sentinel")
        val more = if (first) marker?.attr("data-has-more") == "1" else data.optBoolean("has_more")
        val next = if (first) marker?.attr("data-next-offset")?.toIntOrNull() else data.optInt("next_offset", -1)
        val posts = body.getElementsByClass("comment-item-block").mapNotNull { parseBlock(it) }
        return DiscussionPage(posts, next?.takeIf { more && it > offset && posts.isNotEmpty() })
    }

    fun replies(response: String): List<DiscussionPost> {
        val root = Jsoup.parse(JSONObject(response).getString("replies")).body()
        return root.selectFirst("div[id^=reply-start]")?.children().orEmpty()
            .chunked(2).mapIndexedNotNull { index, pair -> parseBlock(pair.first(), index) }
    }
}
