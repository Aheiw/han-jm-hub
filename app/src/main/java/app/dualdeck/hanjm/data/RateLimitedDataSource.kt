/*
 * Adapts Han1meViewer's SpeedLimitResponseBody behavior from revision
 * 4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122, Apache-2.0.
 */
package app.dualdeck.hanjm.data

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.math.max

internal class RateLimitedDataSource(
    private val upstream: DataSource,
    private val maxBytesPerSecond: () -> Long,
    private val nanoTime: () -> Long = System::nanoTime,
    private val sleepNanos: (Long) -> Unit = ::sleepNanos
) : DataSource {
    private var limit = 0L
    private var startedAt = 0L
    private var bytesRead = 0L

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        val length = upstream.open(dataSpec)
        limit = maxBytesPerSecond().coerceAtLeast(0L)
        startedAt = nanoTime()
        bytesRead = 0L
        return length
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = upstream.read(buffer, offset, length)
        if (limit > 0L && count > 0) {
            bytesRead += count
            val targetElapsed = (bytesRead.toDouble() * NANOS_PER_SECOND / limit)
                .coerceAtMost(Long.MAX_VALUE.toDouble()).toLong()
            val waitNanos = targetElapsed - (nanoTime() - startedAt)
            if (waitNanos > 0L) sleepNanos(waitNanos)
        }
        return count
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Throws(IOException::class)
    override fun close() {
        try {
            upstream.close()
        } finally {
            limit = 0L
            bytesRead = 0L
        }
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000.0

        fun sleepNanos(duration: Long) {
            try {
                Thread.sleep(duration / 1_000_000L, (duration % 1_000_000L).toInt())
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Download throttling interrupted").apply {
                    initCause(e)
                }
            }
        }
    }
}

internal class RateLimitedDataSourceFactory(
    private val upstream: DataSource.Factory,
    private val maxBytesPerSecond: () -> Long
) : DataSource.Factory {
    override fun createDataSource(): DataSource =
        RateLimitedDataSource(upstream.createDataSource(), maxBytesPerSecond)
}
