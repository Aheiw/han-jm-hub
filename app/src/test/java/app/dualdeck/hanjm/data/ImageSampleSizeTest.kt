package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageSampleSizeTest {
    @Test
    fun selectsLargestSampleThatKeepsDecodedWidthAtOrAboveTarget() {
        assertEquals(1, imageSampleSize(1800, 3000, 1080, Long.MAX_VALUE))
        assertEquals(2, imageSampleSize(2160, 3000, 1080, Long.MAX_VALUE))
        assertEquals(4, imageSampleSize(4320, 3000, 1080, Long.MAX_VALUE))
        assertEquals(8, imageSampleSize(9000, 3000, 1080, Long.MAX_VALUE))
    }

    @Test
    fun usesFullResolutionForInvalidBoundsOrTarget() {
        assertEquals(1, imageSampleSize(0, 3000, 1080, Long.MAX_VALUE))
        assertEquals(1, imageSampleSize(4320, 0, 1080, Long.MAX_VALUE))
        assertEquals(1, imageSampleSize(800, 1200, 0, Long.MAX_VALUE))
        assertEquals(1, imageSampleSize(800, 1200, 1080, 0))
        assertEquals(1, imageSampleSize(800, 1200, 1080, Long.MAX_VALUE))
    }

    @Test
    fun enforcesPixelBudgetForTallNarrowImages() {
        val maxDecodedPixels = 1_000_000L
        val sampleSize = imageSampleSize(
            sourceWidth = 800,
            sourceHeight = 40_000,
            requestedWidth = 1080,
            maxDecodedPixels = maxDecodedPixels
        )

        assertEquals(8, sampleSize)
        assertTrue(sampledPixelCount(800, 40_000, sampleSize) <= maxDecodedPixels)
    }

    @Test
    fun keepsTypicalPortraitPagesAtTargetWidthWhenUnderBudget() {
        assertEquals(
            2,
            imageSampleSize(
                sourceWidth = 2160,
                sourceHeight = 3000,
                requestedWidth = 1080,
                maxDecodedPixels = 2_000_000
            )
        )
    }

    private fun sampledPixelCount(width: Int, height: Int, sampleSize: Int): Long {
        val sample = sampleSize.toLong()
        val sampledWidth = (width + sample - 1) / sample
        val sampledHeight = (height + sample - 1) / sample
        return sampledWidth * sampledHeight
    }
}
