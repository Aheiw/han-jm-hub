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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class InFlightRequestCacheTest {
    private companion object {
        const val TEST_TIMEOUT_MILLIS = 5_000L
    }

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

        try {
            awaitWithin(loaderStarted)
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                requests.getOrLoad("same") {
                    loaderCalls.incrementAndGet()
                    "unexpected"
                }
            }
            releaseLoader.complete(Unit)
            assertEquals(
                listOf("value", "value"),
                listOf(awaitWithin(first), awaitWithin(second))
            )
        } finally {
            releaseLoader.complete(Unit)
        }
        assertEquals(1, loaderCalls.get())
        assertEquals("value", cache["same"])
        assertEquals(
            "value",
            withTimeout(TEST_TIMEOUT_MILLIS) {
                requests.getOrLoad("same") {
                    loaderCalls.incrementAndGet()
                    "unexpected"
                }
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
            try {
                awaitWithin(loaderStarted)
                val second = async(start = CoroutineStart.UNDISPATCHED) {
                    requests.getOrLoad("same") {
                        loaderCalls.incrementAndGet()
                        "unexpected"
                    }
                }
                releaseFailure.complete(Unit)
                assertSameFailure(expected, first)
                assertSameFailure(expected, second)
            } finally {
                releaseFailure.complete(Unit)
            }
            assertEquals(1, loaderCalls.get())

            assertEquals(
                "retried",
                withTimeout(TEST_TIMEOUT_MILLIS) {
                    requests.getOrLoad("same") {
                        loaderCalls.incrementAndGet()
                        "retried"
                    }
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

        try {
            assertTrue(
                "Both keys should start before either completes",
                withTimeout(TEST_TIMEOUT_MILLIS) {
                    started.await(TEST_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                }
            )
            release.complete(Unit)
            assertEquals(
                listOf("first", "second"),
                withTimeout(TEST_TIMEOUT_MILLIS) { tasks.awaitAll() }
            )
        } finally {
            release.complete(Unit)
        }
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
        try {
            awaitWithin(loaderStarted)
            val waiter = async(start = CoroutineStart.UNDISPATCHED) {
                requests.getOrLoad("same") {
                    loaderCalls.incrementAndGet()
                    "unexpected"
                }
            }
            waiter.cancel()
            waiter.join()
            releaseLoader.complete(Unit)
            assertEquals("value", awaitWithin(owner))
        } finally {
            releaseLoader.complete(Unit)
        }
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
    fun cancelledCallerStopsBeforeReadingCachedValue() = runBlocking {
        val cacheReads = AtomicInteger()
        val requests = InFlightRequestCache<String, String>(
            cacheGet = {
                cacheReads.incrementAndGet()
                "cached"
            },
            cachePut = { _, _ -> }
        )

        supervisorScope {
            val caller = launch(start = CoroutineStart.UNDISPATCHED) {
                currentCoroutineContext().cancel()
                requests.getOrLoad("same") { error("Cancelled caller must not load") }
            }
            caller.join()
            assertTrue(caller.isCancelled)
        }

        assertEquals(0, cacheReads.get())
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

            try {
                awaitWithin(loaderStarted)
                owner.cancel()
                withTimeout(TEST_TIMEOUT_MILLIS) { owner.join() }
                assertTrue(owner.isCancelled)
            } finally {
                owner.cancel()
            }

            assertEquals(
                "retried",
                withTimeout(TEST_TIMEOUT_MILLIS) {
                    requests.getOrLoad("same") {
                        loaderCalls.incrementAndGet()
                        "retried"
                    }
                }
            )
            assertEquals(2, loaderCalls.get())
        }
    }

    @Test
    fun ownerCancellationLetsActiveWaiterRetryAsNewOwner() = runBlocking {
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

            try {
                awaitWithin(loaderStarted)
                val waiter = async(start = CoroutineStart.UNDISPATCHED) {
                    requests.getOrLoad("same") {
                        loaderCalls.incrementAndGet()
                        "retried"
                    }
                }

                owner.cancel()
                withTimeout(TEST_TIMEOUT_MILLIS) { owner.join() }
                assertEquals("retried", awaitWithin(waiter))
                assertEquals(2, loaderCalls.get())
            } finally {
                owner.cancel()
            }
        }
    }

    @Test
    fun ownerCancellationLetsMultipleWaitersShareOneRetry() = runBlocking {
        supervisorScope {
            val requests = InFlightRequestCache<String, String>(
                cacheGet = { null },
                cachePut = { _, _ -> }
            )
            val loaderCalls = AtomicInteger()
            val firstLoadStarted = CompletableDeferred<Unit>()
            val retryLoadStarted = CompletableDeferred<Unit>()
            val releaseRetry = CompletableDeferred<Unit>()
            val owner = async(Dispatchers.Default) {
                requests.getOrLoad("same") {
                    loaderCalls.incrementAndGet()
                    firstLoadStarted.complete(Unit)
                    CompletableDeferred<Unit>().await()
                    "unreachable"
                }
            }

            try {
                awaitWithin(firstLoadStarted)
                // Inline resumption makes a retry compete with the cancelled owner's finally block.
                val waiters = List(4) {
                    async(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
                        requests.getOrLoad("same") {
                            if (loaderCalls.incrementAndGet() == 2) {
                                retryLoadStarted.complete(Unit)
                            }
                            releaseRetry.await()
                            "retried"
                        }
                    }
                }

                owner.cancel()
                awaitWithin(retryLoadStarted)
                withTimeout(TEST_TIMEOUT_MILLIS) { owner.join() }
                val lateWaiter = async(
                    Dispatchers.Unconfined,
                    start = CoroutineStart.UNDISPATCHED
                ) {
                    requests.getOrLoad("same") {
                        loaderCalls.incrementAndGet()
                        "unexpected"
                    }
                }
                releaseRetry.complete(Unit)

                assertEquals(
                    List(5) { "retried" },
                    withTimeout(TEST_TIMEOUT_MILLIS) {
                        (waiters + lateWaiter).awaitAll()
                    }
                )
                assertEquals(2, loaderCalls.get())
            } finally {
                owner.cancel()
                releaseRetry.complete(Unit)
            }
        }
    }

    private suspend fun assertSameFailure(
        expected: IllegalStateException,
        deferred: Deferred<String>
    ) {
        try {
            awaitWithin(deferred)
            fail("Expected the shared load to fail")
        } catch (error: IllegalStateException) {
            assertEquals(expected.javaClass, error.javaClass)
            assertEquals(expected.message, error.message)
        }
    }

    private suspend fun <T> awaitWithin(deferred: Deferred<T>): T =
        withTimeout(TEST_TIMEOUT_MILLIS) { deferred.await() }
}
