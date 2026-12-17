package app.dualdeck.hanjm.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageSampleSizeTest {
    @Test
    fun selectsLargestSampleThatKeepsDecodedWidthAtOrAboveTarget() {
        assertEquals(1, imageSampleSize(1800, 1080))
        assertEquals(2, imageSampleSize(2160, 1080))
        assertEquals(4, imageSampleSize(4320, 1080))
        assertEquals(8, imageSampleSize(9000, 1080))
    }

    @Test
    fun usesFullResolutionForInvalidBoundsOrTarget() {
        assertEquals(1, imageSampleSize(0, 1080))
        assertEquals(1, imageSampleSize(4320, 0))
        assertEquals(1, imageSampleSize(800, 1080))
    }
}
