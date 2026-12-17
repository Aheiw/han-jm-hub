package app.dualdeck.hanjm.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicRouteLoadingTest {
    @Test
    fun onlyShowsLoadingOnTheRouteThatOwnsTheRequest() {
        assertTrue(isLoadingOnRoute("search", "search"))
        assertFalse(isLoadingOnRoute("detail", "search"))
        assertFalse(isLoadingOnRoute(null, "search"))
    }
}
