package app.dualdeck.hanjm.ui

import app.dualdeck.hanjm.data.HanimeKeyframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HanimeKeyframeCountdownTest {
    @Test
    fun countdownUsesFirstUpcomingFrameAndUpstreamRounding() {
        val frames = listOf(
            HanimeKeyframe(10_000L, "opening"),
            HanimeKeyframe(12_000L, "next")
        )

        assertEquals(
            HanimeCountdown("#1", "opening", "5"),
            hanimeKeyframeCountdown(5_999L, frames, 5_000)
        )
        assertEquals(
            HanimeCountdown("#1", "opening", "0.3"),
            hanimeKeyframeCountdown(9_750L, frames, 5_000)
        )
    }

    @Test
    fun countdownHidesOutsideWindowAndForNonPositiveReminder() {
        val frame = listOf(HanimeKeyframe(10_000L))

        assertNull(hanimeKeyframeCountdown(4_999L, frame, 5_000))
        assertNull(hanimeKeyframeCountdown(10_001L, frame, 5_000))
        assertNull(hanimeKeyframeCountdown(9_000L, frame, 0))
    }
}
