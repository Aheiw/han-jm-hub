/*
 * Adapted from Han1meViewer's Parser.kt and HanimeBaseService.kt.
 * Copyright (c) 2021 Yenaly Liew.
 * Licensed under Apache-2.0. Modifications: limited to Hanime search/detail parsing,
 * fixed the host to hanime1.me, and use DualDeck models.
 */
package app.dualdeck.hanjm.data

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.util.Locale

internal const val HANIME_HOME_URL = "https://hanime1.me/"

internal fun hanimeWatchUrl(videoCode: String): String = "${HANIME_HOME_URL}watch?v=$videoCode"

internal data class HanimeVideoItem(
    val videoCode: String,
    val title: String,
    val coverUrl: String,
    val duration: String? = null,
    val views: String? = null,
    val artist: String? = null,
    val uploadTime: String? = null
)

internal data class HanimeSearchPage(
    val items: List<HanimeVideoItem>,
    val totalPages: Int
)

internal data class HanimeVideoSource(
    val quality: String,
    val url: String,
    val height: Int?
)

internal data class HanimeVideoDetail(
    val videoCode: String,
    val title: String,
    val coverUrl: String?,
    val views: String?,
    val uploadTime: String?,
    val introduction: String?,
    val tags: List<String>,
    val sources: List<HanimeVideoSource>
)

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
    private val avCdnHost = Regex(
        """^(\s*(?:https?:)?//)t\d+\.cdn2020\.com(?=[/:]|\z)""",
        RegexOption.IGNORE_CASE
    )

    fun isAccessChallenge(html: String): Boolean {
        val document = Jsoup.parse(html)
        val title = document.title().lowercase(Locale.ROOT)
        val body = document.body().text().lowercase(Locale.ROOT)
        return title.contains("just a moment") ||
            title.contains("attention required") ||
            body.contains("cf-chl-") ||
            body.contains("challenge-platform") ||
            body.contains("checking your browser") ||
            body.contains("verify you are human")
    }

    fun parseSearchPage(html: String, pageUrl: String = HANIME_HOME_URL): HanimeSearchPage {
        val body = Jsoup.parse(html, pageUrl).body()
        val pageCount = body.selectFirst("input#skip-page-input")
            ?.attr("oninput")
            ?.let(pageCountPattern::find)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.coerceAtLeast(1)
            ?: 1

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
            totalPages = pageCount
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

        return HanimeVideoDetail(
            videoCode = videoCode,
            title = title,
            coverUrl = cover,
            views = metadataParts?.groupValues?.getOrNull(1),
            uploadTime = metadataParts?.groupValues?.getOrNull(2),
            introduction = caption?.ownText()?.trim()
                ?.takeIf(String::isNotBlank)
                ?: caption?.text()?.trim()?.takeIf(String::isNotBlank),
            tags = body.select(".single-video-tag a")
                .map { it.text().substringBefore(" (").removePrefix("#").trim() }
                .filter(String::isNotBlank)
                .distinct(),
            sources = parseSources(body, pageUrl)
        )
    }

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
        val link = card.selectFirst("a[href]")?.absUrl("href")
        val code = link?.let(::videoCodeFromUrl) ?: return null
        val title = card.selectFirst("div.title, h4.video-title")
            ?.text()
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?: return null
        val image = card.selectFirst("img") ?: return null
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
                ?: subtitleParts.getOrNull(1)?.takeIf(String::isNotBlank)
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
                ?.takeIf(String::isNotBlank)
        )
    }

    private fun parseSources(body: Element, pageUrl: String): List<HanimeVideoSource> {
        val sources = body.select("video#player source[src]").mapNotNull { source ->
            val url = absoluteMediaUrl(source.attr("src"), pageUrl) ?: return@mapNotNull null
            val height = parseHeight(source.attr("size").ifBlank { source.attr("label") })
                ?: resolutionInUrl.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()
            HanimeVideoSource(
                quality = height?.let(::qualityLabel) ?: "自动",
                url = url,
                height = height
            )
        }
        if (sources.isNotEmpty()) {
            return sources.distinctBy(HanimeVideoSource::quality)
                .sortedByDescending { it.height ?: 0 }
        }

        val fallbackSource = body.select("#player-div-wrapper script")
            .asSequence()
            .mapNotNull { script -> videoSourcePattern.find(script.data())?.groupValues?.getOrNull(1) }
            .mapNotNull { absoluteMediaUrl(it, pageUrl) }
            .firstOrNull()
            ?: return emptyList()
        return listOf(HanimeVideoSource(quality = "自动", url = fallbackSource, height = null))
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
        val compatibleCdn = avCdnHost.replace(resolved) {
            "${it.groupValues[1]}t33.cdn2020.com"
        }
        URI(compatibleCdn).takeIf(::isAllowedMediaUri)?.toString()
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
        return host in trustedMediaHosts || host.endsWith(".$HOST")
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
