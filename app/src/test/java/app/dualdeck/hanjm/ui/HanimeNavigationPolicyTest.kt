package app.dualdeck.hanjm.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HanimeNavigationPolicyTest {
    @Test
    fun allowsSecureHanimeHosts() {
        assertTrue(isAllowedHanimeNavigation("https://hanime1.me/"))
        assertTrue(isAllowedHanimeNavigation("https://www.hanime1.me/watch"))
    }

    @Test
    fun rejectsInsecureOrUntrustedNavigation() {
        assertFalse(isAllowedHanimeNavigation("http://hanime1.me/"))
        assertFalse(isAllowedHanimeNavigation("https://hanime1.me.attacker.invalid/"))
        assertFalse(isAllowedHanimeNavigation("https://video.hanime1.me/"))
        assertFalse(isAllowedHanimeNavigation("https://attacker.invalid/"))
        assertFalse(isAllowedHanimeNavigation("javascript:alert(1)"))
        assertFalse(isAllowedHanimeNavigation("https://user@hanime1.me/"))
        assertFalse(isAllowedHanimeNavigation("not a url"))
    }

    @Test
    fun resumeUrlRestoresOnlyAllowedHanimePages() {
        val watchedPage = "https://www.hanime1.me/watch?v=123"

        assertEquals(watchedPage, hanimeResumeUrl(watchedPage))
        assertEquals(HANIME_HOME_URL, hanimeResumeUrl("https://attacker.invalid/"))
        assertEquals(HANIME_HOME_URL, hanimeResumeUrl(null))
    }
}
