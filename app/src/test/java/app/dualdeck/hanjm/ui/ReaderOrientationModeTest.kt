package app.dualdeck.hanjm.ui

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderOrientationModeTest {
    @Test
    fun unknownOrMissingPreferenceDefaultsToAutomatic() {
        assertEquals(ReaderOrientationMode.AUTO, ReaderOrientationMode.fromPreference(null))
        assertEquals(ReaderOrientationMode.AUTO, ReaderOrientationMode.fromPreference("unknown"))
    }

    @Test
    fun mapsSavedModesToAndroidOrientationRequests() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            ReaderOrientationMode.fromPreference("auto").requestedOrientation
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            ReaderOrientationMode.fromPreference("portrait").requestedOrientation
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            ReaderOrientationMode.fromPreference("landscape").requestedOrientation
        )
    }
}
