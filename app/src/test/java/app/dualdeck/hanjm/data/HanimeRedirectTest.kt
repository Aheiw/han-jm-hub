package app.dualdeck.hanjm.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HanimeRedirectTest {
    @Test
    fun readOnlyGetFollowsSupportedRedirectsWithinHanimeAndRefreshesCookiePerHost() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val response = when (request.url.encodedPath) {
                "/search" -> redirect(request, 301, "https://www.hanime1.me/step-one")
                "/step-one" -> redirect(request, 302, "/step-two")
                "/step-two" -> redirect(request, 303, "/step-three")
                "/step-three" -> redirect(request, 307, "/step-four")
                "/step-four" -> redirect(request, 308, "/complete")
                "/complete" -> page(request)
                else -> error("Unexpected GET ${request.url}")
            }
            response
        }.build()
        val repository = HanimeRepository(
            client = client,
            writeCookie = { _, _ -> },
            siteCookies = { rawUrl ->
                when (rawUrl.toHttpUrl().host) {
                    "hanime1.me" -> "session=primary"
                    "www.hanime1.me" -> "session=www"
                    else -> "session=must-not-be-sent"
                }
            }
        )

        repository.search("redirects", 1, catalog = true)

        assertEquals(6, requests.size)
        assertTrue(requests.all { it.method == "GET" })
        assertEquals("session=primary", requests.first().header("Cookie"))
        assertTrue(requests.drop(1).all { it.header("Cookie") == "session=www" })
        assertTrue(requests.all { it.url.host in setOf("hanime1.me", "www.hanime1.me") })
    }

    @Test
    fun readOnlyGetRejectsExternalRedirectBeforeSendingCookiesThere() = runBlocking {
        val requests = mutableListOf<Request>()
        val repository = repository { chain ->
            requests += chain.request()
            redirect(chain.request(), 302, "https://example.com/collect")
        }

        val error = runCatching { repository.search("external", 1, catalog = true) }.exceptionOrNull()

        assertTrue(error is java.io.IOException)
        assertEquals(1, requests.size)
        assertEquals("session=sample", requests.single().header("Cookie"))
        assertEquals("hanime1.me", requests.single().url.host)
    }

    @Test
    fun readOnlyGetRejectsRedirectLoopsAndExcessiveRedirects() = runBlocking {
        val loopRequests = mutableListOf<Request>()
        val looping = repository { chain ->
            val request = chain.request()
            loopRequests += request
            when (request.url.encodedPath) {
                "/search" -> redirect(request, 302, "/loop")
                "/loop" -> redirect(request, 301, "/search?page=1&query=loop")
                else -> error("Unexpected GET ${request.url}")
            }
        }
        val loopError = runCatching { looping.search("loop", 1, catalog = true) }.exceptionOrNull()
        assertTrue(loopError?.message.orEmpty().contains("循环"))
        assertEquals(2, loopRequests.size)

        val longRequests = mutableListOf<Request>()
        val tooMany = repository { chain ->
            val request = chain.request()
            longRequests += request
            redirect(request, 302, "/redirect-${longRequests.size}")
        }
        val limitError = runCatching { tooMany.search("limit", 1, catalog = true) }.exceptionOrNull()
        assertTrue(limitError?.message.orEmpty().contains("次数过多"))
        assertEquals(6, longRequests.size)
    }

    @Test
    fun postRedirectIsNotAutomaticallyReplayed() = runBlocking {
        val requests = mutableListOf<Request>()
        val repository = repository { chain ->
            val request = chain.request()
            requests += request
            when (request.method) {
                "GET" -> page(request, """<input name="_token" value="fresh-token">""")
                "POST" -> redirect(request, 307, "/login-confirm")
                else -> error("Unexpected ${request.method} ${request.url}")
            }
        }

        val error = runCatching {
            repository.nativeLogin("reader@example.test", "secret")
        }.exceptionOrNull()

        assertTrue(error is HanimeHttpStatusException)
        assertEquals(1, requests.count { it.method == "POST" })
        assertEquals(2, requests.size)
    }

    @Test
    fun cloudflareChallengeClassificationRequiresTheChallengeHeader() = runBlocking {
        suspend fun searchFailure(header: String?): HanimeHttpStatusException {
            val repository = repository { chain ->
                val request = chain.request()
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .message("Forbidden").code(403)
                    .apply { if (header != null) header("cf-mitigated", header) }
                    .body("".toResponseBody()).build()
            }
            return checkNotNull(
                runCatching { repository.search("blocked", 1, catalog = true) }.exceptionOrNull()
                    as? HanimeHttpStatusException
            )
        }

        val challenge = searchFailure("challenge")
        val ordinaryForbidden = searchFailure(null)

        assertTrue(challenge.cloudflareChallenge)
        assertEquals(HANIME_CLOUDFLARE_CHALLENGE_ERROR, challenge.message)
        assertEquals("https://hanime1.me/search?page=1&query=blocked", challenge.verificationUrl)
        assertFalse(ordinaryForbidden.cloudflareChallenge)
        assertNull(ordinaryForbidden.verificationUrl)
        assertEquals("站点请求失败（HTTP 403）", ordinaryForbidden.message)
    }

    @Test
    fun verificationUrlKeepsTrustedSearchAndWatchParametersWithoutCredentialsOrExternalHosts() {
        val search = "https://hanime1.me/search?query=moon%20light&tags%5B%5D=Studio&page=2"
        val watch = "https://www.hanime1.me/watch?v=fixture_123"
        assertEquals(search, hanimeVerificationUrl(search))
        assertEquals(watch, hanimeVerificationUrl("$watch#player"))
        for (invalid in listOf(
            "https://hanime1.me.attacker.invalid/search?query=moon",
            "https://attacker.invalid/watch?v=fixture_123",
            "https://name:password@hanime1.me/search",
            "https://hanime1.me:444/search",
            "http://hanime1.me/search",
            "javascript:alert(1)",
            "not a url"
        )) {
            assertNull(hanimeVerificationUrl(invalid))
            assertNull(HanimeHttpStatusException(403, "challenge", invalid).verificationUrl)
        }
    }

    @Test
    fun challengeOnAPostDoesNotOfferItsWriteRequestForBrowserReplay() = runBlocking {
        val repository = repository { chain ->
            val request = chain.request()
            if (request.method == "GET") page(request, """<input name="_token" value="fresh-token">""")
            else Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .message("Forbidden").code(403).header("cf-mitigated", "challenge")
                .body("".toResponseBody()).build()
        }
        val error = runCatching {
            repository.nativeLogin("reader@example.test", "fixture-password")
        }.exceptionOrNull() as HanimeHttpStatusException
        assertTrue(error.cloudflareChallenge)
        assertNull(error.verificationUrl)
    }

    private fun repository(
        interceptor: (okhttp3.Interceptor.Chain) -> Response
    ) = HanimeRepository(
        client = OkHttpClient.Builder().addInterceptor { chain -> interceptor(chain) }.build(),
        writeCookie = { _, _ -> },
        siteCookies = { "session=sample" }
    )

    private fun redirect(request: Request, code: Int, location: String) =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .message("Redirect").code(code).header("Location", location)
            .body("".toResponseBody()).build()

    private fun page(request: Request, body: String = "<html><body></body></html>") =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .message("OK").code(200).body(body.toResponseBody()).build()
}
