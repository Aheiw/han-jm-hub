package app.dualdeck.hanjm.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidJsonCompatibilityTest {
    @Test
    fun savedAuthorAndTagsMetadataRoundTripsAndOldRecordsRemainReadable() {
        val saved = LocalChapter(
            id = "1001",
            title = "Series · Chapter 1",
            total = 12,
            state = Transfer.COMPLETE,
            albumId = "album-7",
            albumTitle = "Series",
            chapterTitle = "Chapter 1",
            sortOrder = 1,
            authors = listOf("Author"),
            tags = listOf("Action")
        )

        assertEquals(saved, LocalChapter.decode(saved.encode()))

        val oldRecord = """{"id":"1002","title":"Old","total":1,"count":1,"state":"COMPLETE"}"""
        assertTrue(LocalChapter.decode(oldRecord).authors.isEmpty())
        assertTrue(LocalChapter.decode(oldRecord).tags.isEmpty())
    }

    @Test
    fun discussionDisplayIdsStaySeparateFromReportTargets() {
        val labels = """<div class="comment-index-text"><a>Demo</a><span>Today</span></div>
            <div class="comment-index-text">Message</div>"""
        val topLevel = VideoDiscussion.page(
            JSONObject().put(
                "comments",
                """<div class="comment-item-block" data-comment-id="31">$labels
                    <span class="report-btn" data-reportable-id="target-top"
                        data-reportable-type="video_comment"></span></div>"""
            ).toString(),
            0
        ).posts.single()

        assertEquals("31", topLevel.id)
        assertEquals("target-top", topLevel.reportableId)
        assertEquals("video_comment", topLevel.reportableType)

        val reply = VideoDiscussion.replies(
            JSONObject().put(
                "replies",
                """<div id="reply-start-31"><div>$labels
                    <span class="report-btn" data-reportable-id="target-reply"
                        data-reportable-type="video_comment"></span></div><form></form></div>"""
            ).toString()
        ).single()

        assertEquals("0", reply.id)
        assertEquals("target-reply", reply.reportableId)
        assertEquals("video_comment", reply.reportableType)
    }
}
