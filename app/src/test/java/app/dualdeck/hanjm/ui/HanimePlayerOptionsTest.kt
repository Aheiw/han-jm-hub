package app.dualdeck.hanjm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HanimePlayerOptionsTest {
    @Test
    fun mapsDefaultsAndKeepsCertificateVerificationEnabled() {
        val options = hanimeMpvOptionValues(HanimeMpvSettings())

        assertEquals("gpu", options["vo"])
        assertEquals("fast", options["profile"])
        assertEquals("auto", options["hwdec"])
        assertEquals("yes", options["tls-verify"])
        assertEquals("60", options["cache-secs"])
        assertFalse(options.containsKey("http-proxy"))
    }

    @Test
    fun customValuesCannotDisableTlsVerification() {
        val settings = HanimeMpvSettings(
            gpuNextRenderer = true,
            customParameters = "deband,no;# ignored; tls-verify,no; cache-secs,30"
        )
        val options = hanimeMpvOptionValues(settings)

        assertEquals("gpu-next", options["vo"])
        assertEquals("no", options["deband"])
        assertEquals("30", options["cache-secs"])
        assertEquals("yes", options["tls-verify"])
        assertEquals(mapOf("deband" to "no", "tls-verify" to "no", "cache-secs" to "30"),
            parseHanimeMpvCustomParameters(settings.customParameters))
    }

    @Test
    fun upstreamSlideSensitivityScaleIsPreserved() {
        assertEquals(1, hanimeRealSlideSensitivity(1))
        assertEquals(5, hanimeRealSlideSensitivity(5))
        assertEquals(7, hanimeRealSlideSensitivity(6))
        assertEquals(10, hanimeRealSlideSensitivity(7))
        assertEquals(20, hanimeRealSlideSensitivity(8))
        assertEquals(40, hanimeRealSlideSensitivity(9))
        assertTrue(HANIME_PLAYBACK_SPEEDS.contains(1f))
    }
}
