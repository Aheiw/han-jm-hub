package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MixedFeedSearchFieldTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun clearActionEmptiesQueryAndSearchSubmitsCurrentValue() {
        val query = mutableStateOf("moon")
        val submittedQueries = mutableListOf<String>()
        var clearClicks = 0

        composeRule.setContent {
            MaterialTheme {
                MixedFeedSearchField(
                    query = query.value,
                    onQueryChange = { query.value = it },
                    onSubmit = { submittedQueries += query.value },
                    onClear = {
                        query.value = ""
                        clearClicks++
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        composeRule.onNodeWithContentDescription("搜索").performClick()
        composeRule.runOnIdle {
            assertEquals(listOf("moon"), submittedQueries)
        }

        composeRule.onNodeWithContentDescription("清除搜索").performClick()
        composeRule.runOnIdle {
            assertEquals("", query.value)
            assertEquals(1, clearClicks)
        }
        composeRule.onNodeWithContentDescription("清除搜索").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("搜索").performClick()
        composeRule.runOnIdle {
            assertEquals(listOf("moon", ""), submittedQueries)
        }
    }
}
