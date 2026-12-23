/*
 * Adapted from Han1meViewer's Parser.kt and HanimeBaseService.kt.
 * Copyright (c) 2021 Yenaly Liew.
 * Licensed under Apache-2.0. Modifications: adapted search, detail and account parsing,
 * fixed the host to hanime1.me, and use DualDeck models.
 */
package app.dualdeck.hanjm.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.util.Locale
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader

internal const val HANIME_HOME_URL = "https://hanime1.me/"

internal fun hanimeWatchUrl(videoCode: String): String = "${HANIME_HOME_URL}watch?v=$videoCode"

internal data class HanimeVideoItem(
    val videoCode: String,
    val title: String,
    val coverUrl: String,
    val duration: String? = null,
    val views: String? = null,
    val artist: String? = null,
    val uploadTime: String? = null,
    val tags: List<String> = emptyList(),
    val reviewStatus: String? = null,
    val remoteVideoUrl: String? = null
)

internal data class HanimeSearchPage(
    val items: List<HanimeVideoItem>,
    val totalPages: Int,
    val subscribedArtists: List<HanimeSubscribedArtist> = emptyList()
)

internal data class HanimeVideoSource(
    val quality: String,
    val url: String,
    val height: Int?,
    val version: String = "",
    val versionTitle: String = "",
    val active: Boolean = false,
    val type: String = ""
) {
    val mime get() = when {
        type.contains("mpegurl", true) || url.substringBefore('?').endsWith(".m3u8", true) -> "application/x-mpegURL"
        type == "video/mp4" || url.substringBefore('?').endsWith(".mp4", true) -> "video/mp4"
        else -> null
    }
    fun expired(now: Long): Boolean {
        // Han1meViewer CoverUrls: the secure parameter ends with a Unix timestamp.
        val secure = Regex("""[?&]secure=[^&]*?(?:,|%2[Cc])(\d{10})(?:&|$)""")
            .find(url)?.groupValues?.get(1)
        if (secure != null) return secure.toLong() * 1000L <= now
        val stamp = Regex("""[?&](?:expires?|exp)=(\d{10}|\d{13})(?:&|$)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.get(1) ?: return false
        return stamp.toLong() * (if (stamp.length == 10) 1000 else 1) <= now
    }
}

internal data class HanimeVideoDetail(
    val videoCode: String,
    val title: String,
    val coverUrl: String?,
    val views: String?,
    val uploadTime: String?,
    val introduction: String?,
    val tags: List<String>,
    val sources: List<HanimeVideoSource>,
    val actions: VideoActions? = null,
    val related: List<HanimeVideoItem> = emptyList(),
    val seriesName: String? = null,
    val episodes: List<HanimeVideoItem> = emptyList()
)

internal data class PlaylistChoice(val code: String, val title: String, val selected: Boolean)
internal data class Subscription(val artist: String, val name: String, val subscribed: Boolean)
internal data class VideoActions(
    val user: String, val liked: Boolean?, val later: Boolean?,
    val playlists: List<PlaylistChoice> = emptyList(),
    val subscription: Subscription? = null
) {
    fun selected(like: Boolean, playlist: String?): Boolean = checkNotNull(when {
        playlist != null -> playlists.singleOrNull { it.code == playlist }?.selected
        like -> liked
        else -> later
    })
}

internal object HanimeSiteParser {
    private const val HOST = "hanime1.me"
    private val trustedMediaHosts = setOf(
        HOST,
        "t33.cdn2020.com",
        "vdownload.hembed.com",
        "1497203185.rsc.cdn77.org"
    )
    private val codePattern = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val pageCountPattern =
        Regex("""validateNumberInput\(\s*this\s*,\s*\d+\s*,\s*(\d+)""")
    private val viewAndUploadPattern =
        Regex("""(?:觀看次數|观看次数)[：:]\s*(.+?次)\s*(\d{4}-\d{2}-\d{2})""")
    private val videoSourcePattern =
        Regex("""\bconst\s+source\s*=\s*['"]([^'"]+)['"]""")
    private val resolutionInUrl = Regex("""-(\d+)p\.""", RegexOption.IGNORE_CASE)
    private val ipv4Pattern = Regex("""\d{1,3}(?:\.\d{1,3}){3}""")
    private val legacyCdnHost = Regex("""t\d+\.cdn2020\.com""")

    private fun pageCount(body: Element): Int =
        body.selectFirst("input#skip-page-input")
            ?.attr("oninput")
            ?.let(pageCountPattern::find)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.coerceAtLeast(1)
            ?: body.select(".pagination a[href]").maxOfOrNull {
                Regex("""[?&]page=(\d+)""").find(it.attr("href"))?.groupValues?.get(1)?.toIntOrNull() ?: 1
            }?.coerceAtLeast(1) ?: 1

    fun parseAccountList(
        html: String,
        owner: String,
        subscriptions: Boolean = false,
        playlist: Boolean = false,
        uploading: Boolean = false
    ): HanimeSearchPage {
        val body = Jsoup.parse(html, HANIME_HOME_URL).body()
        check(profileId(body) == owner) { "登录状态已变更" }
        if (uploading) {
            val cards = body.select("div.user-tab-item-wrapper")
                .mapNotNull(::parseUploadingCard).distinctBy(HanimeVideoItem::videoCode)
            return HanimeSearchPage(cards, pageCount(body))
        }
        val nodes = if (subscriptions) body.select(".content-padding-new div[class^=video-item-container]")
            else body.selectFirst(if (playlist) ".playlist-video-list" else ".horizontal-row")
                ?.select("div[class^=user-tab-item-wrapper]").orEmpty()
        val cards = nodes.mapNotNull(::parseStandardCard).distinctBy(HanimeVideoItem::videoCode)
        val artists = if (subscriptions) {
            HanimeSubscriptionParser.parseArtists(body.html(), HANIME_HOME_URL)
        } else {
            emptyList()
        }
        return HanimeSearchPage(cards, pageCount(body), artists)
    }

    private fun parseUploadingCard(wrapper: Element): HanimeVideoItem? {
        val card = wrapper.selectFirst("div.video-item-container") ?: return null
        val title = card.selectFirst("div.title")?.text()?.trim()?.takeIf(String::isNotBlank) ?: return null
        val status = card.selectFirst("div.stats-container div.stat-item")?.text()?.trim()
            ?.takeIf(String::isNotBlank) ?: return null
        val image = card.selectFirst("img.main-thumb")
        val cover = image?.let {
            absoluteHttpUrl(it.attr("data-src").ifBlank { it.attr("src") }, card.baseUri())
        }.orEmpty()
        val subtitle = card.selectFirst("div.subtitle")?.text()?.trim().orEmpty()
        val source = card.selectFirst("a.video-link")?.attr("href")
            ?.takeIf { it.isNotBlank() && it != "#" }
            ?.let { absoluteMediaUrl(it, card.baseUri()) }
            ?.takeIf {
                val path = URI(it).path.orEmpty()
                path.endsWith(".mp4", true) || path.endsWith(".m3u8", true) ||
                    path.endsWith(".mkv", true) || path.endsWith(".webm", true)
            }
        return HanimeVideoItem(
            videoCode = wrapper.id().substringAfterLast("-").ifBlank { title },
            title = title,
            coverUrl = cover,
            duration = card.selectFirst("div.duration")?.text()?.trim(),
            artist = subtitle.substringBefore("•").trim().takeIf(String::isNotBlank),
            uploadTime = subtitle.substringAfter("•", "").trim().takeIf(String::isNotBlank),
            reviewStatus = status,
            remoteVideoUrl = source
        )
    }

    fun parseSearchPage(html: String, pageUrl: String = HANIME_HOME_URL): HanimeSearchPage {
        val body = Jsoup.parse(html, pageUrl).body()

        val standardItems = body.selectFirst(".content-padding-new")
            ?.select("div[class^=horizontal-card]")
            ?.mapNotNull(::parseStandardCard)
            .orEmpty()
        val items = standardItems.ifEmpty {
            body.selectFirst(".home-rows-videos-wrapper")
                ?.children()
                .orEmpty()
                .mapNotNull(::parseSimplifiedCard)
        }

        return HanimeSearchPage(
            items = items.distinctBy(HanimeVideoItem::videoCode),
            totalPages = pageCount(body)
        )
    }

    fun parseVideoDetail(
        html: String,
        videoCode: String,
        pageUrl: String = hanimeWatchUrl(videoCode)
    ): HanimeVideoDetail {
        require(codePattern.matches(videoCode)) { "无效的视频编号" }
        val body = Jsoup.parse(html, pageUrl).body()
        val title = body.getElementById("shareBtn-title")?.text()?.trim()
            ?.takeIf(String::isNotBlank)
            ?: body.selectFirst("h1")?.text()?.trim()
            ?: throw IllegalStateException("无法解析视频标题，网页结构可能已变化")

        val videoElement = body.selectFirst("video#player")
        val cover = videoElement?.absUrl("poster")
            ?.takeIf(String::isNotBlank)
            ?: body.selectFirst("meta[property=og:image]")
                ?.attr("content")
                ?.let { absoluteHttpUrl(it, pageUrl) }

        val detailWrapper = body.selectFirst(".video-details-wrapper")
        val caption = detailWrapper?.selectFirst("div[class^=video-caption-text]")
        val metadata = detailWrapper?.selectFirst("div > div > div")?.text()
        val metadataParts = metadata?.let(viewAndUploadPattern::find)
        val series = body.selectFirst(".video-playlist-wrapper, #video-playlist-wrapper")
        val episodes = series?.select("#playlist-scroll > div")?.mapNotNull(::parseEpisode)
            .orEmpty().distinctBy { it.videoCode }
        val codes = episodes.mapTo(mutableSetOf(videoCode)) { it.videoCode }

        return HanimeVideoDetail(
            videoCode = videoCode,
            title = title,
            coverUrl = cover,
            views = metadataParts?.groupValues?.getOrNull(1),
            uploadTime = metadataParts?.groupValues?.getOrNull(2),
            introduction = caption?.ownText()?.trim()
                ?.takeIf(String::isNotBlank)
                ?: caption?.text()?.trim()?.takeIf(String::isNotBlank),
            tags = extractVideoTags(body),
            sources = parseSources(body, pageUrl),
            actions = parseActions(body),
            related = body.select("div[class^=horizontal-card]").mapNotNull(::parseStandardCard)
                .filterNot { it.videoCode in codes }.distinctBy { it.videoCode }.take(12),
            seriesName = (series?.selectFirst("#playlist-top-block h4 a") ?: series?.selectFirst("h4:not(.video-title)"))
                ?.text()?.trim()?.takeIf { it.isNotBlank() && episodes.isNotEmpty() },
            episodes = episodes
        )
    }

    // Adapted from Han1meViewer Parser.hanimeVideoVer2, including its legacy mobile layout.
    private fun parseEpisode(row: Element): HanimeVideoItem? {
        val link = if (row.hasAttr("data-href")) row.absUrl("data-href")
            else row.selectFirst("a[href]")?.absUrl("href") ?: return null
        val code = videoCodeFromUrl(link) ?: return null
        val image = row.selectFirst("img.main-thumb") ?: row.select("[class^=card-mobile-panel] img[alt]").last()
            ?: return null
        val cover = absoluteHttpUrl(image.attr("data-src").ifBlank { image.attr("src") }, row.baseUri()) ?: return null
        val title = row.selectFirst("h4.video-title")?.text().orEmpty().ifBlank { image.attr("alt") }
            .trim().takeIf(String::isNotBlank) ?: return null
        return HanimeVideoItem(code, title, cover,
            duration = row.selectFirst(".duration, .card-mobile-duration")?.text(),
            artist = row.selectFirst(".meta-author a, a.card-mobile-user")?.text())
    }

    fun profileId(html: String): String? = profileId(Jsoup.parse(html, HANIME_HOME_URL).body())

    private fun profileId(body: Element): String? {
        val href = body.getElementById("user-modal-trigger")
            ?.absUrl("href") ?: return null
        return Regex("""https://(?:www\.)?hanime1\.me/user/([0-9]+)(?:[/?#].*)?""")
            .matchEntire(href)?.groupValues?.get(1)
    }

    fun parseActions(body: Element): VideoActions? {
        val id = body.selectFirst("input[name=like-user-id]")?.attr("value")
            ?.takeIf { it.matches(Regex("[1-9][0-9]*")) } ?: return null
        val lists = body.select("div.playlist-checkbox-wrapper").mapNotNull { wrapper ->
            if (wrapper.id() == "playlist-save-checkbox") return@mapNotNull null
            val input = wrapper.selectFirst("input[id]") ?: return@mapNotNull null
            val code = input.id().takeIf { it != "save" && codePattern.matches(it) } ?: return@mapNotNull null
            val title = wrapper.selectFirst("span")?.ownText()?.trim()?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            PlaylistChoice(code, title, input.hasAttr("checked"))
        }.distinctBy { it.code }
        val subscription = body.getElementById("video-subscribe-form")?.let { form ->
            fun field(name: String) = form.selectFirst("input[name=subscribe-$name]")?.attr("value")
            if (field("user-id") != id) return@let null
            val artist = field("artist-id")?.takeIf(codePattern::matches) ?: return@let null
            val status = field("status") ?: return@let null
            Subscription(artist, body.getElementById("video-artist-name")?.text().orEmpty(), status == "1")
        }
        return VideoActions(id,
            body.selectFirst("input[name=like-status]")?.attr("value")?.isNotBlank(),
            body.selectFirst("#playlist-save-checkbox input")?.hasAttr("checked"), lists, subscription)
    }

    fun playlists(html: String, owner: String): Pair<List<PlaylistChoice>, Int> {
        val body = Jsoup.parse(html, HANIME_HOME_URL).body()
        check(profileId(body) == owner)
        val titles = body.select(".user-tab-item-wrapper").mapNotNull { item ->
            val link = item.selectFirst("a.video-link")?.absUrl("href") ?: return@mapNotNull null
            val code = Regex("""https://(?:www\.)?hanime1\.me/playlist\?list=([\w-]{1,64})(?:&.*)?""")
                .matchEntire(link)?.groupValues?.get(1) ?: return@mapNotNull null
            val title = item.selectFirst("div.title")?.ownText()?.trim()?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            PlaylistChoice(code, title, false)
        }.distinctBy { it.code }
        return titles to pageCount(body)
    }

    fun parseVideoTags(html: String): List<String> =
        extractVideoTags(Jsoup.parse(html).body())

    internal fun videoCodeFromUrl(rawUrl: String): String? = runCatching {
        val uri = URI(rawUrl)
        if (
            !uri.scheme.equals("https", ignoreCase = true) ||
            uri.host?.lowercase() !in setOf(HOST, "www.$HOST") ||
            uri.path != "/watch"
        ) {
            return null
        }
        val value = uri.rawQuery
            ?.split('&')
            ?.firstNotNullOfOrNull { part ->
                val pair = part.split('=', limit = 2)
                if (pair.firstOrNull() == "v") pair.getOrNull(1) else null
            }
            ?.let { java.net.URLDecoder.decode(it, Charsets.UTF_8.name()) }
        value?.takeIf(codePattern::matches)
    }.getOrNull()

    private fun parseStandardCard(card: Element): HanimeVideoItem? {
        val link = (card.selectFirst("a[class^=video-link]") ?: card.selectFirst("a[href]"))?.absUrl("href")
        val code = link?.let(::videoCodeFromUrl) ?: return null
        val title = card.selectFirst("div.title, h4.video-title")
            ?.text()
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?: card.attr("title").trim().takeIf(String::isNotBlank) ?: return null
        val image = card.selectFirst("img[class^=main-thumb]") ?: card.selectFirst("img") ?: return null
        val coverUrl = absoluteHttpUrl(
            image.attr("data-src").ifBlank { image.attr("src") },
            card.baseUri()
        ) ?: return null

        val thumb = card.selectFirst("div[class^=thumb-container]")
        val subtitle = card.selectFirst("div.subtitle, div.video-meta-data")
        val subtitleParts = subtitle?.text()?.split("•")?.map(String::trim).orEmpty()
        return HanimeVideoItem(
            videoCode = code,
            title = title,
            coverUrl = coverUrl,
            duration = thumb?.selectFirst("div[class^=duration]")?.text()?.trim(),
            views = thumb?.select("div[class^=stat-item]")?.getOrNull(1)?.text()?.trim(),
            artist = subtitle?.selectFirst("a")?.text()?.trim()
                ?.takeIf(String::isNotBlank)
                ?: subtitleParts.getOrNull(0)?.takeIf(String::isNotBlank),
            uploadTime = subtitle?.selectFirst("span.subtitle-time, span")?.text()?.trim()
                ?.takeIf(String::isNotBlank)
                ?: subtitleParts.getOrNull(1)?.takeIf(String::isNotBlank),
            tags = extractVideoTags(card)
        )
    }

    private fun parseSimplifiedCard(card: Element): HanimeVideoItem? {
        val code = videoCodeFromUrl(card.absUrl("href")) ?: return null
        val title = card.selectFirst("div[class=home-rows-videos-title]")
            ?.text()
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?: return null
        val image = card.selectFirst("img") ?: return null
        val coverUrl = absoluteHttpUrl(
            image.attr("data-src").ifBlank { image.attr("src") },
            card.baseUri()
        ) ?: return null
        return HanimeVideoItem(
            videoCode = code,
            title = title,
            coverUrl = coverUrl,
            uploadTime = card.selectFirst("div.video-card-inner > div.hidden-xs")
                ?.text()
                ?.trim()
                ?.takeIf(String::isNotBlank),
            tags = extractVideoTags(card)
        )
    }

    private fun extractVideoTags(body: Element): List<String> =
        body.select(".single-video-tag a")
            .map { it.text().substringBefore(" (").removePrefix("#").trim() }
            .filter(String::isNotBlank)
            .distinct()

    private fun parseSources(body: Element, pageUrl: String): List<HanimeVideoSource> {
        val buttons = body.select("#variation-switcher-bar button[data-var-key]")
        val order = buttons.map { it.attr("data-var-key") }
        val scripts = body.ownerDocument()?.select("script")?.map { it.data() }.orEmpty()
        val active = scripts.firstNotNullOfOrNull {
            Regex("""\bactiveKey\s*=\s*['"]([^'"]+)""").find(it)?.groupValues?.get(1)
        } ?: buttons.firstOrNull { it.hasClass("active") }?.attr("data-var-key")
        val versions = scripts.flatMap { script ->
            val match = Regex("""\bplaybackVersions\s*=\s*(?=\[)""").find(script) ?: return@flatMap emptyList()
            val array = runCatching {
                JsonParser.parseReader(JsonReader(script.substring(match.range.last + 1).reader())).asJsonArray
            }.getOrNull() ?: return@flatMap emptyList()
            array.filter { it.isJsonObject }.flatMap { entry ->
                val obj = entry.asJsonObject
                fun field(name: String) = obj.get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val key = field("key")
                fun source(label: String, link: String): HanimeVideoSource? {
                    if (link.isBlank()) return null
                    val url = absoluteMediaUrl(link, pageUrl) ?: return null
                    val h = parseHeight(label) ?: resolutionInUrl.find(url)?.groupValues?.get(1)?.toIntOrNull()
                        ?: if (label == "sd") 720 else null
                    return HanimeVideoSource(h?.let(::qualityLabel) ?: "自动", url, h, key,
                        field("title").ifBlank { key }, active == key)
                }
                val values = obj.get("qualities")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet().orEmpty()
                values.mapNotNull { (quality, value) ->
                    if (value.isJsonPrimitive) source(quality, value.asString) else null
                }.ifEmpty { listOfNotNull(source("sd", field("sd"))) }.sortedByDescending { it.height }
            }
        }.sortedBy { order.indexOf(it.version).let { i -> if (i < 0) Int.MAX_VALUE else i } }
        val sources = body.select("video#player source[src], video#player[src]").mapNotNull { source ->
            val url = absoluteMediaUrl(source.attr("src"), pageUrl) ?: return@mapNotNull null
            val height = parseHeight(source.attr("size").ifBlank { source.attr("label") })
                ?: resolutionInUrl.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()
            HanimeVideoSource(
                quality = height?.let(::qualityLabel) ?: "自动",
                url = url,
                height = height, type = source.attr("type")
            )
        }
        val fallbackSource = body.select("#player-div-wrapper script")
            .asSequence()
            .mapNotNull { script -> videoSourcePattern.find(script.data())?.groupValues?.getOrNull(1) }
            .mapNotNull { absoluteMediaUrl(it, pageUrl) }
            .firstOrNull()
        val current = versions.firstOrNull { it.active } ?: versions.firstOrNull()
        val extra = (sources + listOfNotNull(fallbackSource?.let { HanimeVideoSource("自动", it, null) }))
            .sortedByDescending { it.height }.map {
                if (current == null) it else it.copy(version = current.version, versionTitle = current.versionTitle)
            }
        return (versions + extra).distinctBy { it.version to it.url }
    }

    private fun parseHeight(value: String): Int? {
        val normalized = value.trim().uppercase().removeSuffix("P")
        return when (normalized) {
            "4K", "UHD" -> 2160
            "8K" -> 4320
            else -> normalized.takeWhile(Char::isDigit).toIntOrNull()?.takeIf { it > 0 }
        }
    }

    private fun qualityLabel(height: Int): String = when (height) {
        2160 -> "4K"
        4320 -> "8K"
        else -> "${height}P"
    }

    private fun absoluteMediaUrl(value: String, baseUrl: String): String? = runCatching {
        val resolved = URI(baseUrl).resolve(value.trim()).toString()
        URI(resolved).takeIf(::isAllowedMediaUri)?.toString()
    }.getOrNull()

    private fun isAllowedMediaUri(uri: URI): Boolean {
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.userInfo != null) return false
        if (uri.port != -1 && uri.port != 443) return false

        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (host.endsWith('.') || host == "localhost" || host.endsWith(".localhost")) {
            return false
        }
        if (isIpLiteral(host)) return false
        return host in trustedMediaHosts || host.endsWith(".$HOST") || legacyCdnHost.matches(host)
    }

    private fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true
        if (!ipv4Pattern.matches(host)) return false
        return host.split('.').all { it.toIntOrNull()?.let { value -> value in 0..255 } == true }
    }

    private fun absoluteHttpUrl(value: String, baseUrl: String): String? = runCatching {
        URI(baseUrl).resolve(value.trim()).takeIf {
            it.scheme.equals("https", ignoreCase = true) && !it.host.isNullOrBlank()
        }?.toString()
    }.getOrNull()
}
