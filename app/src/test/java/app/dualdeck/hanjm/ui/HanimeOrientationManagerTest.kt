package app.dualdeck.hanjm.ui

import android.view.OrientationEventListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HanimeOrientationManagerTest {
    @Test
    fun sensorAnglesMapToUpstreamDeviceOrientations() {
        assertEquals(HanimeDeviceOrientation.PORTRAIT, hanimeDeviceOrientationFor(0, true))
        assertEquals(HanimeDeviceOrientation.REVERSED_LANDSCAPE, hanimeDeviceOrientationFor(90, true))
        assertEquals(HanimeDeviceOrientation.REVERSED_PORTRAIT, hanimeDeviceOrientationFor(180, true))
        assertEquals(HanimeDeviceOrientation.LANDSCAPE, hanimeDeviceOrientationFor(270, true))
        assertEquals(HanimeDeviceOrientation.PORTRAIT, hanimeDeviceOrientationFor(359, true))
    }

    @Test
    fun sensorThresholdsKeepTheirExistingBoundaryAssignments() {
        val expected = mapOf(
            59 to HanimeDeviceOrientation.PORTRAIT,
            60 to HanimeDeviceOrientation.REVERSED_LANDSCAPE,
            140 to HanimeDeviceOrientation.REVERSED_LANDSCAPE,
            141 to HanimeDeviceOrientation.REVERSED_PORTRAIT,
            220 to HanimeDeviceOrientation.REVERSED_PORTRAIT,
            221 to HanimeDeviceOrientation.LANDSCAPE,
            300 to HanimeDeviceOrientation.LANDSCAPE,
            301 to HanimeDeviceOrientation.PORTRAIT
        )
        expected.forEach { (angle, direction) ->
            assertEquals("angle=$angle", direction, hanimeDeviceOrientationFor(angle, true))
        }
    }

    @Test
    fun unknownSensorReadingNeverRequestsAnOrientationChange() {
        assertNull(hanimeDeviceOrientationFor(OrientationEventListener.ORIENTATION_UNKNOWN, true))
        assertNull(hanimeDeviceOrientationFor(OrientationEventListener.ORIENTATION_UNKNOWN, false))
    }

    @Test
    fun disablingSystemAutoRotateSuppressesEveryValidSensorAngle() {
        for (angle in 0..359) {
            assertNull("angle=$angle", hanimeDeviceOrientationFor(angle, false))
        }
    }

    @Test
    fun portraitAndLandscapeFlagsIncludeBothDirections() {
        HanimeDeviceOrientation.entries.forEach { direction ->
            when (direction) {
                HanimeDeviceOrientation.PORTRAIT, HanimeDeviceOrientation.REVERSED_PORTRAIT -> {
                    assertTrue(direction.isPortrait)
                    assertFalse(direction.isLandscape)
                }
                HanimeDeviceOrientation.LANDSCAPE, HanimeDeviceOrientation.REVERSED_LANDSCAPE -> {
                    assertFalse(direction.isPortrait)
                    assertTrue(direction.isLandscape)
                }
            }
        }
    }
}
