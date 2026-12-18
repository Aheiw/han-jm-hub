package app.dualdeck.hanjm.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import io.github.jukomu.jmcomic.api.model.JmImage
import io.github.jukomu.jmcomic.api.model.SearchQuery
import io.github.jukomu.jmcomic.core.JmComic
import io.github.jukomu.jmcomic.core.client.AbstractJmClient
import io.github.jukomu.jmcomic.core.client.impl.JmApiClient
import io.github.jukomu.jmcomic.core.config.JmConfiguration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

data class ComicSummary(
    val id: String,
    val title: String,
    val authors: List<String>,
    val tags: List<String>,
    val coverUrl: String
)

data class ComicDetail(
    val id: String,
    val title: String,
    val description: String,
    val authors: List<String>,
    val tags: List<String>,
    val coverUrl: String,
    val chapters: List<ChapterSummary>
)

data class ChapterSummary(
    val id: String,
    val title: String,
    val sortOrder: Int
)

data class ComicSearchPage(
    val items: List<ComicSummary>,
    val page: Int,
    val totalPages: Int
)

internal fun imageSampleSize(
    sourceWidth: Int,
    sourceHeight: Int,
    requestedWidth: Int,
    maxDecodedPixels: Long
): Int {
    if (
        sourceWidth <= 0 ||
        sourceHeight <= 0 ||
        requestedWidth <= 0 ||
        maxDecodedPixels <= 0
    ) return 1

    var sampleSize = 1
    while (sampleSize <= Int.MAX_VALUE / 2) {
        val nextSampleSize = sampleSize * 2
        val nextWidth = sampledDimension(sourceWidth, nextSampleSize)
        val currentPixels = sampledPixelCount(sourceWidth, sourceHeight, sampleSize)
        if (nextWidth < requestedWidth && currentPixels <= maxDecodedPixels) break
        sampleSize = nextSampleSize
    }
    return sampleSize
}

private fun sampledDimension(sourceDimension: Int, sampleSize: Int): Long =
    (sourceDimension.toLong() + sampleSize - 1L) / sampleSize

private fun sampledPixelCount(sourceWidth: Int, sourceHeight: Int, sampleSize: Int): Long =
    sampledDimension(sourceWidth, sampleSize) * sampledDimension(sourceHeight, sampleSize)

internal data class ImageBitmapCacheKey(
    val photoId: String,
    val scrambleId: String,
    val filename: String,
    val url: String,
    val queryParams: String,
    val requestedWidth: Int
)

internal fun imageBitmapCacheKey(
    image: JmImage,
    requestedWidth: Int
): ImageBitmapCacheKey = ImageBitmapCacheKey(
    photoId = image.photoId(),
    scrambleId = image.scrambleId(),
    filename = image.filename(),
    url = image.url(),
    queryParams = image.queryParams(),
    requestedWidth = requestedWidth.coerceAtLeast(1)
)

object JmRepository {
    @Volatile
    private var clientFuture: CompletableFuture<JmApiClient>? = null
    private val imageFetchPermits = Semaphore(3)
    // A decoded ARGB_8888 image is bounded to roughly 1/16 of the app heap.
    private val maxDecodedImagePixels =
        (Runtime.getRuntime().maxMemory() / 64L).coerceAtLeast(1L)

    private val bitmapCache = object : LruCache<ImageBitmapCacheKey, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
    ) {
        override fun sizeOf(key: ImageBitmapCacheKey, value: Bitmap): Int = value.byteCount / 1024
    }
    private val bitmapRequests = InFlightRequestCache<ImageBitmapCacheKey, Bitmap>(
        cacheGet = bitmapCache::get,
        cachePut = bitmapCache::put
    )

    suspend fun search(query: String, page: Int): ComicSearchPage = withContext(Dispatchers.IO) {
        val client = client()
        val result = client.search(
            SearchQuery.Builder().text(query).page(page.coerceAtLeast(1)).build()
        )
        ComicSearchPage(
            items = result.content().map { item ->
                ComicSummary(
                    id = item.id(),
                    title = item.title(),
                    authors = item.authors().orEmpty(),
                    tags = item.tags().orEmpty(),
                    coverUrl = client.getAlbumCoverUrl(item.id(), "_3x4")
                )
            },
            page = result.currentPage(),
            totalPages = result.totalPages()
        )
    }

    suspend fun latest(page: Int): ComicSearchPage = withContext(Dispatchers.IO) {
        val client = client()
        val result = client.getLatest(page.coerceAtLeast(1))
        ComicSearchPage(
            items = result.content().map { item ->
                ComicSummary(
                    id = item.id(),
                    title = item.title(),
                    authors = item.authors().orEmpty(),
                    tags = item.tags().orEmpty(),
                    coverUrl = client.getAlbumCoverUrl(item.id(), "_3x4")
                )
            },
            page = result.currentPage(),
            totalPages = result.totalPages()
        )
    }

    suspend fun album(albumId: String): ComicDetail = withContext(Dispatchers.IO) {
        val client = client()
        val album = client.getAlbum(albumId)
        ComicDetail(
            id = album.id(),
            title = album.title(),
            description = album.description().orEmpty(),
            authors = album.authors().orEmpty(),
            tags = album.tags().orEmpty(),
            coverUrl = client.getAlbumCoverUrl(album.id(), ""),
            chapters = album.photoMetas().orEmpty()
                .map { ChapterSummary(it.id(), it.title(), it.sortOrder()) }
                .sortedBy(ChapterSummary::sortOrder)
        )
    }

    suspend fun chapterImages(chapterId: String): List<JmImage> = withContext(Dispatchers.IO) {
        client().getPhoto(chapterId).images().orEmpty()
    }

    suspend fun imageBitmap(image: JmImage, requestedWidth: Int): Bitmap =
        withContext(Dispatchers.IO) {
            val targetWidth = requestedWidth.coerceAtLeast(1)
            val key = imageBitmapCacheKey(image, targetWidth)

            bitmapRequests.getOrLoad(key) {
                val imageClient = client()
                val bytes = imageFetchPermits.withPermit {
                    imageClient.fetchImageBytes(image)
                }
                withImageDecodeLimit {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    BitmapFactory.decodeByteArray(
                        bytes,
                        0,
                        bytes.size,
                        BitmapFactory.Options().apply {
                            inSampleSize = imageSampleSize(
                                sourceWidth = bounds.outWidth,
                                sourceHeight = bounds.outHeight,
                                requestedWidth = targetWidth,
                                maxDecodedPixels = maxDecodedImagePixels
                            )
                        }
                    ) ?: error("Image decoding failed")
                }
            }
        }

    private fun client(): AbstractJmClient {
        val future = clientFuture ?: synchronized(this) {
            clientFuture ?: JmComic.newApiClientAsync(
                JmConfiguration.Builder()
                    .timeout(Duration.ofSeconds(15))
                    .imageTimeout(Duration.ofSeconds(45))
                    .retryTimes(1)
                    .downloadThreadPoolSize(3)
                    .cacheSize(8 * 1024 * 1024)
                    .domainProbeTimeoutMs(2_500)
                    .build()
            ).also { clientFuture = it }
        }

        return try {
            future.get(45, TimeUnit.SECONDS)
        } catch (error: Exception) {
            synchronized(this) {
                if (clientFuture === future) clientFuture = null
            }
            throw error
        }
    }
}

internal suspend fun comicFeedPage(
    query: String,
    page: Int,
    search: suspend (String, Int) -> ComicSearchPage,
    latest: suspend (Int) -> ComicSearchPage
): ComicSearchPage = if (query.isBlank()) {
    latest(page)
} else {
    search(query.trim(), page)
}
