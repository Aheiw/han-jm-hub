package app.dualdeck.hanjm.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ImageDecodeDispatcherTest {
    @Test
    fun limitsConcurrentDecodeTasksToTwo() = runBlocking {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val started = CountDownLatch(2)
        val release = CountDownLatch(1)

        val tasks = (0 until 8).map {
            async(Dispatchers.Default) {
                withImageDecodeLimit {
                    val running = active.incrementAndGet()
                    peak.accumulateAndGet(running, ::maxOf)
                    started.countDown()
                    try {
                        check(release.await(5, TimeUnit.SECONDS))
                    } finally {
                        active.decrementAndGet()
                    }
                }
            }
        }

        val reachedLimit = withContext(Dispatchers.IO) {
            started.await(5, TimeUnit.SECONDS)
        }
        release.countDown()
        tasks.awaitAll()

        assertTrue("Two decode tasks should be able to run together", reachedLimit)
        assertEquals(2, peak.get())
    }
}
