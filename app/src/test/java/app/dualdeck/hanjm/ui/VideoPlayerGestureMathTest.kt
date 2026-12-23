package app.dualdeck.hanjm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoPlayerGestureMathTest {
    @Test
    fun seekDragClampsToDurationAndRejectsUnknownDuration() {
        assertEquals(50_000L, videoSeekTarget(30_000L, 300f, 120_000L, 600f))
        assertEquals(120_000L, videoSeekTarget(110_000L, 600f, 120_000L, 600f))
        assertNull(videoSeekTarget(0L, 300f, 0L, 600f))
        assertNull(videoSeekTarget(0L, Float.NaN, 120_000L, 600f))
        assertEquals(30_000L, videoSeekTarget(30_000L, 0f, 120_000L, 600f))
    }

    @Test
    fun verticalGesturesClampVolumeAndBrightness() {
        assertEquals(10, videoVolumeTarget(5, 10, -100f, 300f))
        assertEquals(0, videoVolumeTarget(5, 10, 100f, 300f))
        assertEquals(1f, videoBrightnessTarget(0.5f, -100f, 300f)!!, 0.0001f)
        assertEquals(0.01f, videoBrightnessTarget(0.5f, 100f, 300f)!!, 0.0001f)
        assertNull(videoBrightnessTarget(0.5f, 10f, Float.NaN))
        assertNull(videoVolumeTarget(5, 10, 10f, 0f))
    }

    @Test
    fun resumePositionRestartsAtEndButPreservesUnknownDuration() {
        assertEquals(15_000L, videoResumePosition(15_000L, 100_000L))
        assertEquals(0L, videoResumePosition(98_000L, 100_000L))
        assertEquals(0L, videoResumePosition(500L, 500L))
        assertEquals(15_000L, videoResumePosition(15_000L, 0L))
        assertEquals(0L, videoResumePosition(-1L, 100_000L))
    }

    @Test
    fun aspectRatioUsesPixelRatioAndRejectsInvalidVideoDimensions() {
        assertEquals(16f / 9f, playerVideoAspectRatio(1920, 1080)!!, 0.0001f)
        assertEquals(9f / 16f, playerVideoAspectRatio(720, 1280)!!, 0.0001f)
        assertEquals(4f / 3f, playerVideoAspectRatio(640, 480, 1f)!!, 0.0001f)
        assertEquals(2f, playerVideoAspectRatio(640, 480, 1.5f)!!, 0.0001f)
        assertNull(playerVideoAspectRatio(0, 1080))
        assertNull(playerVideoAspectRatio(1920, 0))
        assertNull(playerVideoAspectRatio(1920, 1080, 0f))
    }
}
