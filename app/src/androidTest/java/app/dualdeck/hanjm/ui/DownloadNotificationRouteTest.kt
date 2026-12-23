package app.dualdeck.hanjm.ui

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class DownloadNotificationRouteTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun notificationIntentOpensNativeDownloadsOnColdStartAndExistingActivity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("dual_deck_preferences", 0)
        val previousAcknowledgement = preferences.all["adult_acknowledged"] as? Boolean
        check(preferences.edit().putBoolean("adult_acknowledged", true).commit())

        // Match TransferService's content intent without posting or clicking a notification.
        val launch = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        try {
            ActivityScenario.launch<MainActivity>(launch).use { scenario ->
                assertDownloadsVisible()
                lateinit var originalActivity: MainActivity
                scenario.onActivity { activity ->
                    originalActivity = activity
                    assertEquals(context.packageName, activity.componentName.packageName)
                    assertEquals(MainActivity.DOWNLOADS, activity.intent.action)
                    assertFalse(activity.openDownloads)
                }

                compose.onNodeWithContentDescription("返回").performClick()
                compose.onNodeWithText("继续观看与阅读").assertIsDisplayed()
                compose.onNodeWithContentDescription("导入 PDF").assertDoesNotExist()

                // TransferService's PendingIntent delivers this action through onNewIntent
                // when MainActivity already exists.
                scenario.onActivity { activity -> activity.handleIncomingIntent(launch) }

                assertDownloadsVisible()
                scenario.onActivity { activity ->
                    assertEquals(originalActivity, activity)
                    assertEquals(context.packageName, activity.componentName.packageName)
                    assertFalse(activity.openDownloads)
                }
            }
        } finally {
            check(preferences.edit().apply {
                if (previousAcknowledgement == null) remove("adult_acknowledged")
                else putBoolean("adult_acknowledged", previousAcknowledgement)
            }.commit())
        }
    }

    private fun assertDownloadsVisible() {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("下载与离线")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("下载与离线").assertIsDisplayed()
        compose.onNodeWithContentDescription("导入 PDF").assertIsDisplayed()
    }
}
