package app.dualdeck.hanjm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HanimeKeyframesTest {
    @Test
    fun parsesAndFormatsMinuteAndHourPositions() {
        assertEquals(83_000L, parseHanimeKeyframeTime("1:23"))
        assertEquals(3_723_000L, parseHanimeKeyframeTime("1:02:03"))
        assertEquals("1:23", formatHanimeKeyframeTime(83_999L))
        assertEquals("1:02:03", formatHanimeKeyframeTime(3_723_000L))
    }

    @Test
    fun rejectsMalformedAndOutOfRangeTimes() {
        assertNull(parseHanimeKeyframeTime("1:60"))
        assertNull(parseHanimeKeyframeTime("1:2:03"))
        assertNull(parseHanimeKeyframeTime("abc"))
        assertNull(parseHanimeKeyframeTime("10"))
        assertNull(parseHanimeKeyframeTime("9223372036854775807:00:00"))
    }
}
