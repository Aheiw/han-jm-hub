package app.dualdeck.hanjm.ui

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicRouteLoadingTest {
    @Test
    fun onlyShowsLoadingOnTheRouteThatOwnsTheRequest() {
        assertTrue(isLoadingOnRoute("search", "search"))
        assertFalse(isLoadingOnRoute("detail", "search"))
        assertFalse(isLoadingOnRoute(null, "search"))
    }

    @Test
    fun routeErrorsAreVisibleOnlyOnTheirOwningRoute() {
        val routes = listOf("search", "detail", "reader")

        routes.forEach { ownerRoute ->
            val error = ComicRouteError(ownerRoute, "$ownerRoute failed")

            routes.forEach { currentRoute ->
                if (currentRoute == ownerRoute) {
                    assertEquals(error.message, errorMessageOnRoute(error, currentRoute))
                } else {
                    assertNull(errorMessageOnRoute(error, currentRoute))
                }
            }
        }
    }

    @Test
    fun routeWithoutAnErrorShowsNoRetryMessage() {
        assertNull(errorMessageOnRoute(null, "search"))
    }

    @Test
    fun doesNotReturnAStaleSuccessAfterCancellation() = runBlocking {
        var result: String? = null
        val request = launch(start = CoroutineStart.UNDISPATCHED) {
            result = requestOrNull(
                request = {
                    currentCoroutineContext().cancel()
                    "stale"
                },
                onFailure = {}
            )
        }

        request.join()

        assertNull(result)
    }

    @Test
    fun doesNotReportAStaleFailureAfterCancellation() = runBlocking {
        var failureReported = false
        val request = launch(start = CoroutineStart.UNDISPATCHED) {
            requestOrNull(
                request = {
                    currentCoroutineContext().cancel()
                    error("stale failure")
                },
                onFailure = { failureReported = true }
            )
        }

        request.join()

        assertFalse(failureReported)
    }
}
