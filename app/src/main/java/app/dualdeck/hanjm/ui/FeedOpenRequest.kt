package app.dualdeck.hanjm.ui

import app.dualdeck.hanjm.data.ComicSummary

internal sealed interface FeedOpenRequest {
    val requestId: Long

    data class Video(
        override val requestId: Long,
        val videoCode: String,
        val title: String,
        val fromFeed: Boolean = true
    ) : FeedOpenRequest

    data class Comic(
        override val requestId: Long,
        val item: ComicSummary
    ) : FeedOpenRequest
}
