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

internal class HanimeRepository(
    private val client: OkHttpClient = defaultClient
) {
    suspend fun search(query: String, page: Int): HanimeSearchPage {
        require(page >= 1)
        val url = if (query.isBlank() && page == 1) {
            baseUrl
        } else {
            baseUrl.newBuilder()
                .addPathSegment("search")
                .addQueryParameter("page", page.toString())
                .apply {
                    if (query.isNotBlank()) addQueryParameter("query", query.trim())
                }
                .build()
        }
        val html = fetch(url)
        return HanimeSiteParser.parseSearchPage(html, url.toString())
    }

    suspend fun video(videoCode: String): HanimeVideoDetail {
        require(HanimeSiteParser.videoCodeFromUrl(hanimeWatchUrl(videoCode)) == videoCode) {
            "无效的视频编号"
        }
        val url = watchUrl(videoCode)
        val html = fetch(url)
        return HanimeSiteParser.parseVideoDetail(html, videoCode, url.toString())
    }

    suspend fun videoTags(videoCode: String): List<String> {
        require(HanimeSiteParser.videoCodeFromUrl(hanimeWatchUrl(videoCode)) == videoCode) {
            "无效的视频编号"
        }
        val url = watchUrl(videoCode)
        return HanimeSiteParser.parseVideoTags(fetch(url))
    }

    private fun watchUrl(videoCode: String): HttpUrl = baseUrl.newBuilder()
        .addPathSegment("watch")
        .addQueryParameter("v", videoCode)
        .build()

    private suspend fun fetch(url: HttpUrl): String = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", HANIME_HOME_URL)
            .build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(error))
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
                            val html = body.string()
                            if (continuation.isActive) {
                                continuation.resumeWith(Result.success(html))
                            }
                        }
                    }
                }
            }
        })
    }

    private companion object {
        val baseUrl = HANIME_HOME_URL.toHttpUrl()
        val defaultClient = OkHttpClient.Builder()
            .followRedirects(true)
            .callTimeout(java.time.Duration.ofSeconds(20))
            .build()
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}

private fun isHanimeUrl(rawUrl: String): Boolean = runCatching {
    val url = rawUrl.toHttpUrl()
    url.isHttps && url.host in setOf("hanime1.me", "www.hanime1.me")
}.getOrDefault(false)
