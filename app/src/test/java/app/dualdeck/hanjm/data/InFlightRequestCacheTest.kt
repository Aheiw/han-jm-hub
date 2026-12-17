package app.dualdeck.hanjm.data

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class InFlightRequestCacheTest {
    @Test
    fun sharesOneLoadAndCachesItsResult() = runBlocking {
        val cache = ConcurrentHashMap<String, String>()
        val requests = InFlightRequestCache<String, String>(
            cacheGet = { cache[it] },
            cachePut = { key, value -> cache[key] = value }
        )
        val loaderCalls = AtomicInteger()
        val loaderStarted = CompletableDeferred<Unit>()
        val releaseLoader = CompletableDeferred<Unit>()

        val first = async(Dispatchers.Default) {
            requests.getOrLoad("same") {
                loaderCalls.incrementAndGet()
                loaderStarted.complete(Unit)
                releaseLoader.await()
                "value"
            }
        }
        loaderStarted.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            requests.getOrLoad("same") {
                loaderCalls.incrementAndGet()
                "unexpected"
            }
        }

        releaseLoader.complete(Unit)

        assertEquals(listOf("value", "value"), listOf(first.await(), second.await()))
        assertEquals(1, loaderCalls.get())
        assertEquals("value", cache["same"])
        assertEquals(
            "value",
            requests.getOrLoad("same") {
                loaderCalls.incrementAndGet()
                "unexpected"
            }
        )
        assertEquals(1, loaderCalls.get())
    }

    @Test
    fun propagatesFailureToWaitersAndAllowsRetry() = runBlocking {
        supervisorScope {
            val requests = InFlightRequestCache<String, String>(
                cacheGet = { null },
                cachePut = { _, _ -> }
            )
            val loaderCalls = AtomicInteger()
            val loaderStarted = CompletableDeferred<Unit>()
            val releaseFailure = CompletableDeferred<Unit>()
            val expected = IllegalStateException("temporary failure")

            val first = async(Dispatchers.Default) {
                requests.getOrLoad("same") {
                    loaderCalls.incrementAndGet()
                    loaderStarted.complete(Unit)
                    releaseFailure.await()
                    throw expected
                }
            }
            loaderStarted.await()
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                requests.getOrLoad("same") {
                    loaderCalls.incrementAndGet()
                    "unexpected"
                }
            }
            releaseFailure.complete(Unit)

            assertSameFailure(expected, first)
            assertSameFailure(expected, second)
            assertEquals(1, loaderCalls.get())

            assertEquals(
                "retried",
                requests.getOrLoad("same") {
                    loaderCalls.incrementAndGet()
                    "retried"
                }
            )
            assertEquals(2, loaderCalls.get())
        }
    }

    @Test
    fun differentKeysLoadInParallel() = runBlocking {
        val cache = ConcurrentHashMap<String, String>()
        val requests = InFlightRequestCache<String, String>(
            cacheGet = { cache[it] },
            cachePut = { key, value -> cache[key] = value }
        )
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val started = CountDownLatch(2)
        val release = CompletableDeferred<Unit>()

        val tasks = listOf("first", "second").map { key ->
            async(Dispatchers.Default) {
                requests.getOrLoad(key) {
                    val running = active.incrementAndGet()
                    peak.accumulateAndGet(running, ::maxOf)
                    started.countDown()
                    try {
                        release.await()
                        key
                    } finally {
                        active.decrementAndGet()
                    }
                }
            }
        }

        assertTrue("Both keys should start before either completes", started.await(5, TimeUnit.SECONDS))
        release.complete(Unit)
        assertEquals(listOf("first", "second"), tasks.awaitAll())
        assertEquals(2, peak.get())
    }

    @Test
    fun cancelingAWaiterDoesNotCancelTheOwner() = runBlocking {
        val requests = InFlightRequestCache<String, String>(
            cacheGet = { null },
            cachePut = { _, _ -> }
        )
        val loaderStarted = CompletableDeferred<Unit>()
        val releaseLoader = CompletableDeferred<Unit>()
        val loaderCalls = AtomicInteger()

        val owner = async(Dispatchers.Default) {
            requests.getOrLoad("same") {
                loaderCalls.incrementAndGet()
                loaderStarted.complete(Unit)
                releaseLoader.await()
                "value"
            }
        }
        loaderStarted.await()
        val waiter = async(start = CoroutineStart.UNDISPATCHED) {
            requests.getOrLoad("same") {
                loaderCalls.incrementAndGet()
                "unexpected"
            }
        }

        waiter.cancel()
        waiter.join()
        releaseLoader.complete(Unit)

        assertEquals("value", owner.await())
        assertEquals(1, loaderCalls.get())
    }

    @Test
    fun cacheHitSkipsLoader() = runBlocking {
        val cache = ConcurrentHashMap<String, String>()
        cache["cached"] = "already"
        val requests = InFlightRequestCache<String, String>(
            cacheGet = { cache[it] },
            cachePut = { key, value -> cache[key] = value }
        )
        val loaderCalls = AtomicInteger()

        assertEquals(
            "already",
            requests.getOrLoad("cached") {
                loaderCalls.incrementAndGet()
                "unexpected"
            }
        )
        assertEquals(0, loaderCalls.get())
    }

    @Test
    fun ownerCancellationRemovesRequestAndAllowsRetry() = runBlocking {
        supervisorScope {
            val requests = InFlightRequestCache<String, String>(
                cacheGet = { null },
                cachePut = { _, _ -> }
            )
            val loaderCalls = AtomicInteger()
            val loaderStarted = CompletableDeferred<Unit>()
            val owner = async(Dispatchers.Default) {
                requests.getOrLoad("same") {
                    loaderCalls.incrementAndGet()
                    loaderStarted.complete(Unit)
                    CompletableDeferred<Unit>().await()
                    "unreachable"
                }
            }

            loaderStarted.await()
            owner.cancel()
            try {
                owner.await()
                fail("Expected owner cancellation")
            } catch (_: CancellationException) {
                // The failed request must be removed before a retry can proceed.
            }

            assertEquals(
                "retried",
                requests.getOrLoad("same") {
                    loaderCalls.incrementAndGet()
                    "retried"
                }
            )
            assertEquals(2, loaderCalls.get())
        }
    }

    private suspend fun assertSameFailure(
        expected: IllegalStateException,
        deferred: Deferred<String>
    ) {
        try {
            deferred.await()
            fail("Expected the shared load to fail")
        } catch (error: IllegalStateException) {
            assertEquals(expected.javaClass, error.javaClass)
            assertEquals(expected.message, error.message)
        }
    }
}
