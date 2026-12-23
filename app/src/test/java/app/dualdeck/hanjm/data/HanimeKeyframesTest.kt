package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Test

class HanimeKeyframesTest {
    @Test
    fun normalizesOrderDuplicatesNegativePositionsAndPromptLength() {
        val result = normalizeHanimeKeyframes(
            listOf(
                HanimeKeyframe(20, "later"),
                HanimeKeyframe(-1, "invalid"),
                HanimeKeyframe(10, "first"),
                HanimeKeyframe(10, "duplicate"),
                HanimeKeyframe(30, "x".repeat(MAX_HANIME_KEYFRAME_PROMPT_LENGTH + 5))
            )
        )

        assertEquals(listOf(10L, 20L, 30L), result.map(HanimeKeyframe::positionMs))
        assertEquals("first", result.first().prompt)
        assertEquals(MAX_HANIME_KEYFRAME_PROMPT_LENGTH, result.last().prompt.length)
    }

    @Test
    fun editingReplacesOldPositionAndKeepsPositionsUnique() {
        val current = listOf(
            HanimeKeyframe(10, "old"),
            HanimeKeyframe(20, "target"),
            HanimeKeyframe(30, "keep")
        )

        val result = upsertHanimeKeyframe(
            keyframes = current,
            previousPositionMs = 10,
            replacement = HanimeKeyframe(20, "edited")
        )

        assertEquals(listOf(HanimeKeyframe(20, "edited"), HanimeKeyframe(30, "keep")), result)
    }

    @Test
    fun addAndRemoveAreSortedAndBounded() {
        val added = upsertHanimeKeyframe(
            keyframes = listOf(HanimeKeyframe(500)),
            previousPositionMs = null,
            replacement = HanimeKeyframe(100)
        )

        assertEquals(listOf(100L, 500L), added.map(HanimeKeyframe::positionMs))
        assertEquals(listOf(HanimeKeyframe(500)), removeHanimeKeyframe(added, 100))
    }
}
