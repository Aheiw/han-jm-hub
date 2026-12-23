/*
 * Adapted from Han1meViewer OrientationManager.kt at
 * 4fd85bfed9ac7bd36df6b6cb0a9b0ee3162da122, Apache-2.0.
 */
package app.dualdeck.hanjm.ui

import android.content.Context
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

internal enum class HanimeDeviceOrientation {
    LANDSCAPE,
    REVERSED_LANDSCAPE,
    PORTRAIT,
    REVERSED_PORTRAIT;

    val isPortrait: Boolean
        get() = this == PORTRAIT || this == REVERSED_PORTRAIT

    val isLandscape: Boolean
        get() = this == LANDSCAPE || this == REVERSED_LANDSCAPE
}

internal fun hanimeDeviceOrientationFor(
    orientation: Int,
    autoRotateEnabled: Boolean
): HanimeDeviceOrientation? {
    if (!autoRotateEnabled || orientation == OrientationEventListener.ORIENTATION_UNKNOWN) return null
    return when (orientation) {
        in 60..140 -> HanimeDeviceOrientation.REVERSED_LANDSCAPE
        in 140..220 -> HanimeDeviceOrientation.REVERSED_PORTRAIT
        in 220..300 -> HanimeDeviceOrientation.LANDSCAPE
        else -> HanimeDeviceOrientation.PORTRAIT
    }
}

/**
 * Reports physical device orientation while the current playback surface is started.
 *
 * The system rotation preference is respected, matching Han1meViewer: a user who
 * disabled auto-rotate should not have playback force a gravity-driven fullscreen
 * transition.
 */
internal class HanimeOrientationManager(
    private val appContext: Context
) : OrientationEventListener(appContext), LifecycleEventObserver {

    var onOrientationChanged: (HanimeDeviceOrientation) -> Unit = {}

    override fun onOrientationChanged(orientation: Int) {
        if (orientation == ORIENTATION_UNKNOWN) return
        val screenOrientation = hanimeDeviceOrientationFor(
            orientation,
            autoRotateEnabled = isSystemAutoRotateEnabled()
        ) ?: return
        onOrientationChanged(screenOrientation)
    }

    private fun isSystemAutoRotateEnabled(): Boolean {
        return try {
            Settings.System.getInt(
                appContext.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION
            ) != 0
        } catch (_: Settings.SettingNotFoundException) {
            true
        }
    }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_START -> enable()
            Lifecycle.Event.ON_STOP -> disable()
            else -> Unit
        }
    }
}
