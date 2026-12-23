package app.dualdeck.hanjm.data

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RateLimitedDataSourceTest {
    @Test
    fun throttlesCumulativeBytesAndSamplesLimitForEachOpen() {
        var now = 0L
        var limit = 4L
        val delegate = ByteDataSource(byteArrayOf(1, 2, 3, 4, 5, 6))
        val waits = mutableListOf<Long>()
        val source = RateLimitedDataSource(
            delegate,
            maxBytesPerSecond = { limit },
            nanoTime = { now },
            sleepNanos = { delay -> waits += delay; now += delay }
        )

        assertEquals(6L, source.open(dataSpec()))
        val buffer = ByteArray(4)
        assertEquals(4, source.read(buffer, 0, 4))
        assertEquals(1_000_000_000L, waits.single())
        assertEquals(2, source.read(buffer, 0, 2))
        assertEquals(500_000_000L, waits.last())

        source.close()
        limit = 0L
        assertEquals(6L, source.open(dataSpec()))
        assertEquals(4, source.read(buffer, 0, 4))
        assertEquals(2, waits.size)
        source.close()
    }

    @Test
    fun delegatesListenersUriHeadersAndClose() {
        val delegate = ByteDataSource(byteArrayOf(1))
        val source = RateLimitedDataSource(delegate, { 0L })
        val listener = object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onBytesTransferred(
                source: DataSource,
                dataSpec: DataSpec,
                isNetwork: Boolean,
                bytesTransferred: Int
            ) = Unit
            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        }

        source.addTransferListener(listener)
        source.open(dataSpec())
        assertEquals(1, delegate.listenerCount)
        assertEquals(Uri.parse("https://example.test/video"), source.uri)
        assertEquals(mapOf("Content-Type" to listOf("video/mp4")), source.responseHeaders)
        source.close()
        assertTrue(delegate.closed)
    }

    @Test
    fun delegateOpenFailureIsNotHidden() {
        val failure = IOException("open failed")
        val source = RateLimitedDataSource(ByteDataSource(byteArrayOf(1), failure), { 100L })
        val actual = runCatching { source.open(dataSpec()) }.exceptionOrNull()
        assertTrue(actual === failure)
    }

    private fun dataSpec() = DataSpec.Builder()
        .setUri("https://example.test/video")
        .setPosition(0)
        .setLength(C.LENGTH_UNSET.toLong())
        .build()

    private class ByteDataSource(
        private val bytes: ByteArray,
        private val openFailure: IOException? = null
    ) : DataSource {
        private var position = 0
        var listenerCount = 0
            private set
        var closed = false
            private set

        override fun addTransferListener(transferListener: TransferListener) {
            listenerCount++
        }

        override fun open(dataSpec: DataSpec): Long {
            openFailure?.let { throw it }
            position = dataSpec.position.toInt()
            closed = false
            return bytes.size.toLong() - position
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= bytes.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, bytes.size - position)
            bytes.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }

        override fun getUri(): Uri = Uri.parse("https://example.test/video")
        override fun getResponseHeaders(): Map<String, List<String>> =
            mapOf("Content-Type" to listOf("video/mp4"))

        override fun close() {
            closed = true
        }
    }
}
