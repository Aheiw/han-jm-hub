package app.dualdeck.hanjm.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PriorityRequestSchedulerTest {
    @Test
    fun visibleRequestTakesLogicalSlotFromBlockedPrefetch() = runBlocking {
        val scheduler = PriorityRequestScheduler<String, String>(
            logicalConcurrency = 2,
            maxPhysicalConcurrency = 3,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        )
        val releasePrefetch = CompletableDeferred<Unit>()
        val prefetchStarted = List(2) { CompletableDeferred<Unit>() }
        val visibleStarted = CompletableDeferred<Unit>()
        val prefetches = List(2) { index ->
            async(Dispatchers.Default) {
                scheduler.getOrLoad("prefetch-$index", PageRequestPriority.PREFETCH) {
                    prefetchStarted[index].complete(Unit)
                    releasePrefetch.await()
                    "prefetch"
                }
            }
        }
        val visible = async(Dispatchers.Default) {
            scheduler.getOrLoad("visible", PageRequestPriority.VISIBLE) {
                visibleStarted.complete(Unit)
                "visible"
            }
        }

        try {
            prefetchStarted.forEach { withTimeout(5_000) { it.await() } }
            withTimeout(5_000) { visibleStarted.await() }
            assertEquals("visible", withTimeout(5_000) { visible.await() })
        } finally {
            releasePrefetch.complete(Unit)
            prefetches.forEach { it.cancel() }
        }
    }

    @Test
    fun visibleRequestStartsWhileDetachedPrefetchesOccupyAllNonVisibleSlots() = runBlocking {
        val scheduler = PriorityRequestScheduler<String, String>(
            logicalConcurrency = 2,
            maxPhysicalConcurrency = 3,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        )
        val releasePrefetches = CompletableDeferred<Unit>()
        val prefetchStarted = List(2) { CompletableDeferred<Unit>() }
        val queuedPrefetchStarted = CompletableDeferred<Unit>()
        val visibleStarted = CompletableDeferred<Unit>()
        val prefetches = List(2) { index ->
            async(Dispatchers.Default) {
                scheduler.getOrLoad("detached-$index", PageRequestPriority.PREFETCH) {
                    prefetchStarted[index].complete(Unit)
                    releasePrefetches.await()
                    "prefetch"
                }
            }
        }
        val queuedPrefetch = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            scheduler.getOrLoad("queued-prefetch", PageRequestPriority.PREFETCH) {
                queuedPrefetchStarted.complete(Unit)
                "queued"
            }
        }

        try {
            prefetchStarted.forEach { withTimeout(5_000) { it.await() } }
            prefetches.forEach { it.cancel() }
            withTimeout(5_000) { prefetches.forEach { it.join() } }

            assertTrue(!queuedPrefetchStarted.isCompleted)
            val visible = async(Dispatchers.Default) {
                scheduler.getOrLoad("visible", PageRequestPriority.VISIBLE) {
                    visibleStarted.complete(Unit)
                    "visible"
                }
            }

            withTimeout(5_000) { visibleStarted.await() }
            assertEquals("visible", withTimeout(5_000) { visible.await() })
            assertTrue(!queuedPrefetchStarted.isCompleted)
        } finally {
            releasePrefetches.complete(Unit)
            prefetches.forEach { it.cancel() }
            queuedPrefetch.cancel()
        }
    }

    @Test
    fun visibleDemandPromotesQueuedPrefetchAndSharesItsSingleLoad() = runBlocking {
        val scheduler = PriorityRequestScheduler<String, String>(
            logicalConcurrency = 1,
            maxPhysicalConcurrency = 2,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        )
        val releaseFirst = CompletableDeferred<Unit>()
        val firstStarted = CompletableDeferred<Unit>()
        val promotedStarted = CompletableDeferred<Unit>()
        var promotedLoads = 0

        val first = async(Dispatchers.Default) {
            scheduler.getOrLoad("first", PageRequestPriority.PREFETCH) {
                firstStarted.complete(Unit)
                releaseFirst.await()
                "first"
            }
        }
        try {
            withTimeout(5_000) { firstStarted.await() }
            val queuedPrefetch = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                scheduler.getOrLoad("next", PageRequestPriority.PREFETCH) {
                    promotedLoads++
                    promotedStarted.complete(Unit)
                    "next"
                }
            }
            val visible = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                scheduler.getOrLoad("next", PageRequestPriority.VISIBLE) {
                    promotedLoads++
                    "duplicate"
                }
            }

            withTimeout(5_000) { promotedStarted.await() }
            assertEquals("next", withTimeout(5_000) { visible.await() })
            assertEquals("next", withTimeout(5_000) { queuedPrefetch.await() })
            assertEquals(1, promotedLoads)
        } finally {
            releaseFirst.complete(Unit)
            first.cancel()
            assertTrue(first.isCancelled || first.isCompleted)
        }
    }
}
