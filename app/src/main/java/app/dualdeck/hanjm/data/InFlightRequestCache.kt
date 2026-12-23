package app.dualdeck.hanjm.data

import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class SharedRequestOwnerCancelledException(cause: CancellationException) :
    IllegalStateException("Shared request owner was cancelled before completion", cause)

/**
 * Shares one in-flight load per key and stores successful values in the caller-owned cache.
 */
internal class InFlightRequestCache<K, V>(
    private val cacheGet: (K) -> V?,
    private val cachePut: (K, V) -> Unit
) {
    private val inFlight = ConcurrentHashMap<K, CompletableDeferred<V>>()

    suspend fun getOrLoad(key: K, loader: suspend () -> V): V {
        while (true) {
            currentCoroutineContext().ensureActive()
            cacheGet(key)?.let { return it }

            val created = CompletableDeferred<V>()
            val existing = inFlight.putIfAbsent(key, created)
            if (existing != null) {
                try {
                    return existing.await()
                } catch (_: SharedRequestOwnerCancelledException) {
                    continue
                }
            }

            return try {
                // Re-check after becoming the owner in case another path filled the cache.
                val value = cacheGet(key) ?: loader().also { cachePut(key, it) }
                created.complete(value)
                value
            } catch (error: Throwable) {
                inFlight.remove(key, created)
                created.completeExceptionally(
                    if (error is CancellationException) {
                        SharedRequestOwnerCancelledException(error)
                    } else {
                        error
                    }
                )
                throw error
            } finally {
                inFlight.remove(key, created)
            }
        }
    }
}
