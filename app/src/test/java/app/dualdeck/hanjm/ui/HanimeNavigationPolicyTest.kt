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

    @Test
    fun externalBrowserActionOnlyAcceptsSecureExternalUrls() {
        assertTrue(isSafeExternalBrowserUrl("https://example.org/watch"))
        assertFalse(isSafeExternalBrowserUrl("http://example.org/watch"))
        assertFalse(isSafeExternalBrowserUrl("https://hanime1.me/watch"))
        assertFalse(isSafeExternalBrowserUrl("https://www.hanime1.me/watch"))
        assertFalse(isSafeExternalBrowserUrl("https://user@example.org/watch"))
        assertFalse(isSafeExternalBrowserUrl("javascript:alert(1)"))
        assertFalse(isSafeExternalBrowserUrl("not a url"))
    }

    @Test
    fun rendererRecoveryRestoresOnlyTrustedHanimeUrls() {
        val lastKnownPage = "https://www.hanime1.me/watch?v=123"

        assertEquals(
            "https://hanime1.me/watch?v=456",
            hanimeRendererRecoveryUrl("https://hanime1.me/watch?v=456", lastKnownPage)
        )
        assertEquals(
            lastKnownPage,
            hanimeRendererRecoveryUrl("https://attacker.invalid/", lastKnownPage)
        )
        assertEquals(
            HANIME_HOME_URL,
            hanimeRendererRecoveryUrl(null, null)
        )
    }

    @Test
    fun siteDataClearReloadsHomeOnlyWhenTheWebViewHasNotChanged() {
        val currentUrl = "https://hanime1.me/watch?v=123"

        assertTrue(
            shouldReloadHanimeHomeAfterDataClear(
                isCurrentWebView = true,
                navigationVersionAtClear = 4L,
                currentNavigationVersion = 4L,
                urlAtClear = currentUrl,
                currentUrl = currentUrl
            )
        )
        assertFalse(
            shouldReloadHanimeHomeAfterDataClear(
                isCurrentWebView = true,
                navigationVersionAtClear = 4L,
                currentNavigationVersion = 5L,
                urlAtClear = currentUrl,
                currentUrl = currentUrl
            )
        )
        assertFalse(
            shouldReloadHanimeHomeAfterDataClear(
                isCurrentWebView = true,
                navigationVersionAtClear = 4L,
                currentNavigationVersion = 4L,
                urlAtClear = currentUrl,
                currentUrl = "https://hanime1.me/watch?v=456"
            )
        )
        assertFalse(
            shouldReloadHanimeHomeAfterDataClear(
                isCurrentWebView = false,
                navigationVersionAtClear = 4L,
                currentNavigationVersion = 4L,
                urlAtClear = currentUrl,
                currentUrl = currentUrl
            )
        )
    }

    @Test
    fun webViewResumesOnlyWhenVideoTabIsVisibleAndActivityIsForegrounded() {
        assertTrue(shouldResumeHanimeWebView(isVideoTabVisible = true, isActivityResumed = true))
        assertFalse(shouldResumeHanimeWebView(isVideoTabVisible = false, isActivityResumed = true))
        assertFalse(shouldResumeHanimeWebView(isVideoTabVisible = true, isActivityResumed = false))
        assertFalse(shouldResumeHanimeWebView(isVideoTabVisible = false, isActivityResumed = false))
    }

    @Test
    fun webViewDestroyGateAllowsOnlyOneDestroyCall() {
        val gate = OneShotGate()

        assertTrue(gate.claim())
        assertFalse(gate.claim())
    }
}
