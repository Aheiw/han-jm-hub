package app.dualdeck.hanjm.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.content.ComponentName
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconIntegrationTest {
    @Test
    fun launcherResolvesToMainActivityAndApplicationIconIsDistinctAndDrawable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val packageManager = context.packageManager
        val packageName = context.packageName
        val applicationInfo = packageManager.getApplicationInfo(packageName, 0)

        val launcherIntent = requireNotNull(packageManager.getLaunchIntentForPackage(packageName)) {
            "The app has no launcher intent"
        }
        val launchComponent = launcherIntent.component
            ?: packageManager.resolveActivity(launcherIntent, 0)?.activityInfo?.let {
                ComponentName(it.packageName, it.name)
            }
        assertEquals(
            ComponentName(packageName, "$packageName.MainActivity"),
            launchComponent
        )

        assertNotEquals("The application icon is not declared", 0, applicationInfo.icon)
        assertTrue(context.resources.getDrawable(applicationInfo.icon, null) != null)
        val roundIcon = context.resources.getIdentifier("ic_hanjm_round", "mipmap", packageName)
        assertNotEquals("The round icon resource is missing", 0, roundIcon)
        assertTrue(context.resources.getDrawable(roundIcon, null) != null)

        val icon = packageManager.getApplicationIcon(packageName)
        val defaultIcon = packageManager.defaultActivityIcon
        val appPixels = rasterize(icon)
        val defaultPixels = rasterize(defaultIcon)
        val visiblePixels = appPixels.count { it ushr 24 != 0 }
        val distinctColors = appPixels.toSet().size
        val differentFromDefault = appPixels.indices.count { appPixels[it] != defaultPixels[it] }

        assertTrue("The app icon rendered fully transparent", visiblePixels > appPixels.size / 4)
        assertTrue("The app icon rendered as a single flat color", distinctColors > 3)
        assertTrue("The app icon matches the system default activity icon", differentFromDefault > 100)
    }

    private fun rasterize(drawable: android.graphics.drawable.Drawable): IntArray {
        val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, bitmap.width, bitmap.height)
        drawable.draw(canvas)
        return IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            bitmap.recycle()
        }
    }
}
