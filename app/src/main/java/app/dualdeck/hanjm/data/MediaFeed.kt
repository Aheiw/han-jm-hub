package app.dualdeck.hanjm.data

import java.util.Locale

internal enum class FeedMediaFilter {
    ALL,
    VIDEO,
    COMIC
}

internal fun shouldAutoLoadMediaFeed(
    mediaFilter: FeedMediaFilter,
    selectedTag: String?
): Boolean = mediaFilter == FeedMediaFilter.ALL && selectedTag.isNullOrBlank()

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
        return copy(
            items = (items + pageItems).distinctBy(key),
            nextPage = page + 1,
            totalPages = pageCount.coerceAtLeast(page),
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
        override val tags: List<String> = mediaTags(item.artist)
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
    comics: List<ComicSummary>
): List<MixedFeedItem> = buildList {
    repeat(maxOf(videos.size, comics.size)) { index ->
        videos.getOrNull(index)?.let { add(MixedFeedItem.Video(it)) }
        comics.getOrNull(index)?.let { add(MixedFeedItem.Comic(it)) }
    }
}.distinctBy(MixedFeedItem::key)

internal fun filterMediaFeed(
    items: List<MixedFeedItem>,
    mediaFilter: FeedMediaFilter,
    tag: String?
): List<MixedFeedItem> = items.filter { item ->
    val matchesType = when (mediaFilter) {
        FeedMediaFilter.ALL -> true
        FeedMediaFilter.VIDEO -> item is MixedFeedItem.Video
        FeedMediaFilter.COMIC -> item is MixedFeedItem.Comic
    }
    val normalizedTag = tag?.trim()?.takeIf(String::isNotEmpty)?.let(::normalizeMediaTag)
    matchesType && (
        normalizedTag == null ||
            item.tags.any { normalizeMediaTag(it) == normalizedTag }
        )
}

internal fun mediaFeedTags(items: List<MixedFeedItem>): List<String> =
    items.asSequence()
        .flatMap { it.tags.asSequence() }
        .filter(String::isNotEmpty)
        .distinctBy(::normalizeMediaTag)
        .sortedWith(String.CASE_INSENSITIVE_ORDER)
        .toList()

private fun mediaTags(value: String?): List<String> =
    mediaTags(listOf(value))

private fun mediaTags(values: Iterable<String?>): List<String> =
    values.asSequence()
        .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
        .distinctBy(::normalizeMediaTag)
        .toList()
        .ifEmpty { listOf(UNCLASSIFIED_MEDIA_TAG) }

private fun normalizeMediaTag(tag: String): String = tag.lowercase(Locale.ROOT)
