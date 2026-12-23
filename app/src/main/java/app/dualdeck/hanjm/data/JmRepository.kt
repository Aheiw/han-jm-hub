package app.dualdeck.hanjm.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import app.dualdeck.hanjm.BuildConfig
import io.github.jukomu.jmcomic.api.model.JmImage
import io.github.jukomu.jmcomic.api.model.SearchQuery
import io.github.jukomu.jmcomic.api.model.ForumQuery
import io.github.jukomu.jmcomic.api.enums.Category
import io.github.jukomu.jmcomic.api.enums.OrderBy
import io.github.jukomu.jmcomic.api.enums.SearchMainTag
import io.github.jukomu.jmcomic.api.enums.TimeOption
import io.github.jukomu.jmcomic.core.JmComic
import io.github.jukomu.jmcomic.api.model.JmAlbumMeta
import io.github.jukomu.jmcomic.core.client.impl.JmApiClient
import io.github.jukomu.jmcomic.core.config.JmConfiguration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

data class ComicSummary(
    val id: String,
    val title: String,
    val authors: List<String>,
    val tags: List<String>,
    val coverUrl: String,
    val categories: List<String> = emptyList()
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

internal data class ComicFilters(
    val field: SearchMainTag = SearchMainTag.SITE_SEARCH,
    val category: Category = Category.ALL,
    val order: OrderBy = OrderBy.LATEST,
    val time: TimeOption = TimeOption.ALL
) : java.io.Serializable {
    fun request(text: String, page: Int): SearchQuery = SearchQuery.Builder()
        .text(text.trim()).page(page.coerceAtLeast(1)).time(time).orderBy(order)
        .mainTag(if (text.isBlank()) SearchMainTag.SITE_SEARCH else field)
        .category(if (text.isBlank()) category else Category.ALL).build()
}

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

internal data class ImagePageCacheKey(
    val photoId: String,
    val scrambleId: String,
    val filename: String,
    val url: String,
    val queryParams: String,
    val sortOrder: Int
) {
    fun storageKey(): String = listOf(photoId, scrambleId, filename, url, queryParams, sortOrder.toString())
        .joinToString("") { "${it.length}:$it" }
}

private data class ReaderBitmapRequestKey(val image: ImageBitmapCacheKey, val generation: Long)

internal fun imageBitmapCacheKey(
    image: JmImage,
    requestedWidth: Int
): ImageBitmapCacheKey = ImageBitmapCacheKey(
    photoId = image.photoId(),
    scrambleId = image.scrambleId(),
    filename = image.filename(),
    url = image.url(),
    queryParams = image.queryParams().orEmpty(),
    requestedWidth = requestedWidth.coerceAtLeast(1)
)

internal fun imagePageCacheKey(image: JmImage): ImagePageCacheKey = ImagePageCacheKey(
    photoId = image.photoId(),
    scrambleId = image.scrambleId(),
    filename = image.filename(),
    url = image.url(),
    queryParams = image.queryParams().orEmpty(),
    sortOrder = image.sortOrder()
)

object JmRepository {
    internal suspend fun hotTags(): List<String> = withContext(Dispatchers.IO) {
        if (BuildConfig.DEBUG) RepositoryDebugFixtures.comicHotTags?.let { return@withContext it() }
        client().getHotTags()
    }
    @Volatile
    private var clientFuture: CompletableFuture<JmApiClient>? = null
    private val pageRequests = PriorityRequestScheduler<ImagePageCacheKey, ByteArray>()
    // A decoded ARGB_8888 image is bounded to roughly 1/16 of the app heap.
    private val maxDecodedImagePixels =
        (Runtime.getRuntime().maxMemory() / 64L).coerceAtLeast(1L)

    private val bitmapCache = object : LruCache<ReaderBitmapRequestKey, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
    ) {
        override fun sizeOf(key: ReaderBitmapRequestKey, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val bitmapRequests = InFlightRequestCache<ReaderBitmapRequestKey, Bitmap>(
        cacheGet = bitmapCache::get,
        cachePut = bitmapCache::put
    )
    @Volatile
    private var readerPageCache: BoundedPageByteCache? = null
    @Volatile
    private var readerChapterCache: ReaderChapterImageCache? = null
    private val readerPageCacheLock = Any()

    internal suspend fun search(query: String, page: Int, filters: ComicFilters = ComicFilters()): ComicSearchPage = withContext(Dispatchers.IO) {
        if (BuildConfig.DEBUG) RepositoryDebugFixtures.comicSearch?.let {
            return@withContext it(query, page, filters)
        }
        val client = client()
        val request = filters.request(query, page)
        val result = when {
            query.isNotBlank() -> client.search(request)
            filters == ComicFilters() -> client.getLatest(request.page)
            else -> client.getCategories(request)
        }
        ComicSearchPage(
            items = result.content().map { it.summary(client) },
            page = result.currentPage(),
            totalPages = result.totalPages()
        )
    }

    suspend fun album(albumId: String): ComicDetail = withContext(Dispatchers.IO) {
        if (BuildConfig.DEBUG) RepositoryDebugFixtures.comicAlbum?.let { return@withContext it(albumId) }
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

    internal suspend fun comments(album: String, page: Int) = withContext(Dispatchers.IO) {
        client().getComments(ForumQuery.album(album).page(page).build())
    }

    suspend fun chapterImages(chapterId: String): List<JmImage> = withContext(Dispatchers.IO) {
        if (BuildConfig.DEBUG) RepositoryDebugFixtures.comicChapterImages?.let {
            return@withContext it(chapterId)
        }
        client().getPhoto(chapterId).images().orEmpty()
    }

    internal suspend fun readerChapterImages(
        context: Context,
        chapterId: String,
        forceRefresh: Boolean = false,
        onCachedImages: suspend (List<JmImage>) -> Unit = {}
    ): List<JmImage> =
        withContext(Dispatchers.IO) {
            readerChapterCache(context).images(chapterId, forceRefresh, onCachedImages) {
                chapterImages(chapterId)
            }
        }

    internal suspend fun pageBytes(image: JmImage) = withContext(Dispatchers.IO) {
        pageRequests.getOrLoad(
            imagePageCacheKey(image),
            PageRequestPriority.DOWNLOAD
        ) {
            fetchPageBytes(image)
        }
    }

    suspend fun imageBitmap(
        context: Context,
        image: JmImage,
        requestedWidth: Int,
        chapterId: String? = null,
        pageIndex: Int? = null
    ): Bitmap =
        withContext(Dispatchers.IO) {
            val targetWidth = requestedWidth.coerceAtLeast(1)
            val cache = readerPageCache(context)
            val generation = cache.generation()
            val key = ReaderBitmapRequestKey(imageBitmapCacheKey(image, targetWidth), generation)

            bitmapRequests.getOrLoad(key) {
                val bytes = readerPageBytes(context, image, chapterId, pageIndex)
                fun decode(data: ByteArray): Bitmap? {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
                    return BitmapFactory.decodeByteArray(
                        data,
                        0,
                        data.size,
                        BitmapFactory.Options().apply {
                            inSampleSize = imageSampleSize(
                                sourceWidth = bounds.outWidth,
                                sourceHeight = bounds.outHeight,
                                requestedWidth = targetWidth,
                                maxDecodedPixels = maxDecodedImagePixels
                            )
                        }
                    )
                }
                withImageDecodeLimit { decode(bytes) } ?: run {
                    cache.removeIfUnchanged(imagePageCacheKey(image).storageKey(), bytes, generation)
                    val refreshedBytes = readerPageBytes(context, image, chapterId, pageIndex)
                    withImageDecodeLimit { decode(refreshedBytes) } ?: error("Image decoding failed")
                }
            }
        }

    internal suspend fun prefetchReaderPage(
        context: Context,
        image: JmImage,
        chapterId: String? = null,
        pageIndex: Int? = null
    ) {
        try {
            readerPageBytes(
                context = context,
                image = image,
                chapterId = chapterId,
                pageIndex = pageIndex,
                priority = PageRequestPriority.PREFETCH
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A speculative page must not interrupt the page currently being read.
        }
    }

    internal suspend fun readerPageCacheStats(context: Context): PageByteCacheStats =
        withContext(Dispatchers.IO) {
            val pages = readerPageCache(context).stats()
            val chapters = readerChapterCache(context).stats()
            PageByteCacheStats(pages.usedBytes + chapters.usedBytes, pages.maxBytes + chapters.maxBytes)
        }

    internal suspend fun clearReaderPageCache(context: Context) = withContext(Dispatchers.IO) {
        readerPageCache(context).clear()
        readerChapterCache(context).clear()
        bitmapCache.evictAll()
    }

    private suspend fun readerPageBytes(
        context: Context,
        image: JmImage,
        chapterId: String? = null,
        pageIndex: Int? = null,
        priority: PageRequestPriority = PageRequestPriority.VISIBLE
    ): ByteArray =
        withContext(Dispatchers.IO) {
            val cache = readerPageCache(context)
            val key = imagePageCacheKey(image)
            val generation = cache.generation()
            val storageKey = key.storageKey()
            fun cachedBytes(): ByteArray? {
                val bytes = cache.get(storageKey) ?: return null
                return bytes.takeIf(::isDecodableReaderPage).also {
                    if (it == null) cache.removeIfUnchanged(storageKey, bytes, generation)
                }
            }
            val downloadedPage = chapterId?.let {
                OfflineLibrary.readCompletedChapterPage(
                    context = context,
                    chapterId = it,
                    pageIndex = pageIndex ?: image.sortOrder().minus(1).coerceAtLeast(0)
                )?.takeIf(::isDecodableReaderPage)
            }
            cachedBytes() ?: downloadedPage ?: pageRequests.getOrLoad(key, priority) {
                cachedBytes() ?: OfflineLibrary.readCompletedChapterPage(
                    context = context,
                    chapterId = chapterId.orEmpty(),
                    pageIndex = pageIndex ?: image.sortOrder().minus(1).coerceAtLeast(0)
                )?.takeIf(::isDecodableReaderPage) ?: fetchPageBytes(image).also {
                    check(isDecodableReaderPage(it)) { "Invalid image response" }
                }
            }.also { bytes ->
                check(isDecodableReaderPage(bytes)) { "Invalid image response" }
                if (cachedBytes() == null && downloadedPage == null) {
                    cache.put(storageKey, bytes, generation)
                }
            }
        }

    private suspend fun fetchPageBytes(image: JmImage): ByteArray =
        withContext(Dispatchers.IO) { client().fetchImageBytes(image) }

    private fun isDecodableReaderPage(bytes: ByteArray): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    private fun readerPageCache(context: Context): BoundedPageByteCache {
        readerPageCache?.let { return it }
        return synchronized(readerPageCacheLock) {
            readerPageCache ?: BoundedPageByteCache(
                File(context.applicationContext.cacheDir, "jm-reader-pages")
            ).also { readerPageCache = it }
        }
    }

    private fun readerChapterCache(context: Context): ReaderChapterImageCache {
        readerChapterCache?.let { return it }
        return synchronized(readerPageCacheLock) {
            readerChapterCache ?: ReaderChapterImageCache(
                BoundedPageByteCache(
                    File(context.applicationContext.cacheDir, "jm-reader-chapters"),
                    ReaderChapterManifest.MAX_BYTES
                )
            ).also { readerChapterCache = it }
        }
    }

    private fun client(): JmApiClient {
        val future = clientFuture ?: synchronized(this) {
            clientFuture ?: createClient().also { clientFuture = it }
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

    internal fun createClient(account: Boolean = false): CompletableFuture<JmApiClient> =
        JmComic.newApiClientAsync(
            JmConfiguration.Builder()
                .timeout(Duration.ofSeconds(15))
                .imageTimeout(Duration.ofSeconds(45))
                .retryTimes(if (account) 0 else 1)
                .downloadThreadPoolSize(3)
                .cacheSize(if (account) 0 else 8 * 1024 * 1024)
                .domainProbeTimeoutMs(2_500)
                .build()
        )
}

internal fun JmAlbumMeta.summary(client: JmApiClient) = ComicSummary(
    id(), title(), authors().orEmpty(), tags().orEmpty(), client.getAlbumCoverUrl(id(), "_3x4"),
    listOfNotNull(category()?.id(), category()?.title(), subCategory()?.id(), subCategory()?.title())
)
