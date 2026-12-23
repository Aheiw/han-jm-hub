package app.dualdeck.hanjm.data

import java.util.PriorityQueue
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal enum class PageRequestPriority(val value: Int) {
    PREFETCH(0),
    DOWNLOAD(50),
    VISIBLE(100)
}

/**
 * Shares in-flight page fetches and lets visible pages outrank speculative preloads.
 * A detached fetch still finishes and can populate the reader cache.
 */
internal class PriorityRequestScheduler<K, V>(
    private val logicalConcurrency: Int = DEFAULT_LOGICAL_CONCURRENCY,
    private val maxPhysicalConcurrency: Int = DEFAULT_MAX_PHYSICAL_CONCURRENCY,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private class Request<K, V>(
        val key: K,
        val sequence: Long,
        val loader: suspend () -> V
    ) {
        val result = CompletableDeferred<V>()
        val demands = mutableMapOf<Long, Int>()
        var priority = Int.MIN_VALUE
        var queued = true
        var logicallyActive = false
        var complete = false
    }

    private val lock = Any()
    private val sequence = AtomicLong()
    private val demandSequence = AtomicLong()
    private val requests = mutableMapOf<K, Request<K, V>>()
    private val running = mutableSetOf<Request<K, V>>()
    private val queued = PriorityQueue<Request<K, V>>(
        compareByDescending<Request<K, V>> { it.priority }.thenBy { it.sequence }
    )
    private var physicalRunning = 0

    init {
        require(logicalConcurrency > 0)
        require(maxPhysicalConcurrency >= logicalConcurrency)
    }

    suspend fun getOrLoad(
        key: K,
        priority: PageRequestPriority,
        loader: suspend () -> V
    ): V {
        val demandId = demandSequence.incrementAndGet()
        val request = synchronized(lock) {
            val existing = requests[key]
            val selected = existing ?: Request(key, sequence.incrementAndGet(), loader).also {
                requests[key] = it
                queued.add(it)
            }
            selected.demands[demandId] = priority.value
            updatePriorityLocked(selected)
            if (!selected.queued && !selected.logicallyActive) promoteRunningLocked(selected)
            pumpLocked()
            selected
        }

        try {
            return request.result.await()
        } finally {
            synchronized(lock) {
                request.demands.remove(demandId)
                updatePriorityLocked(request)
                if (request.demands.isEmpty() && request.queued) {
                    queued.remove(request)
                    if (requests[request.key] === request) requests.remove(request.key)
                    request.queued = false
                    request.complete = true
                } else if (request.demands.isEmpty() && request.logicallyActive) {
                    running.remove(request)
                    request.logicallyActive = false
                }
                pumpLocked()
            }
        }
    }

    private fun updatePriorityLocked(request: Request<K, V>) {
        request.priority = request.demands.values.maxOrNull() ?: Int.MIN_VALUE
        if (request.queued) {
            queued.remove(request)
            queued.add(request)
        }
    }

    private fun promoteRunningLocked(request: Request<K, V>) {
        if (request.complete || request.queued || request.logicallyActive) return
        if (running.size < logicalConcurrency) {
            request.logicallyActive = true
            running.add(request)
            return
        }
        val lowest = running.minWithOrNull(
            compareBy<Request<K, V>> { it.priority }.thenByDescending { it.sequence }
        ) ?: return
        if (request.priority > lowest.priority) {
            running.remove(lowest)
            lowest.logicallyActive = false
            running.add(request)
            request.logicallyActive = true
        }
    }

    private fun pumpLocked() {
        while (queued.isNotEmpty() && physicalRunning < maxPhysicalConcurrency) {
            val next = queued.peek() ?: return
            val physicalLimit = if (next.priority >= PageRequestPriority.VISIBLE.value) {
                maxPhysicalConcurrency
            } else {
                (maxPhysicalConcurrency - 1).coerceAtLeast(1)
            }
            if (physicalRunning >= physicalLimit) return

            if (running.size >= logicalConcurrency) {
                val lowest = running.minWithOrNull(
                    compareBy<Request<K, V>> { it.priority }.thenByDescending { it.sequence }
                ) ?: return
                if (next.priority <= lowest.priority) return
                running.remove(lowest)
                lowest.logicallyActive = false
            }

            queued.remove()
            next.queued = false
            next.logicallyActive = true
            running.add(next)
            physicalRunning++
            scope.launch { execute(next) }
        }
    }

    private suspend fun execute(request: Request<K, V>) {
        val outcome = try {
            Result.success(request.loader())
        } catch (error: Throwable) {
            Result.failure(error)
        }
        synchronized(lock) {
            if (request.complete) return
            request.complete = true
            request.logicallyActive = false
            running.remove(request)
            physicalRunning--
            if (requests[request.key] === request) requests.remove(request.key)
            outcome.fold(
                onSuccess = request.result::complete,
                onFailure = request.result::completeExceptionally
            )
            pumpLocked()
        }
    }

    companion object {
        const val DEFAULT_LOGICAL_CONCURRENCY = 3
        const val DEFAULT_MAX_PHYSICAL_CONCURRENCY = 12
    }
}
