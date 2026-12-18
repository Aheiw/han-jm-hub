/*
 * Search and watch endpoints follow Han1meViewer's HanimeBaseService.kt.
 * Copyright (c) 2021 Yenaly Liew.
 * Licensed under Apache-2.0. Modified for cancellable OkHttp requests and DualDeck policy.
 */
package app.dualdeck.hanjm.data

import android.webkit.CookieManager
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

internal class HanimeRepository(
    client: OkHttpClient = defaultClient,
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val cookieProvider: (HttpUrl) -> String? = {
        CookieManager.getInstance().getCookie(it.toString())
    }
) {
    private val client = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun search(query: String, page: Int): HanimeSearchPage {
        val url = hanimeSearchUrl(query, page)
        val html = fetch(url)
        return HanimeSiteParser.parseSearchPage(html, url.toString())
    }

    suspend fun video(videoCode: String): HanimeVideoDetail {
        require(HanimeSiteParser.videoCodeFromUrl(hanimeWatchUrl(videoCode)) == videoCode) {
            "无效的视频编号"
        }
        val url = baseUrl.newBuilder()
            .addPathSegment("watch")
            .addQueryParameter("v", videoCode)
            .build()
        val html = fetch(url)
        return HanimeSiteParser.parseVideoDetail(html, videoCode, url.toString())
    }

    private suspend fun fetch(url: HttpUrl): String {
        var currentUrl = url
        var redirects = 0
        while (true) {
            if (!isHanimeUrl(currentUrl)) {
                throw IOException("站点将请求重定向到了不受支持的地址")
            }
            val response = execute(currentUrl)
            response.use {
                if (response.code in REDIRECT_CODES) {
                    if (redirects++ >= MAX_REDIRECTS) {
                        throw IOException("Han1me 重定向次数过多")
                    }
                    val location = response.header("Location")
                        ?: throw IOException("Han1me 返回了无效的重定向")
                    currentUrl = resolveHanimeRedirect(currentUrl, location)
                        ?: throw IOException("站点将请求重定向到了不受支持的地址")
                } else {
                    if (!response.isSuccessful) {
                        val message = if (response.code == 403) {
                            "Han1me 拒绝了原生请求；先打开一次网页模式完成站点验证，再返回重试"
                        } else {
                            "站点请求失败（HTTP ${response.code}）"
                        }
                        throw IOException(message)
                    }
                    val html = response.body?.string()
                        ?: throw IOException("站点未返回页面内容")
                    if (HanimeSiteParser.isAccessChallenge(html)) {
                        throw IOException("Han1me 返回了站点验证页；请使用网页模式访问或稍后重试")
                    }
                    return html
                }
            }
        }
    }

    private suspend fun execute(url: HttpUrl): Response = suspendCancellableCoroutine { continuation ->
        val request = buildHanimeRequest(
            url = url,
            userAgent = userAgent,
            browserCookie = cookieProvider(url)
        )
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(error))
            }

            override fun onResponse(call: Call, response: Response) {
                if (!continuation.isActive) {
                    response.close()
                    return
                }
                continuation.resumeWith(Result.success(response))
            }
        })
    }

    private companion object {
        val baseUrl = HANIME_HOME_URL.toHttpUrl()
        val defaultClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(java.time.Duration.ofSeconds(20))
            .build()
        val REDIRECT_CODES = setOf(300, 301, 302, 303, 307, 308)
        const val MAX_REDIRECTS = 5
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}

internal fun hanimeSearchUrl(query: String, page: Int): HttpUrl {
    require(page >= 1)
    return if (query.isBlank() && page == 1) {
        HANIME_HOME_URL.toHttpUrl()
    } else {
        HANIME_HOME_URL.toHttpUrl()
            .newBuilder()
            .addPathSegment("search")
            .addQueryParameter("page", page.toString())
            .apply {
                if (query.isNotBlank()) addQueryParameter("query", query.trim())
            }
            .build()
    }
}

internal fun buildHanimeRequest(
    url: HttpUrl,
    userAgent: String,
    browserCookie: String?
): Request {
    require(isHanimeUrl(url)) { "Han1me 请求地址不受支持" }
    return Request.Builder()
        .url(url)
        .header("User-Agent", userAgent)
        .header("Referer", HANIME_HOME_URL)
        .apply {
            browserCookie
                ?.trim()
                ?.takeIf(String::isNotEmpty)
                ?.let { header("Cookie", it) }
        }
        .build()
}

internal fun resolveHanimeRedirect(currentUrl: HttpUrl, location: String): HttpUrl? =
    runCatching { currentUrl.resolve(location) }
        .getOrNull()
        ?.takeIf(::isHanimeUrl)

private fun isHanimeUrl(url: HttpUrl): Boolean =
    url.isHttps &&
        url.port == 443 &&
        url.username.isEmpty() &&
        url.password.isEmpty() &&
        url.host in setOf("hanime1.me", "www.hanime1.me")
