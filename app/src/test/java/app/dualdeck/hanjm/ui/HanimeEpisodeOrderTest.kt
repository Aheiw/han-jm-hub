package app.dualdeck.hanjm.ui

import app.dualdeck.hanjm.data.HanimeVideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HanimeEpisodeOrderTest {
    private val episodes = listOf(
        HanimeVideoItem("one", "第一集", ""),
        HanimeVideoItem("two", "第二集", "")
    )

    @Test
    fun returnsTheFollowingEpisodeAndStopsAtSeriesEnd() {
        assertEquals(episodes[1], nextHanimeEpisode(episodes, "one"))
        assertNull(nextHanimeEpisode(episodes, "two"))
        assertNull(nextHanimeEpisode(episodes, "missing"))
    }
}
