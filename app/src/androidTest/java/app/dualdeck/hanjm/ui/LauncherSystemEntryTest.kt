package app.dualdeck.hanjm.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.dualdeck.hanjm.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicReference

class LauncherSystemEntryTest {
    @Test
    fun appDrawerIconOpensHanjmAndShowsItsActualLauncherIcon() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val packageName = context.packageName
        check(Build.HARDWARE in setOf("ranchu", "goldfish")) {
            "This test may only operate the dedicated Android emulator launcher"
        }
        check(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            "The dedicated test emulator must be unlocked"
        }
        val launchComponent = requireNotNull(context.packageManager.getLaunchIntentForPackage(packageName)?.component) {
            "Hanjm has no resolvable launcher component"
        }
        assertEquals(ComponentName(packageName, "$packageName.MainActivity"), launchComponent)

        val homeResolution = automation.shellOutput(
            "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"
        ).lineSequence().map(String::trim).lastOrNull { it.contains('/') }
        val homeComponent = ComponentName.unflattenFromString(checkNotNull(homeResolution) {
            "The system did not resolve a HOME activity from shell output"
        })
        checkNotNull(homeComponent) {
            "The system did not resolve a HOME activity from shell output: $homeResolution"
        }
        check(homeComponent.packageName in setOf("com.android.launcher3", "com.google.android.apps.nexuslauncher")) {
            "Unsupported emulator launcher: ${homeComponent.flattenToShortString()}; " +
                "do not guess an app-drawer interaction"
        }

        instrumentation.runOnMainSync {
            Stage.values().filter { it != Stage.DESTROYED }.flatMap {
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(it)
            }.filterIsInstance<MainActivity>().distinct().forEach { it.finishAndRemoveTask() }
        }
        instrumentation.waitForIdleSync()
        val preferences = context.getSharedPreferences("dual_deck_preferences", 0)
        val previousAcknowledgement = preferences.all["adult_acknowledged"] as? Boolean
        // The age gate proves native launch without loading either site's content.
        check(preferences.edit().putBoolean("adult_acknowledged", false).commit())
        val opened = AtomicReference<MainActivity?>()
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) {
                if (activity.componentName == launchComponent && activity is MainActivity) opened.set(activity)
            }
            override fun onActivityStarted(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivityStopped(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
            override fun onActivityResumed(activity: android.app.Activity) {
                if (activity.componentName == launchComponent && activity is MainActivity) opened.set(activity)
            }
        }
        val application = context.applicationContext as Application
        application.registerActivityLifecycleCallbacks(callbacks)
        val serviceInfo = automation.serviceInfo
        val previousAccessibilityFlags = serviceInfo.flags
        try {
            serviceInfo.flags = previousAccessibilityFlags or
                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            automation.serviceInfo = serviceInfo
            ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand("input keyevent KEYCODE_HOME")
            ).use {
                it.readBytes()
            }
            waitFor("The emulator launcher did not become active") {
                val root = automation.rootInActiveWindow ?: return@waitFor false
                try {
                    root.packageName?.toString() == homeComponent.packageName
                } finally {
                    root.recycle()
                }
            }
            capture(automation, context, "launcher-home.png")
            openAppDrawer(automation, context)
            waitFor("The app drawer did not show the exact Hanjm app label") {
                automation.isAppDrawerVisible(homeComponent.packageName) &&
                    automation.hasHanjmApp(homeComponent.packageName)
            }
            capture(automation, context, "launcher-app-drawer.png")
            check(automation.clickHanjmApp(homeComponent.packageName)) {
                "The exact Hanjm app-drawer item was not clickable"
            }
            waitFor("Clicking Hanjm did not resume its launcher activity") {
                opened.get()?.hasWindowFocus() == true
            }
            val activity = requireNotNull(opened.get()) { "No Hanjm activity was resumed" }
            assertEquals(packageName, activity.packageName)
            assertEquals(launchComponent, activity.componentName)
            assertEquals(Intent.ACTION_MAIN, activity.intent.action)
            assertTrue(activity.intent.categories?.contains(Intent.CATEGORY_LAUNCHER) == true)
            capture(automation, context, "launcher-hanjm-opened.png")
        } finally {
            instrumentation.runOnMainSync {
                opened.get()?.takeIf { !it.isFinishing }?.finishAndRemoveTask()
            }
            application.unregisterActivityLifecycleCallbacks(callbacks)
            serviceInfo.flags = previousAccessibilityFlags
            automation.serviceInfo = serviceInfo
            check(preferences.edit().apply {
                if (previousAcknowledgement == null) remove("adult_acknowledged")
                else putBoolean("adult_acknowledged", previousAcknowledgement)
            }.commit())
        }
    }

    private fun openAppDrawer(
        automation: android.app.UiAutomation,
        context: android.content.Context
    ) {
        val metrics = context.resources.displayMetrics
        val x = metrics.widthPixels / 2f
        val startY = metrics.heightPixels * 0.88f
        val endY = metrics.heightPixels * 0.22f
        val downTime = SystemClock.uptimeMillis()
        inject(automation, downTime, downTime, MotionEvent.ACTION_DOWN, x, startY)
        repeat(8) { step ->
            val fraction = (step + 1) / 8f
            val eventTime = SystemClock.uptimeMillis()
            inject(
                automation, downTime, eventTime, MotionEvent.ACTION_MOVE,
                x, startY + (endY - startY) * fraction
            )
            SystemClock.sleep(25)
        }
        val eventTime = SystemClock.uptimeMillis()
        inject(automation, downTime, eventTime, MotionEvent.ACTION_UP, x, endY)
    }

    private fun inject(
        automation: android.app.UiAutomation,
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float
    ) {
        val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        try {
            check(automation.injectInputEvent(event, true)) { "Could not inject app-drawer swipe" }
        } finally {
            event.recycle()
        }
    }

    private fun android.app.UiAutomation.shellOutput(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(executeShellCommand(command)).use {
            it.bufferedReader().readText()
        }

    private fun android.app.UiAutomation.hasHanjmApp(homePackage: String): Boolean =
        visitHanjmApp(homePackage) { true }

    private fun android.app.UiAutomation.isAppDrawerVisible(homePackage: String): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            if (root.packageName?.toString() != homePackage) false
            else listOf("apps_view", "apps_list_view").any { id ->
                val matches = root.findAccessibilityNodeInfosByViewId("$homePackage:id/$id")
                try {
                    matches.any { it.isVisibleToUser }
                } finally {
                    matches.forEach { it.recycle() }
                }
            }
        } finally {
            root.recycle()
        }
    }

    private fun android.app.UiAutomation.clickHanjmApp(homePackage: String): Boolean =
        visitHanjmApp(homePackage) { node ->
            var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
            while (current != null) {
                val candidate = current
                val clicked = candidate.isVisibleToUser && candidate.isClickable &&
                    candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                val parent = if (clicked) null else candidate.parent
                candidate.recycle()
                if (clicked) return@visitHanjmApp true
                current = parent
            }
            false
        }

    private fun android.app.UiAutomation.visitHanjmApp(
        homePackage: String,
        visit: (AccessibilityNodeInfo) -> Boolean
    ): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != homePackage) {
            root.recycle()
            return false
        }
        val nodes = root.findAccessibilityNodeInfosByText("Hanjm")
        return try {
            val exactMatches = nodes.filter {
                it.packageName?.toString() == homePackage &&
                    it.text?.toString() == "Hanjm" && it.isVisibleToUser
            }
            exactMatches.any(visit)
        } finally {
            nodes.forEach { it.recycle() }
            root.recycle()
        }
    }

    private fun waitFor(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        throw AssertionError(message)
    }

    private fun capture(
        automation: android.app.UiAutomation,
        context: android.content.Context,
        name: String
    ) {
        val screenshot = requireNotNull(automation.takeScreenshot()) {
            "The emulator screenshot for $name was unavailable"
        }
        try {
            val directory = File(checkNotNull(context.getExternalFilesDir(null)), "system-entry-evidence")
            check(directory.isDirectory || directory.mkdirs())
            File(directory, name).outputStream().use {
                assertTrue("Could not write $name", screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            screenshot.recycle()
        }
    }
}
