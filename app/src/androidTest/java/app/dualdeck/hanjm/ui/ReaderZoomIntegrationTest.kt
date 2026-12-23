package app.dualdeck.hanjm.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReaderZoomIntegrationTest {
    @get:Rule val rule = createComposeRule()

    @Test fun doubleTapPinchResetAndSingleTapStaySeparate() {
        val page = mutableIntStateOf(0)
        var taps = 0
        var tappedPosition = Offset.Zero
        rule.setContent {
            ReaderZoom(Modifier.testTag("page"), resetKey = page.intValue, onTap = { at, _ ->
                taps++
                tappedPosition = at
            }) { imageModifier ->
                Canvas(imageModifier.size(280.dp)) { drawRect(Color.Cyan) }
            }
        }
        fun expectZoom(percent: Int) = rule.onNodeWithTag("page").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "缩放 $percent%")
        )
        expectZoom(100)
        rule.onNodeWithTag("page").performTouchInput { doubleClick(Offset(30f, 30f)) }
        expectZoom(250)
        rule.runOnIdle { assertEquals(0, taps) }
        rule.onNodeWithTag("page").performTouchInput { click(Offset(5f, 5f)) }
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(1, taps)
            assertTrue(tappedPosition.x > 5f && tappedPosition.y > 5f)
        }
        rule.onNodeWithTag("page").performTouchInput { doubleClick() }
        expectZoom(100)
        rule.onNodeWithTag("page").performTouchInput {
            pinch(
                start0 = center + Offset(-30f, 0f),
                end0 = center + Offset(-100f, 0f),
                start1 = center + Offset(30f, 0f),
                end1 = center + Offset(100f, 0f)
            )
        }
        rule.onNodeWithTag("page").assert(SemanticsMatcher("page has zoomed") {
            it.config[SemanticsProperties.StateDescription] != "缩放 100%"
        })
        rule.runOnIdle { page.intValue++ }
        expectZoom(100)
    }

    @Test fun anUnzoomedPageDoesNotBlockNormalVerticalReading() {
        var firstVisible = 0
        rule.setContent {
            val list = rememberLazyListState()
            firstVisible = list.firstVisibleItemIndex
            LazyColumn(Modifier.size(280.dp).testTag("reader"), state = list) {
                items(8) { page ->
                    ReaderZoom(onTap = { _, _ -> }) { imageModifier ->
                        Canvas(imageModifier.size(280.dp).testTag("image-$page")) {
                            drawRect(Color.Green)
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("reader").performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.runOnIdle { assertTrue(firstVisible > 0) }
    }
}
