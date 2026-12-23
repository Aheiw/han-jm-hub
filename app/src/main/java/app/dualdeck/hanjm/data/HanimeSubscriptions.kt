/*
 * Subscribed artist parsing adapted from Han1meViewer Parser.kt and
 * SubscriptionContent.kt at 4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122.
 * Copyright (c) 2021 Yenaly Liew. Licensed under Apache-2.0.
 */
package app.dualdeck.hanjm.data

import org.jsoup.Jsoup

internal data class HanimeSubscribedArtist(
    val name: String,
    val avatar: String
)

internal object HanimeSubscriptionParser {
    fun parseArtists(html: String, pageUrl: String = HANIME_HOME_URL): List<HanimeSubscribedArtist> =
        Jsoup.parse(html, pageUrl).select("div.subscriptions-nav div.subscriptions-artist-card")
            .mapNotNull { card ->
                val name = card.selectFirst("div.card-mobile-title")
                    ?.text()?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val image = card.select("img").getOrNull(1) ?: return@mapNotNull null
                val avatar = absoluteArtistAvatar(
                    image.attr("data-src").ifBlank { image.attr("src") },
                    card.baseUri()
                ) ?: return@mapNotNull null
                HanimeSubscribedArtist(name, avatar)
            }
            .distinctBy(HanimeSubscribedArtist::name)

    private fun absoluteArtistAvatar(value: String, baseUrl: String): String? = runCatching {
        val uri = java.net.URI(baseUrl).resolve(value.trim())
        val host = uri.host?.lowercase() ?: return null
        if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null ||
            uri.port !in setOf(-1, 443) || host == "localhost" || host.endsWith(".localhost") ||
            host.endsWith('.') || host.matches(Regex("""\d{1,3}(?:\.\d{1,3}){3}""")) ||
            host.contains(':')
        ) return null
        uri.toString()
    }.getOrNull()
}
