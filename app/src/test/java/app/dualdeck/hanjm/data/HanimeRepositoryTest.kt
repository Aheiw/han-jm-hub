package app.dualdeck.hanjm.data

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class HanimeRepositoryTest {
    @Test
    fun searchUsesTheUpstreamEndpointAndPreservesTheSubmittedQuery() {
        val url = hanimeSearchUrl("  moon light  ", page = 2)

        assertEquals("hanime1.me", url.host)
        assertEquals("/search", url.encodedPath)
        assertEquals("2", url.queryParameter("page"))
        assertEquals("moon light", url.queryParameter("query"))
    }

    @Test
    fun blankFirstPageUsesTheSiteHomeAsTheUnfilteredFeed() {
        val url = hanimeSearchUrl("", page = 1)

        assertEquals("https://hanime1.me/", url.toString())
        assertNull(url.queryParameter("query"))
    }

    @Test
    fun nativeRequestsReuseWebViewCookiesWhenPresent() {
        val url = "https://hanime1.me/search?page=1".toHttpUrl()
        val request = buildHanimeRequest(
            url = url,
            userAgent = "WebView test agent",
            browserCookie = "cf_clearance=local-test"
        )

        assertEquals("WebView test agent", request.header("User-Agent"))
        assertEquals("cf_clearance=local-test", request.header("Cookie"))
        assertEquals("https://hanime1.me/", request.header("Referer"))
    }

    @Test
    fun nativeRequestsOmitAnEmptyBrowserCookie() {
        val request = buildHanimeRequest(
            url = "https://hanime1.me/".toHttpUrl(),
            userAgent = "WebView test agent",
            browserCookie = "  "
        )

        assertNull(request.header("Cookie"))
    }

    @Test
    fun nativeRequestsRejectUntrustedHostsBeforeAttachingBrowserCookies() {
        assertThrows(IllegalArgumentException::class.java) {
            buildHanimeRequest(
                url = "https://evil.example/collect".toHttpUrl(),
                userAgent = "WebView test agent",
                browserCookie = "cf_clearance=local-test"
            )
        }
    }

    @Test
    fun redirectsStayOnHttpsHanimeHosts() {
        val start = "https://hanime1.me/search".toHttpUrl()

        assertEquals(
            "https://www.hanime1.me/search",
            resolveHanimeRedirect(start, "https://www.hanime1.me/search")?.toString()
        )
        assertNull(resolveHanimeRedirect(start, "https://evil.example/collect"))
        assertNull(resolveHanimeRedirect(start, "http://hanime1.me/search"))
        assertNull(resolveHanimeRedirect(start, "https://hanime1.me:8443/search"))
    }
}
