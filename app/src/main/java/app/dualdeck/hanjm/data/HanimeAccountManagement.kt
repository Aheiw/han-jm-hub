/*
 * Account and playlist fields adapted from Han1meViewer HanimeMyListService.kt
 * and Parser.kt at 4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122, Apache-2.0.
 */
package app.dualdeck.hanjm.data

import java.io.IOException
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal enum class HanimeHistorySort(val wire: String, val label: String) {
    LATEST("latest", "最新"), POPULAR("popular", "最热门"), OLDEST("oldest", "最早")
}

internal data class HanimeAccountProfile(
    val owner: String,
    val name: String,
    val email: String,
    val avatar: String,
    val joinedLabel: String? = null,
    val subscriberCount: Int = 0,
    val videoCount: Int = 0
)

internal data class HanimeManagedPlaylist(
    val code: String,
    val title: String,
    val description: String,
    val page: HanimeSearchPage,
    val itemIds: Map<String, String>
)

internal class HanimeMutationUncertainException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

internal class HanimeFormRejectedException(message: String) : IOException(message)

internal enum class HanimeMutationResolution { APPLIED, NOT_APPLIED, UNKNOWN }

internal data class HanimeMutationReview(
    val key: String,
    val label: String,
    val resolution: HanimeMutationResolution
)

internal sealed interface PendingHanimeMutation {
    val owner: String
    val key: String
    val label: String

    data class ProfileName(
        override val owner: String,
        val before: String,
        val after: String
    ) : PendingHanimeMutation {
        override val key = "$owner:profile"
        override val label = "昵称修改"
    }

    data class Password(override val owner: String) : PendingHanimeMutation {
        override val key = "$owner:password"
        override val label = "密码修改"
    }

    data class Avatar(override val owner: String, val before: String) : PendingHanimeMutation {
        override val key = "$owner:avatar"
        override val label = "头像修改"
    }

    data class CreatePlaylist(
        override val owner: String,
        val beforeCodes: Set<String>,
        val title: String,
        val description: String,
        val video: String
    ) : PendingHanimeMutation {
        override val key = "$owner:create:$title:$description:$video"
        override val label = "新建播放列表"
    }

    data class ModifyPlaylist(
        override val owner: String,
        val code: String,
        val beforeTitle: String,
        val beforeDescription: String,
        val afterTitle: String,
        val afterDescription: String,
        val delete: Boolean
    ) : PendingHanimeMutation {
        override val key = "$owner:playlist:$code"
        override val label = if (delete) "删除播放列表" else "修改播放列表"
    }

    data class RemovePlaylistVideo(
        override val owner: String,
        val code: String,
        val video: String,
        val itemId: String
    ) : PendingHanimeMutation {
        override val key = "$owner:playlist:$code:item:$itemId"
        override val label = "从播放列表移除视频"
    }

    data class DeleteHistory(override val owner: String, val video: String) : PendingHanimeMutation {
        override val key = "$owner:history:$video"
        override val label = "删除观看记录"
    }
}

internal object HanimeManagementParser {
    fun checkSubmission(html: String): Boolean {
        if (html.isBlank()) return false
        val body = Jsoup.parse(html, HANIME_HOME_URL).body()
        formError(body)?.let { throw HanimeFormRejectedException(it) }
        return body.select(".alert-success, .success-message, .alert.alert-success")
            .any { it.text().isNotBlank() }
    }

    fun body(html: String, owner: String): Element {
        require(owner.matches(Regex("[0-9]+")))
        val body = Jsoup.parse(html, HANIME_HOME_URL).body()
        check(HanimeSiteParser.profileId(html) == owner) { "登录账号已变更，请重新打开账号页面" }
        formError(body)?.let { throw IOException(it) }
        return body
    }

    fun token(body: Element): String = (
        body.selectFirst("meta[name=csrf-token]")?.attr("content")
            ?: body.selectFirst("input[name=_token]")?.attr("value")
        ).orEmpty().also { check(it.isNotBlank()) { "页面缺少提交凭据，请刷新后再试" } }

    fun profile(html: String, owner: String): HanimeAccountProfile {
        val body = body(html, owner)
        val explicitId = body.selectFirst(".profile-sub-stats-id")?.text()
            ?.let { Regex("[0-9]+").find(it)?.value }
        check(explicitId == null || explicitId == owner) { "账号资料不属于当前账号" }
        val statNumbers = Regex("""\d+""")
            .findAll(body.selectFirst("div.profile-sub-stats-new-line")?.text().orEmpty())
            .mapNotNull { it.value.toIntOrNull() }.toList()
        return HanimeAccountProfile(
            owner = owner,
            name = checkNotNull(body.selectFirst("input[name=name]")) {
                "无法读取账号资料，网页结构可能已变化"
            }.attr("value").trim(),
            email = (body.selectFirst("#email") ?: body.selectFirst("input[name=email]"))
                ?.attr("value")?.trim().orEmpty(),
            avatar = body.selectFirst("img#playlist-avatar")?.absUrl("src").orEmpty(),
            joinedLabel = body.selectFirst("#user-modal-created")?.text()?.trim()?.takeIf(String::isNotBlank),
            subscriberCount = statNumbers.getOrElse(0) { 0 },
            videoCount = statNumbers.getOrElse(1) { 0 }
        )
    }

    fun playlist(html: String, owner: String, code: String, fallbackTitle: String = ""): HanimeManagedPlaylist {
        val body = body(html, owner)
        val itemIds = body.select(".playlist-video-list div[class^=user-tab-item-wrapper]")
            .mapNotNull { wrapper ->
                val id = wrapper.id().takeIf { it.startsWith("playlist-item-") }
                    ?.removePrefix("playlist-item-")?.takeIf { it.matches(Regex("[0-9]+")) }
                    ?: return@mapNotNull null
                val video = wrapper.select("a[href]").firstNotNullOfOrNull {
                    HanimeSiteParser.videoCodeFromUrl(it.absUrl("href"))
                } ?: return@mapNotNull null
                video to id
            }.toMap()
        return HanimeManagedPlaylist(
            code = code,
            title = body.selectFirst("input[name=playlist-title]")?.attr("value")
                ?: body.selectFirst("#playlist-show-title, .playlist-title")?.text()
                ?: fallbackTitle,
            description = body.selectFirst("textarea[name=playlist-description]")?.text()
                ?: body.selectFirst("p.playlist-description, #playlist-show-description")?.text().orEmpty(),
            page = HanimeSiteParser.parseAccountList(html, owner, playlist = true),
            itemIds = itemIds
        )
    }

    fun cookiePairs(raw: String): List<Pair<String, String>> {
        require('\r' !in raw && '\n' !in raw) { "Cookie 格式无效" }
        val pairs = raw.trim().removePrefix("Cookie:").removePrefix("cookie:").split(';')
            .filter { it.isNotBlank() }.map {
                val name = it.substringBefore('=').trim()
                val value = it.substringAfter('=', "").trim()
                require(name.matches(Regex("[A-Za-z0-9_!#$%&'*+.^`|~-]+")) && value.isNotBlank()) {
                    "请输入完整的 Cookie，不能只有账号或网址"
                }
                require(name.lowercase() !in setOf("path", "domain", "expires", "max-age", "samesite", "secure", "httponly")) {
                    "请填写请求中的 Cookie，不要填写 Set-Cookie 属性"
                }
                name to value
            }
        require(pairs.isNotEmpty()) { "Cookie 不能为空" }
        return pairs
    }

    private fun formError(body: Element): String? =
        body.selectFirst(".alert-danger, .invalid-feedback, .error-message, .validation-errors, .text-danger, .help-block")
            ?.text()?.trim()?.takeIf(String::isNotBlank)
}
