package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.dualdeck.hanjm.data.HanimeSubscribedArtist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HanimeSubscriptionArtistsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun showsThreeRowsOfArtistsAndClickReturnsTheArtistSearchKeyword() {
        val clicked = mutableListOf<String>()
        val artists = (1..7).map { HanimeSubscribedArtist("Artist $it", "") }

        compose.setContent {
            Box(Modifier.width(230.dp)) {
                HanimeSubscriptionArtists(artists, clicked::add)
            }
        }

        compose.onNodeWithText("订阅作者 7").assertIsDisplayed()
        compose.onNodeWithText("滑动查看更多  →").assertIsDisplayed()
        artists.take(3).forEach { artist ->
            compose.onNodeWithText(artist.name).assertIsDisplayed()
        }
        val firstBounds = compose.onNodeWithText("Artist 1").fetchSemanticsNode().boundsInRoot
        val secondBounds = compose.onNodeWithText("Artist 2").fetchSemanticsNode().boundsInRoot
        val thirdBounds = compose.onNodeWithText("Artist 3").fetchSemanticsNode().boundsInRoot
        val fourthBounds = compose.onNodeWithText("Artist 4").fetchSemanticsNode().boundsInRoot
        assertTrue(firstBounds.top < secondBounds.top && secondBounds.top < thirdBounds.top)
        assertTrue(fourthBounds.left > firstBounds.left)
        compose.onNodeWithText("Artist 4").performClick()
        compose.runOnIdle {
            assertEquals(listOf("Artist 4"), clicked)
        }
    }
}
