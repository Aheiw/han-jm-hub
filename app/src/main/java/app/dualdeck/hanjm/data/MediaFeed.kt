package app.dualdeck.hanjm.data

import kotlin.random.Random

internal enum class FeedMediaFilter {
    ALL,
    VIDEO,
    COMIC
}

internal const val UNCLASSIFIED_MEDIA_TAG = "未分类"

internal data class FeedPageState<T>(
    val items: List<T> = emptyList(),
    val nextPage: Int = 1,
    val totalPages: Int? = null,
    val isLoading: Boolean = false,
    val error: String? = null
) {
    val hasMore: Boolean
        get() = totalPages?.let { nextPage <= it } ?: true

    val canLoadMoreAutomatically: Boolean
        get() = hasMore && !isLoading && error == null

    fun startLoading(retry: Boolean = false): FeedPageState<T> =
        if (!isLoading && hasMore && (error == null || retry)) {
            copy(isLoading = true, error = null)
        } else {
            this
        }

    fun completePage(
        page: Int,
        pageItems: List<T>,
        pageCount: Int,
        key: (T) -> String
    ): FeedPageState<T> {
        if (page != nextPage) return this
        val merged = (items + pageItems).distinctBy(key)
        return copy(
            items = merged,
            nextPage = page + 1,
            totalPages = if (merged.size == items.size) page else pageCount.coerceAtLeast(page),
            isLoading = false,
            error = null
        )
    }

    fun fail(message: String): FeedPageState<T> =
        copy(isLoading = false, error = message)
}

internal sealed interface MixedFeedItem {
    val key: String
    val title: String
    val coverUrl: String
    val tags: List<String>

    data class Video(val item: HanimeVideoItem) : MixedFeedItem {
        override val key: String = "video:${item.videoCode}"
        override val title: String = item.title
        override val coverUrl: String = item.coverUrl
        override val tags: List<String> = mediaTags(item.tags + listOfNotNull(item.artist))
    }

    data class Comic(val item: ComicSummary) : MixedFeedItem {
        override val key: String = "comic:${item.id}"
        override val title: String = item.title
        override val coverUrl: String = item.coverUrl
        override val tags: List<String> = mediaTags(item.tags)
    }
}

internal fun mixMediaFeed(
    videos: List<HanimeVideoItem>,
    comics: List<ComicSummary>,
    seed: Int? = null,
    moreVideos: Boolean = false,
    moreComics: Boolean = false
): List<MixedFeedItem> {
    val left = videos.distinctBy { it.videoCode }
    val right = comics.distinctBy { it.id }
    val random = seed?.let(::Random)
    // Randomize each pair independently. A pair boundary can never make a run of three.
    return buildList {
        // Hold surplus cards until the smaller source pages in. Release them on failure or exhaustion.
        val pairsOnly = (left.isNotEmpty() && left.size < right.size && moreVideos) ||
            (right.isNotEmpty() && right.size < left.size && moreComics)
        repeat(if (pairsOnly) minOf(left.size, right.size) else maxOf(left.size, right.size)) { index ->
            val video = left.getOrNull(index)?.let(MixedFeedItem::Video)
            val comic = right.getOrNull(index)?.let(MixedFeedItem::Comic)
            if (random?.nextBoolean() == true) {
                comic?.let(::add)
                video?.let(::add)
            } else {
                video?.let(::add)
                comic?.let(::add)
            }
        }
    }
}

internal fun filterMediaFeed(
    items: List<MixedFeedItem>,
    mediaFilter: FeedMediaFilter,
    tag: String?
): List<MixedFeedItem> = filterMediaFeed(
    items = items,
    mediaFilter = mediaFilter,
    videoTag = tag,
    comicTag = tag
)

internal fun filterMediaFeed(
    items: List<MixedFeedItem>,
    mediaFilter: FeedMediaFilter,
    videoTag: String?,
    comicTag: String?
): List<MixedFeedItem> = items.filter { item ->
    val matchesType = when (mediaFilter) {
        FeedMediaFilter.ALL -> true
        FeedMediaFilter.VIDEO -> item is MixedFeedItem.Video
        FeedMediaFilter.COMIC -> item is MixedFeedItem.Comic
    }
    val selectedTag = when (item) {
        is MixedFeedItem.Video -> videoTag
        is MixedFeedItem.Comic -> comicTag
    }?.trim()?.takeIf(String::isNotEmpty)
    matchesType && (selectedTag == null || selectedTag in item.tags)
}

internal fun mediaFeedTags(items: List<MixedFeedItem>): List<String> =
    items.asSequence()
        .flatMap { it.tags.asSequence() }
        .filter(String::isNotEmpty)
        .distinct()
        .sorted()
        .toList()

private fun mediaTags(value: String?): List<String> =
    mediaTags(listOf(value))

private fun mediaTags(values: Iterable<String?>): List<String> =
    values.asSequence()
        .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
        .distinct()
        .toList()
        .ifEmpty { listOf(UNCLASSIFIED_MEDIA_TAG) }
