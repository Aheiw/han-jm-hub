/*
 * Search and watch endpoints follow Han1meViewer's HanimeBaseService.kt.
 * Copyright (c) 2021 Yenaly Liew.
 * Licensed under Apache-2.0. Modified for cancellable OkHttp requests and DualDeck policy.
 */
package app.dualdeck.hanjm.data

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import org.jsoup.Jsoup

internal enum class VideoShelf(val path: String, val title: String) {
    LIKES("likes", "喜欢的视频"), LATER("saves", "稍后观看"),
    HISTORY("histories", "观看历史"), UPLOADS("uploaded", "我的投稿"), SUBSCRIPTIONS("subscriptions", "我的订阅"),
    PLAYLISTS("playlists", "播放列表");

    fun route(owner: String) = if (this == SUBSCRIPTIONS) path else "user/$owner/$path"
}

internal data class VideoFilters(
    val terms: Map<String, Set<String>> = emptyMap(), val broad: Boolean = false
) : java.io.Serializable

internal class HanimeRepository(
    private val client: OkHttpClient = defaultClient,
    private val siteCookies: (String) -> String? = { CookieManager.getInstance().getCookie(it) }
) {
    private val signedClient = client.newBuilder().followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false).build()
    suspend fun search(query: String, page: Int, catalog: Boolean = false, tag: String? = null,
        filters: VideoFilters = VideoFilters()): HanimeSearchPage {
        require(page >= 1)
        val home = query.isBlank() && page == 1 && tag == null && filters == VideoFilters()
        val url = if (!catalog && home) {
            baseUrl
        } else {
            baseUrl.newBuilder()
                .addPathSegment("search")
                .addQueryParameter("page", page.toString())
                .apply {
                    if (query.isNotBlank()) addQueryParameter("query", query.trim())
                    if (!tag.isNullOrBlank()) addQueryParameter("tags[]", tag)
                    if (filters.broad) addQueryParameter("broad", "on")
                    filters.terms.forEach { (name, values) ->
                        values.forEach { value -> addQueryParameter(name, value) }
                    }
                }
                .build()
        }
        val html = fetch(url, account = true)
        val result = withContext(Dispatchers.Default) { HanimeSiteParser.parseSearchPage(html, url.toString()) }
        return if (catalog && home && result.items.isEmpty()) search("", 1) else result
    }

    suspend fun video(videoCode: String): HanimeVideoDetail {
        require(HanimeSiteParser.videoCodeFromUrl(hanimeWatchUrl(videoCode)) == videoCode) {
            "无效的视频编号"
        }
        val url = watchUrl(videoCode)
        val html = fetch(url, account = true)
        return withContext(Dispatchers.Default) {
            HanimeSiteParser.parseVideoDetail(html, videoCode, url.toString())
        }
    }

    suspend fun profileId(): String? {
        if (siteCookies(baseUrl.toString()).isNullOrBlank()) return null
        val html = fetch(baseUrl, account = true)
        return withContext(Dispatchers.Default) { HanimeSiteParser.profileId(html) }
    }

    suspend fun playlists(owner: String, page: Int): Pair<List<PlaylistChoice>, Int> {
        require(page > 0 && owner.matches(Regex("[0-9]+")))
        val url = baseUrl.newBuilder().addPathSegments(VideoShelf.PLAYLISTS.route(owner))
            .addQueryParameter("page", page.toString()).build()
        val html = fetch(url, account = true)
        return withContext(Dispatchers.Default) { HanimeSiteParser.playlists(html, owner) }
    }

    suspend fun shelf(owner: String, shelf: VideoShelf, page: Int, list: String? = null): HanimeSearchPage {
        require(page > 0 && owner.matches(Regex("[0-9]+")))
        require((shelf == VideoShelf.PLAYLISTS) == (list != null))
        val url = baseUrl.newBuilder().apply {
            if (list == null) addPathSegments(shelf.route(owner))
            else addPathSegment("playlist").addQueryParameter("list", list)
        }.addQueryParameter("page", page.toString())
            .apply { if (shelf == VideoShelf.HISTORY) addQueryParameter("sort", "latest") }.build()
        val html = fetch(url, account = true)
        return withContext(Dispatchers.Default) {
            HanimeSiteParser.parseAccountList(html, owner, shelf == VideoShelf.SUBSCRIPTIONS, list != null)
        }
    }

    private suspend fun checkedForm(code: String, expected: VideoActions): Pair<VideoActions, String> {
        require(HanimeSiteParser.videoCodeFromUrl(hanimeWatchUrl(code)) == code)
        val url = watchUrl(code)
        val html = fetch(url, account = true)
        val body = withContext(Dispatchers.Default) { Jsoup.parse(html).body() }
        val current = checkNotNull(HanimeSiteParser.parseActions(body))
        check(current.user == expected.user)
        val token = body.selectFirst("input[name=_token]")?.attr("value").orEmpty()
        check(token.isNotBlank())
        return current to token
    }

    suspend fun publish(code: String, expected: VideoActions, parent: String?, text: String) {
        require(text.isNotBlank() && (parent == null || parent.matches(Regex("[0-9]+"))))
        val (current, token) = checkedForm(code, expected)
        val form = FormBody.Builder().add("_token", token).apply {
            if (parent == null) {
                add("comment-user-id", current.user)
                add("comment-type", "video")
                add("comment-foreign-id", code)
                add("comment-text", text.trim())
                add("comment-count", "1")
            } else {
                add("reply-comment-id", parent)
                add("reply-comment-text", text.trim())
            }
        }.build()
        val action = checkNotNull(baseUrl.resolve(if (parent == null) "createComment" else "replyComment"))
        val response = fetch(action, true, form, token, watchUrl(code).toString())
        val result = org.json.JSONObject(response)
        check(result.optString("single_video_comment").isNotBlank())
        if (parent != null) check(result.optString("comment_id") == parent)
    }

    suspend fun subscribe(code: String, expected: VideoActions): VideoActions {
        val (current, token) = checkedForm(code, expected)
        val artist = checkNotNull(current.subscription)
        check(artist.artist == expected.subscription?.artist)
        if (artist.subscribed != expected.subscription?.subscribed) return current
        val form = FormBody.Builder().add("_token", token).add("subscribe-user-id", current.user)
            .add("subscribe-artist-id", artist.artist)
            .add("subscribe-status", if (artist.subscribed) "1" else "").build()
        fetch(checkNotNull(baseUrl.resolve("subscribe")), true, form, token, watchUrl(code).toString())
        val updated = checkNotNull(video(code).actions)
        check(updated.user == expected.user && updated.subscription?.artist == artist.artist &&
            updated.subscription.subscribed != artist.subscribed)
        return updated
    }

    // Form fields follow Han1meViewer's HanimeMyListService.
    suspend fun changeList(code: String, expected: VideoActions, like: Boolean, playlist: String? = null): VideoActions {
        require(!like || playlist == null)
        val url = watchUrl(code)
        val (current, token) = checkedForm(code, expected)
        val old = expected.selected(like, playlist)
        val actual = current.selected(like, playlist)
        if (actual != old) return current
        val form = FormBody.Builder().add("_token", token).apply {
            if (like) {
                add("like-foreign-id", code)
                add("like-status", if (old) "1" else "")
                add("like-user-id", current.user)
                add("like-is-positive", "1")
            } else {
                add("input_id", playlist ?: "save")
                add("video_id", code)
                add("is_checked", (!old).toString())
                add("user_id", "")
            }
        }.build()
        val action = checkNotNull(baseUrl.resolve(if (like) "like" else "save"))
        fetch(action, account = true, form = form, csrf = token, referer = url.toString())
        val updated = checkNotNull(video(code).actions)
        check(updated.user == expected.user && updated.selected(like, playlist) == !old)
        return updated
    }

    suspend fun comments(code: String, offset: Int): DiscussionPage {
        val url = baseUrl.newBuilder().addPathSegment("loadComment")
            .addQueryParameter("type", "video").addQueryParameter("id", code)
            .apply { if (offset > 0) addQueryParameter("offset", offset.toString()) }.build()
        val json = fetch(url, account = true, referer = watchUrl(code).toString())
        return withContext(Dispatchers.Default) { VideoDiscussion.page(json, offset) }
    }

    suspend fun replies(code: String, parent: String): List<DiscussionPost> {
        val url = baseUrl.newBuilder().addPathSegment("loadReplies").addQueryParameter("id", parent).build()
        val json = fetch(url, account = true, referer = watchUrl(code).toString())
        return withContext(Dispatchers.Default) { VideoDiscussion.replies(json) }
    }

    suspend fun videoTags(videoCode: String): List<String> {
        require(HanimeSiteParser.videoCodeFromUrl(hanimeWatchUrl(videoCode)) == videoCode) {
            "无效的视频编号"
        }
        val html = fetch(watchUrl(videoCode), account = true)
        return withContext(Dispatchers.Default) { HanimeSiteParser.parseVideoTags(html) }
    }

    private fun watchUrl(videoCode: String): HttpUrl = baseUrl.newBuilder()
        .addPathSegment("watch")
        .addQueryParameter("v", videoCode)
        .build()

    private suspend fun fetch(
        url: HttpUrl, account: Boolean = false, form: FormBody? = null,
        csrf: String = "", referer: String = HANIME_HOME_URL
    ): String = suspendCancellableCoroutine { continuation ->
        require(url.isHttps && url.host == baseUrl.host && url.port == baseUrl.port)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", referer)
            .apply {
                if (account) siteCookies(url.toString())?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
                if (form != null) {
                    header("X-CSRF-TOKEN", csrf)
                    post(form)
                }
            }
            .build()
        val call = (if (account) signedClient else client).newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (!continuation.isActive) return
                    val finalUrl = response.request.url
                    if (!isHanimeUrl(finalUrl.toString())) {
                        continuation.resumeWith(
                            Result.failure(IOException("站点将请求重定向到了不受支持的地址"))
                        )
                    } else if (!response.isSuccessful) {
                        continuation.resumeWith(
                            Result.failure(IOException("站点请求失败（HTTP ${response.code}）"))
                        )
                    } else {
                        val body = response.body
                        if (body == null) {
                            continuation.resumeWith(
                                Result.failure(IOException("站点未返回页面内容"))
                            )
                        } else {
                            val result = runCatching { body.string() }
                            if (continuation.isActive) continuation.resumeWith(result)
                        }
                    }
                }
            }
        })
    }

    companion object {
        val baseUrl = HANIME_HOME_URL.toHttpUrl()
        val defaultClient = OkHttpClient.Builder()
            .followRedirects(true)
            .callTimeout(java.time.Duration.ofSeconds(20))
            .build()
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/149.0.0.0 Mobile Safari/537.36"
    }
}

private fun isHanimeUrl(rawUrl: String): Boolean = runCatching {
    val url = rawUrl.toHttpUrl()
    url.isHttps && url.host in setOf("hanime1.me", "www.hanime1.me")
}.getOrDefault(false)
