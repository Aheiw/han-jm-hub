package app.dualdeck.hanjm.data

import io.github.jukomu.jmcomic.api.model.JmImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal object ReaderChapterManifest {
    private const val VERSION = 2
    private const val MAX_PAGES = 20_000
    const val MAX_BYTES = 4L * 1024L * 1024L
    const val FRESH_FOR_MS = 6L * 60L * 60L * 1_000L

    data class Entry(val images: List<JmImage>, val fetchedAtMs: Long?) {
        fun isFresh(nowMs: Long): Boolean = fetchedAtMs != null &&
            nowMs >= fetchedAtMs && nowMs - fetchedAtMs < FRESH_FOR_MS
    }

    fun encode(
        chapterId: String,
        images: List<JmImage>,
        fetchedAtMs: Long = System.currentTimeMillis()
    ): ByteArray {
        require(images.size in 1..MAX_PAGES)
        require(fetchedAtMs >= 0L)
        return ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).use { output ->
                output.writeInt(VERSION)
                output.writeUTF(chapterId)
                output.writeLong(fetchedAtMs)
                output.writeInt(images.size)
                images.forEach { image ->
                    output.writeUTF(image.photoId())
                    output.writeUTF(image.scrambleId())
                    output.writeUTF(image.filename())
                    output.writeUTF(image.url())
                    output.writeUTF(image.queryParams().orEmpty())
                    output.writeInt(image.sortOrder())
                    require(bytes.size().toLong() <= MAX_BYTES)
                }
            }
        }.toByteArray().also { require(it.size.toLong() <= MAX_BYTES) }
    }

    fun decode(chapterId: String, bytes: ByteArray): List<JmImage>? =
        decodeEntry(chapterId, bytes)?.images

    fun decodeEntry(chapterId: String, bytes: ByteArray): Entry? = runCatching {
        require(bytes.size.toLong() <= MAX_BYTES)
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val version = input.readInt()
            require(version in 1..VERSION)
            require(input.readUTF() == chapterId)
            val fetchedAtMs = if (version >= 2) input.readLong().also { require(it >= 0L) } else null
            val count = input.readInt()
            require(count in 1..MAX_PAGES)
            val images = List(count) {
                JmImage(
                    input.readUTF(), input.readUTF(), input.readUTF(),
                    input.readUTF(), input.readUTF(), input.readInt()
                )
            }
            require(input.available() == 0)
            Entry(images, fetchedAtMs)
        }
    }.getOrNull()
}

internal class ReaderChapterImageCache(
    private val storage: BoundedPageByteCache,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private data class RequestKey(val chapterId: String, val generation: Long)

    private val requests = InFlightRequestCache<RequestKey, List<JmImage>>(
        cacheGet = { null },
        cachePut = { _, _ -> }
    )

    suspend fun images(
        chapterId: String,
        forceRefresh: Boolean = false,
        onCachedImages: suspend (List<JmImage>) -> Unit = {},
        fetchImages: suspend () -> List<JmImage>
    ): List<JmImage> {
        val generation = storage.generation()
        fun readEntry(): ReaderChapterManifest.Entry? {
            val bytes = storage.get(chapterId) ?: return null
            return ReaderChapterManifest.decodeEntry(chapterId, bytes).also {
                if (it == null) storage.removeIfUnchanged(chapterId, bytes, generation)
            }
        }
        val cached = readEntry()
        if (!forceRefresh && cached?.isFresh(nowMs()) == true) return cached.images

        // Stale metadata remains usable offline while its network refresh is pending.
        if (cached != null) onCachedImages(cached.images)
        return requests.getOrLoad(RequestKey(chapterId, generation)) {
            val latest = readEntry()
            if (!forceRefresh && latest?.isFresh(nowMs()) == true) {
                return@getOrLoad latest.images
            }
            try {
                val images = fetchImages()
                currentCoroutineContext().ensureActive()
                check(images.isNotEmpty()) { "The chapter contains no readable pages" }
                runCatching { ReaderChapterManifest.encode(chapterId, images, nowMs()) }
                    .getOrNull()?.let { storage.put(chapterId, it, generation) }
                images
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                readEntry()?.images ?: cached?.images ?: throw error
            }
        }
    }

    fun stats(): PageByteCacheStats = storage.stats()

    fun clear() = storage.clear()
}
