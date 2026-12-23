package app.dualdeck.hanjm.ui

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ReaderAutoPlayIntegrationTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var preferences: SharedPreferences
    private var originalInterval: Float? = null
    private var originalShowAtEnd: Boolean? = null

    @Before
    fun prepareReaderPreferences() {
        preferences = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("reader_settings", 0)
        originalInterval = preferences.all["auto_interval_seconds"] as? Float
        originalShowAtEnd = preferences.all["auto_show_controls_at_end"] as? Boolean
        preferences.edit()
            .putFloat("auto_interval_seconds", 10f)
            .putBoolean("auto_show_controls_at_end", true)
            .commit()
        compose.mainClock.autoAdvance = false
    }

    @After
    fun restoreReaderPreferences() {
        preferences.edit().apply {
            originalInterval?.let { putFloat("auto_interval_seconds", it) }
                ?: remove("auto_interval_seconds")
            originalShowAtEnd?.let { putBoolean("auto_show_controls_at_end", it) }
                ?: remove("auto_show_controls_at_end")
        }.commit()
    }

    @Test
    fun automaticPagingRunsForwardAndBackwardAndStopsAtTheBoundaries() {
        val fixture = ReaderAutoFixture(paged = true, initialPageCount = 3)
        show(fixture)
        compose.runOnIdle { fixture.auto.updateInterval(0.1f) }
        compose.onNodeWithContentDescription("开始自动阅读").assertIsDisplayed().performClick()
        advanceUntil { fixture.pager.settledPage == 2 && !fixture.auto.playing }
        compose.runOnIdle {
            assertEquals(2, fixture.pager.currentPage)
            fixture.auto.updateInterval(-0.1f)
        }
        compose.onNodeWithContentDescription("开始自动阅读").assertIsDisplayed().performClick()
        advanceUntil { fixture.pager.settledPage == 0 && !fixture.auto.playing }
        compose.runOnIdle { assertEquals(0, fixture.pager.currentPage) }
    }

    @Test
    fun verticalAutoReadingScrollsContinuouslyAndCanReverseToTheStart() {
        val fixture = ReaderAutoFixture(paged = false, initialPageCount = 4)
        show(fixture)
        compose.runOnIdle { fixture.auto.updateInterval(2f) }
        compose.onNodeWithContentDescription("开始自动阅读").performClick()
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue(fixture.list.firstVisibleItemIndex > 0 ||
                fixture.list.firstVisibleItemScrollOffset > 0)
            assertTrue(fixture.auto.playing)
            fixture.auto.updateInterval(-0.2f)
        }
        advanceUntil {
            fixture.list.firstVisibleItemIndex == 0 &&
                fixture.list.firstVisibleItemScrollOffset == 0 && !fixture.auto.playing
        }
    }

    @Test
    fun touchPausesUntilReleaseAndStopOrLeavingEndsAutomaticReading() {
        val fixture = ReaderAutoFixture(paged = true, initialPageCount = 6)
        show(fixture)
        compose.runOnIdle { fixture.auto.updateInterval(1f) }
        compose.onNodeWithContentDescription("开始自动阅读").performClick()
        compose.mainClock.advanceTimeBy(700)
        compose.waitForIdle()
        compose.onNodeWithTag("auto-reader").performTouchInput {
            down(center)
            moveBy(Offset(-8f, 0f))
        }
        val heldPage = compose.runOnIdle {
            assertTrue(fixture.auto.interacting)
            assertTrue(fixture.auto.playing)
            fixture.pager.currentPage
        }
        compose.mainClock.advanceTimeBy(1_600)
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue(fixture.auto.interacting)
            assertEquals(heldPage, fixture.pager.currentPage)
        }
        compose.onNodeWithTag("auto-reader").performTouchInput { up() }
        compose.waitForIdle()
        compose.runOnIdle {
            assertFalse(fixture.auto.interacting)
            assertTrue(fixture.auto.playing)
        }
        compose.mainClock.advanceTimeBy(200)
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(heldPage, fixture.pager.currentPage) }
        advanceUntil { fixture.pager.settledPage != heldPage }
        compose.runOnIdle { fixture.auto.updateInterval(10f) }
        advanceUntil { !fixture.pager.isScrollInProgress }
        compose.onNodeWithContentDescription("停止自动阅读").performClick()
        val stoppedPage = compose.runOnIdle { fixture.pager.currentPage }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.runOnIdle {
            assertFalse(fixture.auto.playing)
            assertEquals(stoppedPage, fixture.pager.currentPage)
        }
        compose.onNodeWithContentDescription("开始自动阅读").performClick()
        val previousState = compose.runOnIdle {
            assertTrue(fixture.auto.playing)
            fixture.auto.also { fixture.showing.value = false }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(previousState.playing) }
    }

    @Test
    fun controlsAppearAfterTheLastPageSettlesButNotOnAnUnmovedSinglePage() {
        val fixture = ReaderAutoFixture(
            paged = true, initialPageCount = 1, initiallyVisibleControls = false
        )
        show(fixture)
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        compose.runOnIdle {
            assertFalse(fixture.controlsVisible.value)
            fixture.pageCount.intValue = 3
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.runOnIdle { fixture.goToPage(2) }
        advanceUntil { fixture.pager.settledPage == 2 && !fixture.pager.isScrollInProgress }
        advanceUntil { fixture.controlsVisible.value }
        compose.onNodeWithContentDescription("开始自动阅读").assertExists()
        compose.runOnIdle { fixture.controlsVisible.value = false }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(fixture.controlsVisible.value) }
    }

    private fun show(fixture: ReaderAutoFixture) {
        compose.setContent {
            MaterialTheme {
                if (fixture.showing.value) fixture.Content()
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    private fun advanceUntil(timeoutMillis: Long = 8_000, condition: () -> Boolean) {
        var elapsed = 0L
        while (!compose.runOnIdle(condition) && elapsed < timeoutMillis) {
            compose.mainClock.advanceTimeBy(100)
            compose.waitForIdle()
            elapsed += 100
        }
        compose.runOnIdle { assertTrue("Condition not reached after $elapsed ms", condition()) }
        // A state change in the last frame still needs a frame to update the controls.
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }
}

private class ReaderAutoFixture(
    private val paged: Boolean,
    initialPageCount: Int,
    initiallyVisibleControls: Boolean = true
) {
    val pageCount = mutableIntStateOf(initialPageCount)
    val controlsVisible = mutableStateOf(initiallyVisibleControls)
    val showing = mutableStateOf(true)
    lateinit var auto: ReaderAutoPlayState
    lateinit var pager: PagerState
    lateinit var list: LazyListState
    lateinit var goToPage: (Int) -> Unit

    @Composable
    fun Content() {
        pager = rememberPagerState { pageCount.intValue }
        list = rememberLazyListState()
        auto = rememberReaderAutoPlay("fixture", paged, pageCount.intValue, pager, list)
        val scope = rememberCoroutineScope()
        goToPage = { page ->
            scope.launch {
                if (paged) pager.animateScrollToPage(page) else list.animateScrollToItem(page)
            }
        }
        ReaderEndControlsEffect(
            chapterKey = "fixture",
            paged = paged,
            pageCount = pageCount.intValue,
            pager = pager,
            list = list,
            enabled = auto.showControlsAtEnd,
            controlsVisible = controlsVisible.value,
            onShowControls = { controlsVisible.value = true }
        )
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier.fillMaxWidth().height(300.dp)
                    .readerAutoInteraction(auto).testTag("auto-reader")
            ) {
                if (paged) {
                    HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                        FixturePage(page, Modifier.fillMaxSize())
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize(), state = list) {
                        items(pageCount.intValue) { page ->
                            FixturePage(page, Modifier.fillMaxWidth().height(500.dp))
                        }
                    }
                }
            }
            if (controlsVisible.value) {
                ReaderPageNavigation(
                    pageIndex = if (paged) pager.currentPage else list.firstVisibleItemIndex,
                    pageCount = pageCount.intValue,
                    onJumpToPage = goToPage,
                    autoPlay = auto
                )
            }
        }
    }

    @Composable
    private fun FixturePage(page: Int, modifier: Modifier) {
        Box(
            modifier.background(if (page % 2 == 0) Color.Cyan else Color.Green),
            contentAlignment = Alignment.Center
        ) { Text("第 ${page + 1} 页") }
    }
}
