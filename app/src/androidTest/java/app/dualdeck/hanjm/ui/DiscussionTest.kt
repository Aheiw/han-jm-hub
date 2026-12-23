package app.dualdeck.hanjm.ui

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.dualdeck.hanjm.data.DiscussionPage
import app.dualdeck.hanjm.data.DiscussionPost
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DiscussionTest {
    @get:Rule val rule = createComposeRule()

    @Test fun replyIsNotRetriedWhenResultIsUncertain() {
        val posts = mutableListOf<Pair<String?, String>>()
        rule.setContent {
            DiscussionSheet(close = {}, load = {
                DiscussionPage(listOf(DiscussionPost("51", "Demo", "", "Body")), null)
            }, publish = { parent, text ->
                posts.add(parent to text)
                if (parent != null) error("timeout")
            })
        }
        rule.onNodeWithText("回复").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("first")
        rule.onNodeWithText("发布").performClick()
        rule.onNodeWithText("刷新评论").performClick()
        rule.onNodeWithText("写评论").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("second")
        rule.onNodeWithText("发布").performClick()
        rule.runOnIdle { assertEquals(listOf("51" to "first", null to "second"), posts) }
    }
}
