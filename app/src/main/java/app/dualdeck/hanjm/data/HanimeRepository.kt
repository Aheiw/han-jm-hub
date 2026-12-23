/*
 * Search and watch endpoints follow Han1meViewer's HanimeBaseService.kt.
 * Copyright (c) 2021 Yenaly Liew.
 * Licensed under Apache-2.0. Modified for cancellable OkHttp requests and DualDeck policy.
 */
package app.dualdeck.hanjm.data

import app.dualdeck.hanjm.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.CancellationException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup

internal enum class VideoShelf(val path: String, val title: String) {
    LIKES("likes", "喜欢的视频"), LATER("saves", "稍后观看"),
    HISTORY("histories", "观看历史"), UPLOADS("uploaded", "我的投稿"),
    UPLOADING("uploading", "审核中"), SUBSCRIPTIONS("subscriptions", "我的订阅"),
    PLAYLISTS("playlists", "播放列表");

    fun route(owner: String) = if (this == SUBSCRIPTIONS) path else "user/$owner/$path"
}

internal data class VideoFilters(
    val terms: Map<String, Set<String>> = emptyMap(), val broad: Boolean = false
) : java.io.Serializable

internal data class HanimeAccountSnapshot(
    val resolved: Boolean = false,
    val owner: String? = null,
    val revision: Long = 0
)

internal object HanimeAccountSession {
    private val mutableState = MutableStateFlow(HanimeAccountSnapshot())
    val state: StateFlow<HanimeAccountSnapshot> = mutableState

    fun resolve(owner: String?) {
        val current = mutableState.value
        if (current.resolved && current.owner == owner) return
        mutableState.value = HanimeAccountSnapshot(
            resolved = true,
            owner = owner,
            revision = current.revision + 1
        )
    }
}

internal class HanimeReportRejectedException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

internal class HanimeReportUncertainException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

internal class HanimeVoteUncertainException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

internal const val HANIME_CLOUDFLARE_CHALLENGE_ERROR =
    "Han1me 要求完成站点验证（HTTP 403）"

internal class HanimeHttpStatusException(
    val statusCode: Int,
    cfMitigated: String? = null,
    requestUrl: String? = null
) : IOException(
    if (statusCode == 403 && cfMitigated.equals("challenge", ignoreCase = true)) {
        HANIME_CLOUDFLARE_CHALLENGE_ERROR
    } else {
        "站点请求失败（HTTP $statusCode）"
    }
) {
    val cloudflareChallenge =
        statusCode == 403 && cfMitigated.equals("challenge", ignoreCase = true)
    val verificationUrl = requestUrl?.takeIf { cloudflareChallenge }
        ?.let(::hanimeVerificationUrl)
}

internal fun hanimeVerificationUrl(rawUrl: String?): String? = rawUrl?.let {
    runCatching { it.toHttpUrl() }.getOrNull()?.takeIf { url ->
        url.isHttps && url.port == 443 &&
            url.host in setOf("hanime1.me", "www.hanime1.me") &&
            url.encodedUsername.isEmpty() && url.encodedPassword.isEmpty()
    }?.newBuilder()?.fragment(null)?.build()?.toString()
}
private class HanimeVoteNotAppliedException(message: String) : IOException(message)

private data class PendingHanimeVote(
    val owner: String,
    val code: String,
    val parentId: String?,
    val foreignId: String,
    val foreignType: String,
    val beforeLiked: Boolean,
    val beforeDisliked: Boolean,
    val positive: Boolean
) {
    val key = "$owner\u0000$foreignType\u0000$foreignId"
    val appliedLiked get() = positive && !(if (positive) beforeLiked else beforeDisliked)
    val appliedDisliked get() = !positive && !(if (positive) beforeLiked else beforeDisliked)
}

internal class HanimeRepository(
    private val client: OkHttpClient = defaultClient,
    private val writeCookie: (String, String) -> Unit = { url, cookie ->
        CookieManager.getInstance().setCookie(url, cookie)
        CookieManager.getInstance().flush()
    },
    private val siteCookies: (String) -> String? = { CookieManager.getInstance().getCookie(it) }
) {
    private val noRedirectClient = client.newBuilder().followRedirects(false)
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
        if (siteCookies(baseUrl.toString()).isNullOrBlank()) {
            HanimeAccountSession.resolve(null)
            return null
        }
        val html = fetch(baseUrl, account = true)
        return withContext(Dispatchers.Default) { HanimeSiteParser.profileId(html) }
            .also(HanimeAccountSession::resolve)
    }

    suspend fun playlists(owner: String, page: Int): Pair<List<PlaylistChoice>, Int> {
        require(page > 0 && owner.matches(Regex("[0-9]+")))
        val url = baseUrl.newBuilder().addPathSegments(VideoShelf.PLAYLISTS.route(owner))
            .addQueryParameter("page", page.toString()).build()
        val html = fetch(url, account = true)
        return withContext(Dispatchers.Default) { HanimeSiteParser.playlists(html, owner) }
    }

    suspend fun shelf(owner: String, shelf: VideoShelf, page: Int, list: String? = null,
        historySort: HanimeHistorySort = HanimeHistorySort.LATEST): HanimeSearchPage {
        require(page > 0 && owner.matches(Regex("[0-9]+")))
        require((shelf == VideoShelf.PLAYLISTS) == (list != null))
        val url = baseUrl.newBuilder().apply {
            if (list == null) addPathSegments(shelf.route(owner))
            else addPathSegment("playlist").addQueryParameter("list", list)
        }.addQueryParameter("page", page.toString())
            .apply {
                if (shelf == VideoShelf.HISTORY || shelf == VideoShelf.UPLOADS || shelf == VideoShelf.UPLOADING) {
                    addQueryParameter("sort", historySort.wire)
                }
            }.build()
        val html = fetch(url, account = true)
        return withContext(Dispatchers.Default) {
            HanimeSiteParser.parseAccountList(
                html, owner, shelf == VideoShelf.SUBSCRIPTIONS, list != null,
                uploading = shelf == VideoShelf.UPLOADING
            )
        }
    }

    suspend fun nativeLogin(email: String, password: String): String {
        require(email.isNotBlank() && password.isNotBlank()) { "请输入邮箱和密码" }
        val url = checkNotNull(baseUrl.resolve("login"))
        val loginPage = Jsoup.parse(fetch(url, account = true), HANIME_HOME_URL).body()
        val token = HanimeManagementParser.token(loginPage)
        val form = FormBody.Builder().add("_token", token)
            .add("email", email.trim()).add("password", password).build()
        fetch(url, true, form, token, url.toString(), allowSameSiteRedirect = true)
        return checkNotNull(profileId()) { "登录未确认，请核对账号密码或使用网页登录完成验证" }
    }

    suspend fun useManualCookies(raw: String): String {
        HanimeManagementParser.cookiePairs(raw).forEach { (name, value) ->
            writeCookie(HANIME_HOME_URL, "$name=$value; Path=/; Secure; HttpOnly; SameSite=Lax")
        }
        return checkNotNull(profileId()) { "Cookie 未能确认登录，请检查是否过期" }
    }

    fun logout() {
        val authCookies = setOf("hanime1_session", "remember_web", "xsrf-token")
        listOf(HANIME_HOME_URL, "https://www.hanime1.me/").forEach { url ->
            siteCookies(url).orEmpty().split(';').map { it.substringBefore('=').trim() }
                .filter { it.lowercase() in authCookies }
                .distinct().forEach { name ->
                    listOf("", "; Domain=hanime1.me", "; Domain=.hanime1.me").forEach { domain ->
                        writeCookie(url, "$name=; Max-Age=0; Path=/; Secure$domain")
                    }
                }
        }
    }

    suspend fun accountProfile(owner: String): HanimeAccountProfile {
        require(owner.matches(Regex("[0-9]+")))
        val url = baseUrl.newBuilder().addPathSegments("user/$owner/edit").build()
        return HanimeManagementParser.profile(fetch(url, account = true), owner)
    }

    private suspend fun accountForm(owner: String): Pair<HanimeAccountProfile, String> {
        require(owner.matches(Regex("[0-9]+")))
        val url = baseUrl.newBuilder().addPathSegments("user/$owner/edit").build()
        val html = fetch(url, account = true)
        return HanimeManagementParser.profile(html, owner) to
            HanimeManagementParser.token(HanimeManagementParser.body(html, owner))
    }

    suspend fun updateAccountName(owner: String, name: String): HanimeAccountProfile {
        require(name.isNotBlank()) { "昵称不能为空" }
        val (before, token) = accountForm(owner)
        if (before.name == name.trim()) return before
        val pending = PendingHanimeMutation.ProfileName(owner, before.name, name.trim())
        val form = FormBody.Builder().add("_token", token).add("_method", "patch")
            .add("type", "profile").add("name", name.trim()).build()
        return accountMutation(pending) {
            HanimeManagementParser.checkSubmission(fetch(
                baseUrl.newBuilder().addPathSegments("user/$owner").build(), true, form, token,
                allowSameSiteRedirect = true
            ))
            accountProfile(owner).also { check(it.name == name.trim()) { "昵称修改结果未确认" } }
        }
    }

    suspend fun updateAccountPassword(owner: String, old: String, password: String, confirm: String) {
        require(old.isNotEmpty() && password.isNotEmpty()) { "请输入原密码和新密码" }
        require(password == confirm) { "两次新密码不一致" }
        val (_, token) = accountForm(owner)
        val form = FormBody.Builder().add("_token", token).add("_method", "patch")
            .add("type", "password").add("password_old", old).add("password_new", password)
            .add("password_new_confirm", confirm).build()
        accountMutation(PendingHanimeMutation.Password(owner)) {
            val confirmed = HanimeManagementParser.checkSubmission(fetch(
                baseUrl.newBuilder().addPathSegments("user/$owner").build(), true, form, token,
                allowSameSiteRedirect = true
            ))
            check(confirmed) { "密码修改请求已发送，但网站未明确确认，请先在网页登录核对" }
        }
    }

    suspend fun updateAccountAvatar(owner: String, bytes: ByteArray, mime: String): HanimeAccountProfile {
        require(bytes.isNotEmpty() && bytes.size <= 10 * 1024 * 1024) { "头像须小于 10 MB" }
        require(mime in setOf("image/jpeg", "image/png", "image/webp")) { "请选择 JPG、PNG 或 WebP 图片" }
        val (before, token) = accountForm(owner)
        val extension = when (mime) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("_token", token).addFormDataPart("_method", "patch")
            .addFormDataPart("type", "photo")
            .addFormDataPart("photo", "avatar.$extension", bytes.toRequestBody(mime.toMediaType())).build()
        return accountMutation(PendingHanimeMutation.Avatar(owner, before.avatar)) {
            val confirmed = HanimeManagementParser.checkSubmission(fetch(
                baseUrl.newBuilder().addPathSegments("user/$owner").build(), true, form, token,
                allowSameSiteRedirect = true
            ))
            accountProfile(owner).also {
                check(confirmed || it.avatar.isNotBlank() && it.avatar != before.avatar) {
                    "头像修改请求已发送，但无法确认，请刷新核对"
                }
            }
        }
        HanimeAccountSession.resolve(null)
    }

    private suspend fun allPlaylists(owner: String): Pair<List<PlaylistChoice>, String> {
        require(owner.matches(Regex("[0-9]+")))
        val entries = mutableListOf<PlaylistChoice>()
        var token = ""
        var page = 1
        var pages: Int
        do {
            val url = baseUrl.newBuilder().addPathSegments("user/$owner/playlists")
                .addQueryParameter("page", page.toString()).build()
            val html = fetch(url, account = true)
            val body = HanimeManagementParser.body(html, owner)
            token = HanimeManagementParser.token(body)
            val result = HanimeSiteParser.playlists(html, owner)
            entries += result.first
            pages = result.second
            check(pages <= 1000) { "播放列表页数异常，操作已停止" }
            page++
        } while (page <= pages)
        return entries.distinctBy(PlaylistChoice::code) to token
    }

    suspend fun managedPlaylist(owner: String, code: String, page: Int): HanimeManagedPlaylist {
        require(page > 0 && code.matches(Regex("[A-Za-z0-9_-]+")))
        val (lists, _) = allPlaylists(owner)
        val selected = checkNotNull(lists.singleOrNull { it.code == code }) { "播放列表不属于当前账号或已被删除" }
        val url = baseUrl.newBuilder().addPathSegment("playlist")
            .addQueryParameter("list", code).addQueryParameter("page", page.toString()).build()
        return HanimeManagementParser.playlist(fetch(url, account = true), owner, code, selected.title)
    }

    suspend fun createPlaylist(owner: String, title: String, description: String, video: String = ""): PlaylistChoice {
        require(title.isNotBlank()) { "列表名称不能为空" }
        require(video.isEmpty() || HanimeSiteParser.videoCodeFromUrl(hanimeWatchUrl(video)) == video)
        val (before, token) = allPlaylists(owner)
        val beforeIds = before.mapTo(mutableSetOf(), PlaylistChoice::code)
        val form = FormBody.Builder().add("_token", token).add("create-playlist-video-id", video)
            .add("playlist-title", title.trim()).add("playlist-description", description.trim()).build()
        return accountMutation(PendingHanimeMutation.CreatePlaylist(
            owner, beforeIds, title.trim(), description.trim(), video
        )) {
            try {
                fetch(checkNotNull(baseUrl.resolve("createPlaylist")), true, form, token)
            } catch (error: HanimeHttpStatusException) {
                // Upstream documents a site bug: creation can return 500 after saving.
                if (error.statusCode != 500) throw error
            }
            val created = allPlaylists(owner).first.filter { it.code !in beforeIds && it.title == title.trim() }
            check(created.size == 1) { "新建结果未确认，请刷新列表核对，不要重复提交" }
            created.single()
        }
    }

    suspend fun modifyPlaylist(owner: String, code: String, title: String, description: String, delete: Boolean) {
        require(code.matches(Regex("[A-Za-z0-9_-]+")) && (delete || title.isNotBlank()))
        val (lists, token) = allPlaylists(owner)
        if (delete && lists.none { it.code == code }) return
        check(lists.any { it.code == code }) { "播放列表不属于当前账号或已被删除" }
        val before = managedPlaylist(owner, code, 1)
        val afterTitle = title.trim()
        val afterDescription = description.trim()
        val form = FormBody.Builder().add("_token", token).add("_method", "PUT")
            .add("playlist-title", afterTitle).add("playlist-description", afterDescription)
            .apply { if (delete) add("playlist-delete", "on") }.build()
        accountMutation(PendingHanimeMutation.ModifyPlaylist(
            owner, code, before.title, before.description, afterTitle, afterDescription, delete
        )) {
            HanimeManagementParser.checkSubmission(fetch(
                baseUrl.newBuilder().addPathSegments("playlist/$code").build(), true, form, token,
                allowSameSiteRedirect = true
            ))
            if (delete) check(allPlaylists(owner).first.none { it.code == code }) { "删除结果未确认" }
            else managedPlaylist(owner, code, 1).also {
                check(it.title == title.trim() && it.description == description.trim()) { "列表修改结果未确认" }
            }
        }
    }

    suspend fun removePlaylistVideo(owner: String, code: String, video: String, page: Int) {
        val current = managedPlaylist(owner, code, page)
        val itemId = current.itemIds[video] ?: return
        val (_, token) = allPlaylists(owner)
        accountMutation(PendingHanimeMutation.RemovePlaylistVideo(owner, code, video, itemId)) {
            val response = fetch(baseUrl.newBuilder().addPathSegments("playlist/items/$itemId").build(),
                true, csrf = token, methodName = "DELETE", acceptJson = true)
            check(org.json.JSONObject(response).optBoolean("success")) { "移除结果未确认" }
            check(!playlistContainsVideo(owner, code, video)) { "移除结果未确认" }
        }
    }

    suspend fun deleteCloudHistory(owner: String, video: String) {
        require(HanimeSiteParser.videoCodeFromUrl(hanimeWatchUrl(video)) == video)
        val (_, token) = accountForm(owner)
        accountMutation(PendingHanimeMutation.DeleteHistory(owner, video)) {
            val response = fetch(baseUrl.newBuilder().addPathSegments("user/tab-item/$video").build(),
                true, FormBody.Builder().add("tab", "histories").build(), token,
                methodName = "DELETE", acceptJson = true)
            check(org.json.JSONObject(response).optBoolean("success")) { "删除结果未确认" }
            check(!historyContainsVideo(owner, video)) { "删除结果未确认" }
        }
    }

    suspend fun reconcileAccountMutations(owner: String): List<HanimeMutationReview> {
        require(owner.matches(Regex("[0-9]+")))
        return unresolvedAccountMutations.values.filter { it.owner == owner }.map { pending ->
            if (!activeAccountMutations.add(pending.key)) {
                return@map HanimeMutationReview(pending.key, pending.label, HanimeMutationResolution.UNKNOWN)
            }
            try {
                val resolution = try {
                    reconcileMutation(pending)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    HanimeMutationResolution.UNKNOWN
                }
                if (resolution != HanimeMutationResolution.UNKNOWN) {
                    unresolvedAccountMutations.remove(pending.key, pending)
                }
                HanimeMutationReview(pending.key, pending.label, resolution)
            } finally {
                activeAccountMutations.remove(pending.key)
            }
        }
    }

    fun hasUnresolvedAccountMutations(owner: String): Boolean =
        unresolvedAccountMutations.values.any { it.owner == owner }

    fun confirmUncertainPassword(owner: String) {
        unresolvedAccountMutations.remove(PendingHanimeMutation.Password(owner).key)
    }

    fun confirmUncertainAvatar(owner: String) {
        unresolvedAccountMutations.remove("$owner:avatar")
    }

    private suspend fun reconcileMutation(pending: PendingHanimeMutation): HanimeMutationResolution = when (pending) {
        is PendingHanimeMutation.ProfileName -> {
            val actual = accountProfile(pending.owner).name
            when (actual) {
                pending.after -> HanimeMutationResolution.APPLIED
                pending.before -> HanimeMutationResolution.NOT_APPLIED
                else -> HanimeMutationResolution.UNKNOWN
            }
        }
        is PendingHanimeMutation.Password -> HanimeMutationResolution.UNKNOWN
        is PendingHanimeMutation.Avatar -> {
            val actual = accountProfile(pending.owner).avatar
            if (actual.isNotBlank() && actual != pending.before) HanimeMutationResolution.APPLIED
            else HanimeMutationResolution.UNKNOWN
        }
        is PendingHanimeMutation.CreatePlaylist -> {
            val current = allPlaylists(pending.owner).first
            val created = current.filter { it.code !in pending.beforeCodes && it.title == pending.title }
            when {
                created.size == 1 -> HanimeMutationResolution.APPLIED
                created.isEmpty() -> HanimeMutationResolution.NOT_APPLIED
                else -> HanimeMutationResolution.UNKNOWN
            }
        }
        is PendingHanimeMutation.ModifyPlaylist -> {
            val current = allPlaylists(pending.owner).first.singleOrNull { it.code == pending.code }
            if (pending.delete) {
                if (current == null) HanimeMutationResolution.APPLIED else {
                    val details = managedPlaylist(pending.owner, pending.code, 1)
                    if (details.title == pending.beforeTitle && details.description == pending.beforeDescription) {
                        HanimeMutationResolution.NOT_APPLIED
                    } else HanimeMutationResolution.UNKNOWN
                }
            } else if (current == null) {
                HanimeMutationResolution.UNKNOWN
            } else {
                val details = managedPlaylist(pending.owner, pending.code, 1)
                when {
                    details.title == pending.afterTitle && details.description == pending.afterDescription ->
                        HanimeMutationResolution.APPLIED
                    details.title == pending.beforeTitle && details.description == pending.beforeDescription ->
                        HanimeMutationResolution.NOT_APPLIED
                    else -> HanimeMutationResolution.UNKNOWN
                }
            }
        }
        is PendingHanimeMutation.RemovePlaylistVideo ->
            if (playlistContainsVideo(pending.owner, pending.code, pending.video)) {
                HanimeMutationResolution.NOT_APPLIED
            } else {
                HanimeMutationResolution.APPLIED
            }
        is PendingHanimeMutation.DeleteHistory ->
            if (historyContainsVideo(pending.owner, pending.video)) HanimeMutationResolution.NOT_APPLIED
            else HanimeMutationResolution.APPLIED
    }

    private suspend fun playlistContainsVideo(owner: String, code: String, video: String): Boolean {
        val first = managedPlaylist(owner, code, 1)
        val totalPages = first.page.totalPages
        check(totalPages in 1..MAX_RECONCILIATION_PAGES) { "播放列表页数无法核对" }
        if (video in first.itemIds) return true
        for (page in 2..totalPages) {
            if (video in managedPlaylist(owner, code, page).itemIds) return true
        }
        return false
    }

    private suspend fun historyContainsVideo(owner: String, video: String): Boolean {
        var page = 1
        var totalPages = 1
        while (page <= totalPages) {
            val result = shelf(owner, VideoShelf.HISTORY, page, historySort = HanimeHistorySort.LATEST)
            totalPages = result.totalPages
            check(totalPages in 1..MAX_RECONCILIATION_PAGES) { "观看历史页数无法核对" }
            if (result.items.any { it.videoCode == video }) return true
            page++
        }
        return false
    }

    private suspend fun <T> accountMutation(
        pending: PendingHanimeMutation,
        action: suspend () -> T
    ): T {
        if (unresolvedAccountMutations.containsKey(pending.key) ||
            !activeAccountMutations.add(pending.key)
        ) {
            throw HanimeMutationUncertainException("上次操作结果未确认，请先刷新核对，不能重复提交")
        }
        try {
            return action().also { unresolvedAccountMutations.remove(pending.key) }
        } catch (error: CancellationException) {
            unresolvedAccountMutations.putIfAbsent(pending.key, pending)
            throw error
        } catch (error: HanimeHttpStatusException) {
            if (error.statusCode in 400..499) {
                throw error
            }
            unresolvedAccountMutations[pending.key] = pending
            throw HanimeMutationUncertainException("网站未确认操作结果，请刷新核对，不要重复提交", error)
        } catch (error: HanimeFormRejectedException) {
            throw error
        } catch (error: Exception) {
            unresolvedAccountMutations[pending.key] = pending
            if (error is HanimeMutationUncertainException) throw error
            throw HanimeMutationUncertainException("网站未确认操作结果，请刷新核对，不要重复提交", error)
        } finally {
            activeAccountMutations.remove(pending.key)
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

    suspend fun publish(
        code: String,
        expected: VideoActions,
        parent: String?,
        text: String
    ): DiscussionPublishResult {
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
        return withContext(Dispatchers.Default) { VideoDiscussion.published(response, parent) }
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
        return loadComments(code, offset).also { reconcileVoteAttempts(it.posts) }
    }

    private suspend fun loadComments(code: String, offset: Int): DiscussionPage {
        val url = baseUrl.newBuilder().addPathSegment("loadComment")
            .addQueryParameter("type", "video").addQueryParameter("id", code)
            .apply { if (offset > 0) addQueryParameter("offset", offset.toString()) }.build()
        val json = fetch(url, account = true, referer = watchUrl(code).toString())
        return withContext(Dispatchers.Default) { VideoDiscussion.page(json, offset) }
    }

    suspend fun replies(code: String, parent: String): List<DiscussionPost> {
        return loadReplies(code, parent).also { reconcileVoteAttempts(it) }
    }

    private suspend fun loadReplies(code: String, parent: String): List<DiscussionPost> {
        val url = baseUrl.newBuilder().addPathSegment("loadReplies").addQueryParameter("id", parent).build()
        val json = fetch(url, account = true, referer = watchUrl(code).toString())
        return withContext(Dispatchers.Default) { VideoDiscussion.replies(json, parent) }
    }

    suspend fun voteComment(
        code: String,
        expected: VideoActions,
        comment: DiscussionPost,
        positive: Boolean
    ): DiscussionPost {
        val vote = comment.hanimeVote ?: throw IllegalArgumentException("评论不支持 Han1me 投票")
        require(vote.foreignId.matches(Regex("[0-9]+")))
        require(vote.foreignType == "comment" || vote.foreignType == "reply")
        val (_, token) = checkedForm(code, expected)
        val pending = PendingHanimeVote(
            owner = expected.user,
            code = code,
            parentId = comment.hanimeParentId,
            foreignId = vote.foreignId,
            foreignType = vote.foreignType,
            beforeLiked = vote.liked,
            beforeDisliked = vote.disliked,
            positive = positive
        )
        if (unresolvedVoteAttempts.containsKey(pending.key) || !activeVoteAttempts.add(pending.key)) {
            throw HanimeVoteUncertainException("这条评论的投票结果未确认，请刷新评论后再试")
        }
        unresolvedVoteAttempts[pending.key] = pending
        val form = FormBody.Builder()
            .add("_token", token)
            .add("foreign_type", vote.foreignType)
            .add("foreign_id", vote.foreignId)
            .add("is_positive", if (positive) "1" else "0")
            .add("comment-likes-count", vote.likesCount.toString())
            .add("comment-likes-sum", vote.likesSum.toString())
            .add("like-comment-status", if (vote.liked) "1" else "0")
            .add("unlike-comment-status", if (vote.disliked) "1" else "0")
            .build()
        try {
            fetch(
                checkNotNull(baseUrl.resolve("commentLike")),
                account = true,
                form = form,
                csrf = token,
                referer = watchUrl(code).toString()
            )
            val observed = if (vote.foreignType == "reply") {
                checkNotNull(comment.hanimeParentId) { "无法确定回复所属评论，请刷新后再试" }
                loadReplies(code, comment.hanimeParentId)
            } else {
                loadComments(code, 0).posts
            }.firstOrNull {
                val actual = it.hanimeVote
                actual != null && actual.foreignId == vote.foreignId && actual.foreignType == vote.foreignType
            } ?: throw HanimeVoteUncertainException("投票已发送，但无法读回评论状态，请刷新评论核对")
            val observedVote = checkNotNull(observed.hanimeVote)
            when {
                observedVote.liked == pending.appliedLiked &&
                    observedVote.disliked == pending.appliedDisliked -> {
                    unresolvedVoteAttempts.remove(pending.key, pending)
                    return observed
                }
                observedVote.liked == pending.beforeLiked &&
                    observedVote.disliked == pending.beforeDisliked -> {
                    unresolvedVoteAttempts.remove(pending.key, pending)
                    throw HanimeVoteNotAppliedException("评论投票状态没有变化，可以重试")
                }
                else -> throw HanimeVoteUncertainException("投票结果仍无法确认，请刷新评论后再试")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HanimeHttpStatusException) {
            if (e.statusCode in 400..499) {
                unresolvedVoteAttempts.remove(pending.key, pending)
                throw e
            }
            throw HanimeVoteUncertainException("投票结果未确认，请刷新评论后再试", e)
        } catch (e: HanimeVoteNotAppliedException) {
            unresolvedVoteAttempts.remove(pending.key, pending)
            throw e
        } catch (e: Exception) {
            unresolvedVoteAttempts[pending.key] = pending
            if (e is HanimeVoteUncertainException) throw e
            throw HanimeVoteUncertainException("投票结果未确认，请刷新评论后再试", e)
        } finally {
            activeVoteAttempts.remove(pending.key)
        }
    }

    private suspend fun reconcileVoteAttempts(posts: List<DiscussionPost>) {
        val pending = unresolvedVoteAttempts.values.toList()
        if (pending.isEmpty()) return
        val currentOwner = try {
            profileId()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        } ?: return
        val returned = posts.flatMap { post -> listOf(post) + post.replies.orEmpty() }
        pending.filter { it.owner == currentOwner && it.key !in activeVoteAttempts }.forEach { attempt ->
            val observed = returned.firstOrNull {
                val actual = it.hanimeVote
                actual != null && actual.foreignId == attempt.foreignId &&
                    actual.foreignType == attempt.foreignType &&
                    (attempt.parentId == null || it.hanimeParentId == attempt.parentId)
            }?.hanimeVote ?: return@forEach
            val before = observed.liked == attempt.beforeLiked && observed.disliked == attempt.beforeDisliked
            val applied = observed.liked == attempt.appliedLiked && observed.disliked == attempt.appliedDisliked
            if (before || applied) unresolvedVoteAttempts.remove(attempt.key, attempt)
        }
    }

    suspend fun reportComment(
        code: String,
        expected: VideoActions,
        comment: DiscussionPost,
        reason: String
    ) {
        val reportableId = comment.reportableId?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("评论缺少举报编号")
        val reportableType = comment.reportableType?.takeIf(String::isNotBlank)
            ?: throw IllegalArgumentException("评论缺少举报类型")
        require(HANIME_REPORT_REASONS.any { it.key == reason }) { "无效的举报理由" }

        val (current, token) = checkedForm(code, expected)
        val attemptKey = "${current.user}\u0000$reportableType\u0000$reportableId"
        val form = FormBody.Builder()
            .add("_token", token)
            .add("redirect-url", "")
            .add("reportable-id", reportableId)
            .add("reportable-type", reportableType)
            .add("reason", reason)
            .build()
        val action = baseUrl.newBuilder()
            .addPathSegment("user")
            .addPathSegment(current.user)
            .addPathSegment("report")
            .build()
        if (!unresolvedReportAttempts.add(attemptKey)) {
            throw HanimeReportUncertainException("之前的举报结果未确认，请勿重复提交")
        }

        try {
            fetch(action, account = true, form = form, csrf = token, referer = watchUrl(code).toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: HanimeHttpStatusException) {
            if (e.statusCode in 400..499) {
                unresolvedReportAttempts.remove(attemptKey)
                throw HanimeReportRejectedException("站点明确拒绝了举报（HTTP ${e.statusCode}），可以重试", e)
            }
            throw HanimeReportUncertainException("举报结果未确认，请勿重复提交（HTTP ${e.statusCode}）", e)
        } catch (e: Exception) {
            throw HanimeReportUncertainException("举报结果未确认，请勿重复提交", e)
        }

        throw HanimeReportUncertainException("举报请求已发送，但网站没有确认结果；为避免重复提交，此评论暂不能再次举报")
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
        url: HttpUrl, account: Boolean = false, form: RequestBody? = null,
        csrf: String = "", referer: String = HANIME_HOME_URL,
        allowSameSiteRedirect: Boolean = false,
        methodName: String = if (form == null) "GET" else "POST",
        acceptJson: Boolean = false
    ): String {
        require(isHanimeUrl(url.toString()) && url.host == baseUrl.host)
        val readOnlyGet = methodName == "GET" && form == null
        val visited = mutableSetOf<String>()
        var currentUrl = url
        var followedRedirects = 0
        while (true) {
            check(visited.add(currentUrl.toString())) { "站点跳转形成循环，已停止请求" }
            val request = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", USER_AGENT)
                .header("Referer", referer)
                .apply {
                    if (account) {
                        siteCookies(currentUrl.toString())?.takeIf { it.isNotBlank() }
                            ?.let { header("Cookie", it) }
                    }
                    if (csrf.isNotBlank()) header("X-CSRF-TOKEN", csrf)
                    if (acceptJson) header("Accept", "application/json")
                    if (form != null || methodName != "GET") {
                        header("X-CSRF-TOKEN", csrf)
                        method(methodName, form)
                    }
                }
                .build()
            val result = execute(request, account)
            if (!isHanimeUrl(result.url.toString())) {
                throw IOException("站点将请求重定向到了不受支持的地址")
            }
            if (account) {
                result.setCookies.forEach { writeCookie(result.url.toString(), it) }
            }

            if (readOnlyGet && result.code in READ_REDIRECT_CODES) {
                if (followedRedirects >= MAX_READ_REDIRECTS) {
                    throw IOException("站点跳转次数过多，已停止请求")
                }
                val destination = result.location?.let(result.url::resolve)
                    ?: throw IOException("站点跳转地址无效")
                if (!isHanimeUrl(destination.toString())) {
                    throw IOException("站点将请求重定向到了不受支持的地址")
                }
                currentUrl = destination
                followedRedirects++
                continue
            }

            if (allowSameSiteRedirect && result.code in setOf(301, 302, 303)) {
                val destination = result.location?.let(result.url::resolve)
                if (destination != null && isHanimeUrl(destination.toString())) return ""
                throw IOException("账号操作返回了不受支持的跳转地址")
            }
            if (result.code !in 200..299) {
                throw HanimeHttpStatusException(
                    result.code, result.cfMitigated,
                    requestUrl = result.url.toString().takeIf { readOnlyGet }
                )
            }
            return result.body ?: throw IOException("站点未返回页面内容")
        }
    }

    private data class FetchResult(
        val code: Int,
        val url: HttpUrl,
        val location: String?,
        val cfMitigated: String?,
        val setCookies: List<String>,
        val body: String?
    )

    private suspend fun execute(request: Request, account: Boolean): FetchResult =
        suspendCancellableCoroutine { continuation ->
            val call = noRedirectClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    if (!continuation.isActive) {
                        response.close()
                        return
                    }
                    val result = runCatching {
                        response.use {
                            FetchResult(
                                code = response.code,
                                url = response.request.url,
                                location = response.header("Location"),
                                cfMitigated = response.header("cf-mitigated"),
                                setCookies = if (account) response.headers.values("Set-Cookie") else emptyList(),
                                body = if (response.isSuccessful) response.body?.string() else null
                            )
                        }
                    }
                    if (continuation.isActive) continuation.resumeWith(result)
                }
            })
        }

    companion object {
        val baseUrl = HANIME_HOME_URL.toHttpUrl()
        private val unresolvedReportAttempts = ConcurrentHashMap.newKeySet<String>()
        private val unresolvedAccountMutations = ConcurrentHashMap<String, PendingHanimeMutation>()
        private val activeAccountMutations = ConcurrentHashMap.newKeySet<String>()
        private val unresolvedVoteAttempts = ConcurrentHashMap<String, PendingHanimeVote>()
        private val activeVoteAttempts = ConcurrentHashMap.newKeySet<String>()
        private const val MAX_RECONCILIATION_PAGES = 200
        private const val MAX_READ_REDIRECTS = 5
        private val READ_REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val productionClient = OkHttpClient.Builder()
            .followRedirects(true)
            .callTimeout(java.time.Duration.ofSeconds(20))
            .build()
        val defaultClient: OkHttpClient
            get() = if (BuildConfig.DEBUG) RepositoryDebugFixtures.hanimeClient ?: productionClient else productionClient
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/149.0.0.0 Mobile Safari/537.36"
    }
}

private fun isHanimeUrl(rawUrl: String): Boolean = runCatching {
    val url = rawUrl.toHttpUrl()
    url.isHttps && url.port == 443 && url.host in setOf("hanime1.me", "www.hanime1.me")
}.getOrDefault(false)
