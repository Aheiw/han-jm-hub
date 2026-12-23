package app.dualdeck.hanjm.ui

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.UiAutomation
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.database.DatabaseProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.dualdeck.hanjm.MainActivity
import app.dualdeck.hanjm.data.LocalChapter
import app.dualdeck.hanjm.data.OfflineLibrary
import app.dualdeck.hanjm.data.TransferService
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

class TransferNotificationSystemEntryTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun terminalComicTasksPostCompletionAndFailureSummaries() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val manager = context.getSystemService(NotificationManager::class.java)
        check(context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED)
        check(manager.areNotificationsEnabled())
        check(manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE) {
            "The downloads notification channel is disabled"
        }
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            "Run the system-entry test on the unlocked dedicated test emulator"
        }
        check(!TransferService.running && manager.activeNotifications.none {
            it.id in setOf(NOTIFICATION_ID, COMPLETED_ID, FAILED_ID) ||
                it.tag == TransferService.TASK_TAG
        }) { "Existing transfer notifications must not be replaced by fixture work" }

        val runId = UUID.randomUUID().toString().replace("-", "")
        val fixtureContext = FixtureContext(context, runId)
        val databaseName = "transfer-summary-$runId.db"
        val timestamp = System.currentTimeMillis()
        val successId = "97$timestamp"
        val failureId = "98$timestamp"
        val successTitle = "完成通知测试"
        val failureTitle = "失败通知测试"
        val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val pageBytes = ByteArrayOutputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            output.toByteArray()
        }.also { bitmap.recycle() }
        val library = OfflineLibrary(
            fixtureContext,
            videoCacheDirectory = File(fixtureContext.cacheDir, "videos"),
            databaseProvider = FixtureDatabase(context, databaseName),
            pages = { id ->
                if (id == failureId) listOf(suspend { error("notification failure fixture") })
                else listOf(suspend { pageBytes })
            }
        )
        val channelExisted = manager.getNotificationChannel(CHANNEL) != null
        val preferences = context.getSharedPreferences("dual_deck_preferences", 0)
        val previousAcknowledgement = preferences.all["adult_acknowledged"] as? Boolean
        var scenario: ActivityScenario<MainActivity>? = null
        check(preferences.edit().putBoolean("adult_acknowledged", true).commit())
        try {
            // Keep the fixture foreground-start eligible without fetching site content.
            scenario = ActivityScenario.launch<MainActivity>(
                Intent(context, MainActivity::class.java).setAction(MainActivity.DOWNLOADS)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
            assertDownloadsVisible()
            check(!TransferService.running) { "A real application transfer became active" }
            instrumentation.runOnMainSync {
                library.enqueue(LocalChapter(successId, successTitle))
                library.enqueue(LocalChapter(failureId, failureTitle))
            }
            waitFor("The completed comic did not produce a summary notification") {
                manager.activeNotifications.any { notification ->
                    notification.id == COMPLETED_ID &&
                        notification.notification.extras.getCharSequence(Notification.EXTRA_TITLE)
                            ?.toString() == "下载完成"
                }
            }
            waitFor("The failed comic did not produce a summary notification") {
                manager.activeNotifications.any { notification ->
                    notification.id == FAILED_ID &&
                        notification.notification.extras.getCharSequence(Notification.EXTRA_TITLE)
                            ?.toString() == "下载失败"
                }
            }
            val completed = manager.activeNotifications.single {
                it.id == COMPLETED_ID
            }.notification
            val failed = manager.activeNotifications.single {
                it.id == FAILED_ID
            }.notification
            assertEquals("1 项", completed.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
            assertEquals("1 项", failed.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
            assertEquals(listOf(successTitle),
                completed.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() })
            assertEquals(listOf(failureTitle),
                failed.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() })
            listOf(completed, failed).forEach { summary ->
                compose.onNodeWithContentDescription("返回").performClick()
                compose.onNodeWithText("继续观看与阅读").assertIsDisplayed()
                checkNotNull(summary.contentIntent).send()
                assertDownloadsVisible()
            }
        } finally {
            instrumentation.runOnMainSync { library.pauseAll() }
            try {
                waitFor("The summary fixture transfer service did not stop") {
                    !TransferService.running
                }
            } finally {
                context.stopService(Intent(context, TransferService::class.java))
                instrumentation.runOnMainSync { library.releaseForTests() }
                scenario?.close()
                manager.cancel(NOTIFICATION_ID)
                manager.cancel(COMPLETED_ID)
                manager.cancel(FAILED_ID)
                if (!channelExisted) manager.deleteNotificationChannel(CHANNEL)
                fixtureContext.clean()
                context.deleteDatabase(databaseName)
                check(preferences.edit().apply {
                    if (previousAcknowledgement == null) remove("adult_acknowledged")
                    else putBoolean("adult_acknowledged", previousAcknowledgement)
                }.commit())
            }
        }
    }

    @Test
    fun postedTransferNotificationOpensNativeDownloadsAndReturnsToTheApp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val notificationPermission = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
        check(notificationPermission == PackageManager.PERMISSION_GRANTED) {
            "Grant POST_NOTIFICATIONS before this focused test; restore it outside the test process afterward"
        }
        check(notificationManager.areNotificationsEnabled()) { "App notifications must be enabled for this test" }
        check(notificationManager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE) {
            "The downloads notification channel is disabled"
        }
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            "Run the system-entry test on the unlocked dedicated test emulator"
        }
        check(!TransferService.running && notificationManager.activeNotifications.none { it.id == NOTIFICATION_ID }) {
            "An existing transfer is using the notification; do not replace unrelated work"
        }

        val preferences = context.getSharedPreferences("dual_deck_preferences", 0)
        val previousAcknowledgement = preferences.all["adult_acknowledged"] as? Boolean
        val channelExisted = notificationManager.getNotificationChannel(CHANNEL) != null
        val runId = UUID.randomUUID().toString().replace("-", "")
        val fixtureContext = FixtureContext(context, runId)
        val databaseName = "transfer-notification-$runId.db"
        val library = OfflineLibrary(
            fixtureContext,
            videoCacheDirectory = File(fixtureContext.cacheDir, "videos"),
            databaseProvider = FixtureDatabase(context, databaseName),
            pages = { listOf(suspend { awaitCancellation() }) }
        )
        var scenario: ActivityScenario<MainActivity>? = null
        val chapter = LocalChapter("98${System.currentTimeMillis()}", "Notification fixture")
        check(preferences.edit().putBoolean("adult_acknowledged", true).commit())
        try {
            // Start on a local-only route so the entry test does not fetch either site's content.
            val activityScenario = ActivityScenario.launch<MainActivity>(
                Intent(context, MainActivity::class.java).setAction(MainActivity.DOWNLOADS)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
            scenario = activityScenario
            assertDownloadsVisible()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("继续观看与阅读").assertIsDisplayed()
            lateinit var originalActivity: MainActivity
            activityScenario.onActivity { originalActivity = it }
            check(!TransferService.running) { "A real application transfer became active" }

            instrumentation.runOnMainSync {
                library.enqueue(chapter)
            }
            waitFor(
                message = "TransferService did not post its foreground notification",
                diagnostic = {
                    val active = notificationManager.activeNotifications.joinToString {
                        "id=${it.id},tag=${it.tag},ongoing=${it.isOngoing}"
                    }
                    "running=${TransferService.running}; activeNotifications=[$active]"
                }
            ) {
                TransferService.running && notificationManager.activeNotifications.any {
                    it.id == NOTIFICATION_ID && it.notification.contentIntent != null
                }
            }
            val taskKey = "c${chapter.id}"
            waitFor("The per-task notification actions were not posted") {
                taskNotification(notificationManager, taskKey)?.actions?.map {
                    it.title.toString()
                } == listOf("暂停", "取消")
            }
            taskAction(notificationManager, taskKey, "暂停").send()
            waitFor("The notification pause action did not pause the comic task") {
                library.chapters.value.firstOrNull { it.id == chapter.id }?.state ==
                    app.dualdeck.hanjm.data.Transfer.PAUSED
            }
            waitFor("The paused notification did not offer continue") {
                taskNotification(notificationManager, taskKey)?.actions?.map {
                    it.title.toString()
                } == listOf("继续", "取消")
            }
            taskAction(notificationManager, taskKey, "继续").send()
            waitFor("The notification continue action did not resume the comic task") {
                library.chapters.value.firstOrNull { it.id == chapter.id }?.state ==
                    app.dualdeck.hanjm.data.Transfer.ACTIVE
            }
            taskAction(notificationManager, taskKey, "取消").send()
            waitFor("The notification cancel action did not remove the comic task") {
                library.chapters.value.none { it.id == chapter.id } &&
                    notificationManager.activeNotifications.none {
                        it.tag == TransferService.TASK_TAG && it.id == taskKey.hashCode()
                    }
            }
            instrumentation.runOnMainSync { library.enqueue(chapter) }
            waitFor("The replacement task did not restore the foreground notification") {
                TransferService.running && notificationManager.activeNotifications.any {
                    it.id == NOTIFICATION_ID && it.notification.contentIntent != null
                }
            }
            automation.shell("cmd statusbar expand-notifications")
            waitFor(
                message = "The actual transfer notification was not visible in SystemUI",
                diagnostic = {
                    val active = notificationManager.activeNotifications.joinToString {
                        "id=${it.id},title=${it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)}"
                    }
                    "activeNotifications=[$active]; window=${automation.activeWindowSummary()}"
                }
            ) { automation.hasTransferNotification() }
            captureEvidence(automation, context, "transfer-notification-shade.png")
            assertTrue("The system notification could not be clicked", automation.clickTransferNotification())

            assertDownloadsVisible()
            activityScenario.onActivity {
                assertEquals(originalActivity, it)
                assertEquals(context.packageName, it.componentName.packageName)
                assertFalse(it.openDownloads)
            }
            captureEvidence(automation, context, "transfer-notification-downloads.png")
            compose.onNodeWithContentDescription("返回").performClick()
            compose.onNodeWithText("继续观看与阅读").assertIsDisplayed()
            compose.onNodeWithContentDescription("导入 PDF").assertDoesNotExist()
        } finally {
            automation.shell("cmd statusbar collapse")
            instrumentation.runOnMainSync { library.pauseAll() }
            try {
                waitFor("The fixture transfer service did not stop after cancellation") {
                    !TransferService.running
                }
            } finally {
                context.stopService(Intent(context, TransferService::class.java))
                instrumentation.runOnMainSync { library.releaseForTests() }
                scenario?.close()
                notificationManager.cancel(NOTIFICATION_ID)
                if (!channelExisted) notificationManager.deleteNotificationChannel(CHANNEL)
                fixtureContext.clean()
                context.deleteDatabase(databaseName)
                check(preferences.edit().apply {
                    if (previousAcknowledgement == null) remove("adult_acknowledged")
                    else putBoolean("adult_acknowledged", previousAcknowledgement)
                }.commit())
                assertEquals(
                    "The test must not change notification permission; restore outer grants after instrumentation exits",
                    notificationPermission,
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                )
            }
        }
    }

    private fun assertDownloadsVisible() {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText("下载与离线")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("下载与离线").assertIsDisplayed()
        compose.onNodeWithContentDescription("导入 PDF").assertIsDisplayed()
    }

    private fun waitFor(
        message: String,
        diagnostic: () -> String = { "" },
        condition: () -> Boolean
    ) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        val detail = diagnostic()
        throw AssertionError(if (detail.isBlank()) message else "$message ($detail)")
    }

    private fun taskNotification(manager: NotificationManager, key: String): Notification? =
        manager.activeNotifications.firstOrNull {
            it.tag == TransferService.TASK_TAG && it.id == key.hashCode()
        }?.notification

    private fun taskAction(manager: NotificationManager, key: String, title: String) =
        checkNotNull(taskNotification(manager, key)?.actions?.firstOrNull {
            it.title?.toString() == title
        }?.actionIntent) { "Notification action '$title' was not present for $key" }

    private fun UiAutomation.shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(executeShellCommand(command)).use { it.readBytes() }
    }

    private fun UiAutomation.hasTransferNotification() = visitTransferNotification { true }

    private fun UiAutomation.activeWindowSummary(): String {
        val root = rootInActiveWindow ?: return "none"
        val entries = mutableListOf<String>()
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 12) return
            val text = node.text?.toString().orEmpty()
            val description = node.contentDescription?.toString().orEmpty()
            if (text.isNotBlank() || description.isNotBlank()) {
                entries += "${node.packageName}:$text/$description"
            }
            repeat(node.childCount) { index ->
                val child = node.getChild(index) ?: return@repeat
                try {
                    visit(child, depth + 1)
                } finally {
                    child.recycle()
                }
            }
        }
        return try {
            visit(root, 0)
            entries.take(80).joinToString(" | ").ifBlank { root.packageName.toString() }
        } finally {
            root.recycle()
        }
    }

    private fun UiAutomation.clickTransferNotification() = visitTransferNotification { node ->
        var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
        try {
            while (current != null) {
                val candidate = current
                if (candidate.isClickable && candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return@visitTransferNotification true
                }
                current = candidate.parent
                candidate.recycle()
            }
            false
        } finally {
            current?.recycle()
        }
    }

    private fun UiAutomation.visitTransferNotification(visit: (AccessibilityNodeInfo) -> Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        fun visitTree(node: AccessibilityNodeInfo, depth: Int): Boolean {
            if (depth > 16) return false
            if (node.packageName?.toString() == "com.android.systemui" &&
                (node.text?.toString() == "Hanjm 下载" ||
                    node.contentDescription?.toString() == "Hanjm 下载") &&
                visit(node)
            ) return true
            repeat(node.childCount) { index ->
                val child = node.getChild(index) ?: return@repeat
                try {
                    if (visitTree(child, depth + 1)) return true
                } finally {
                    child.recycle()
                }
            }
            return false
        }
        return try {
            visitTree(root, 0)
        } finally {
            root.recycle()
        }
    }

    private fun captureEvidence(automation: UiAutomation, context: Context, name: String) {
        val screenshot = checkNotNull(automation.takeScreenshot()) { "System-entry screenshot was unavailable" }
        try {
            val directory = File(context.cacheDir, "system-entry-evidence")
            check(directory.isDirectory || directory.mkdirs())
            File(directory, name).outputStream().use {
                check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            screenshot.recycle()
        }
    }

    private class FixtureContext(base: Context, runId: String) : ContextWrapper(base) {
        private val prefix = "transfer_notification_$runId"
        private val root = File(base.cacheDir, prefix)
        private val preferenceNames = mutableSetOf<String>()
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
        override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences {
            val isolatedName = "${prefix}_$name"
            preferenceNames += isolatedName
            return baseContext.getSharedPreferences(isolatedName, mode)
        }
        fun clean() {
            preferenceNames.forEach { baseContext.deleteSharedPreferences(it) }
            root.deleteRecursively()
        }
    }

    private class FixtureDatabase(context: Context, name: String) :
        SQLiteOpenHelper(context, name, null, 1), DatabaseProvider {
        override fun onCreate(db: SQLiteDatabase) = Unit
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private companion object {
        const val CHANNEL = "downloads"
        const val NOTIFICATION_ID = 37
        const val COMPLETED_ID = 38
        const val FAILED_ID = 39
    }
}
