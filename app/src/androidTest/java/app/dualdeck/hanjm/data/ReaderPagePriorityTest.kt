package app.dualdeck.hanjm.data

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jukomu.jmcomic.api.model.JmImage
import io.github.jukomu.jmcomic.core.client.impl.JmApiClient
import io.github.jukomu.jmcomic.core.config.JmConfiguration
import io.github.jukomu.jmcomic.core.net.provider.JmDomainManager
import java.io.ByteArrayOutputStream
import java.net.CookieManager
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderPagePriorityTest {
    @Test
    fun visiblePageStartsBeforeObsoleteSlowPrefetchResponsesFinish() =
        withSlowPrefetchFixture(promoteQueuedPrefetch = false)

    @Test
    fun visiblePagePromotesAnExistingPrefetchWithoutFetchingItTwice() =
        withSlowPrefetchFixture(promoteQueuedPrefetch = true)

    private fun withSlowPrefetchFixture(promoteQueuedPrefetch: Boolean) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runId = UUID.randomUUID().toString()
        val images = (0..3).map { page ->
            JmImage(
                "1", "2", "$page.png",
                "https://example.invalid/reader-priority/$runId/$page.png", null, page + 1
            )
        }
        val slowRequestsStarted = CountDownLatch(3)
        val releaseSlowResponses = CountDownLatch(1)
        val currentPageStarted = CountDownLatch(1)
        val currentPageRequests = AtomicInteger()
        val bytes = png()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val page = images.indexOfFirst {
                android.net.Uri.parse(it.url()).path == request.url.encodedPath
            }
            check(request.url.host == "example.invalid" && page >= 0) {
                "Unexpected fixture request: ${request.url}"
            }
            if (page < 3) {
                slowRequestsStarted.countDown()
                check(releaseSlowResponses.await(15, TimeUnit.SECONDS)) {
                    "Slow prefetch response was not released"
                }
            } else {
                currentPageRequests.incrementAndGet()
                currentPageStarted.countDown()
            }
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(bytes.toResponseBody("image/png".toMediaType()))
                .build()
        }.build()
        val domains = JmDomainManager(listOf("example.invalid")).apply { setInitialized(true) }
        val client = JmApiClient(
            JmConfiguration.Builder().retryTimes(0).cacheSize(0).build(),
            http,
            CookieManager(),
            domains
        )
        val field = JmRepository::class.java.getDeclaredField("clientFuture").apply {
            isAccessible = true
        }
        val originalClient = synchronized(JmRepository) {
            field.get(JmRepository).also {
                field.set(JmRepository, CompletableFuture.completedFuture(client))
            }
        }
        val prefetches = images.take(3).map { image ->
            async(Dispatchers.IO) { JmRepository.prefetchReaderPage(context, image) }
        }
        var queuedPrefetch: kotlinx.coroutines.Deferred<Unit>? = null
        var visiblePage: kotlinx.coroutines.Deferred<Bitmap>? = null
        try {
            assertTrue(
                "Three old prefetch requests did not reach the controlled HTTP boundary",
                slowRequestsStarted.await(5, TimeUnit.SECONDS)
            )
            if (promoteQueuedPrefetch) {
                queuedPrefetch = async(Dispatchers.IO) {
                    JmRepository.prefetchReaderPage(context, images.last())
                }
            } else {
                prefetches.forEach { it.cancel() }
            }
            visiblePage = async(Dispatchers.IO) {
                JmRepository.imageBitmap(context, images.last(), requestedWidth = 100)
            }
            assertTrue(
                "The visible page waited for obsolete prefetch responses",
                currentPageStarted.await(5, TimeUnit.SECONDS)
            )
            assertEquals(
                "The visible page should finish while the old responses are still blocked",
                0xff00ffff.toInt(),
                withTimeout(5_000) { checkNotNull(visiblePage).await() }.getPixel(50, 50)
            )
            assertEquals(1, currentPageRequests.get())
        } finally {
            releaseSlowResponses.countDown()
            withTimeout(10_000) {
                prefetches.forEach { it.cancelAndJoin() }
                queuedPrefetch?.cancelAndJoin()
                visiblePage?.cancelAndJoin()
            }
            synchronized(JmRepository) { field.set(JmRepository, originalClient) }
            client.close()
            http.connectionPool.evictAll()
            http.dispatcher.executorService.shutdown()
            val cache = BoundedPageByteCache(java.io.File(context.cacheDir, "jm-reader-pages"))
            images.forEach { image ->
                val key = imagePageCacheKey(image).storageKey()
                cache.get(key)?.let { cache.removeIfUnchanged(key, it, cache.generation()) }
            }
        }
    }

    private fun png(): ByteArray {
        val bitmap = Bitmap.createBitmap(100, 120, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(Color.CYAN)
            ByteArrayOutputStream().also {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }
}
