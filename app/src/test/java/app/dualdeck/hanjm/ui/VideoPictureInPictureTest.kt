package app.dualdeck.hanjm.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoPictureInPictureTest {
    @Test
    fun unknownOrInvalidVideoSizeUsesStandardRatio() {
        assertEquals(16f / 9f, pictureInPictureRatio(0, 0), 0.0001f)
        assertEquals(16f / 9f, pictureInPictureRatio(1920, 1080, 0f), 0.0001f)
    }

    @Test
    fun actualVideoRatioIsClampedToAndroidPipBounds() {
        assertEquals(2.39f, pictureInPictureRatio(4000, 100), 0.0001f)
        assertEquals(0.42f, pictureInPictureRatio(100, 4000), 0.0001f)
        assertEquals(2390 to 1000, pictureInPictureRational(4f))
    }

    @Test
    fun rationalKeepsEnoughPrecisionForPortraitAndWidescreen() {
        val portrait = pictureInPictureRational(9f / 16f)
        val wide = pictureInPictureRational(21f / 9f)
        assertEquals(563 to 1000, portrait)
        assertEquals(2333 to 1000, wide)
    }

    @Test
    fun automaticEntryRequiresEnabledPreferenceAndActivePlayback() {
        assertEquals(true, shouldAutoEnterPictureInPicture(enabled = true, isPlaying = true))
        assertEquals(false, shouldAutoEnterPictureInPicture(enabled = false, isPlaying = true))
        assertEquals(false, shouldAutoEnterPictureInPicture(enabled = true, isPlaying = false))
    }
}
