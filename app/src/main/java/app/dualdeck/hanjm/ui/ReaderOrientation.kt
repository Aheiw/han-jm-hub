package app.dualdeck.hanjm.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

internal enum class ReaderOrientationMode(
    val preferenceValue: String,
    val label: String,
    val requestedOrientation: Int
) {
    AUTO("auto", "自动", ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED),
    PORTRAIT("portrait", "竖屏", ActivityInfo.SCREEN_ORIENTATION_PORTRAIT),
    LANDSCAPE("landscape", "横屏", ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);

    companion object {
        fun fromPreference(value: String?): ReaderOrientationMode =
            entries.firstOrNull { it.preferenceValue == value } ?: AUTO
    }
}

internal data class ReaderOrientationPreference(
    val mode: ReaderOrientationMode,
    val update: (ReaderOrientationMode) -> Unit
)

@Composable
internal fun rememberReaderOrientationPreference(): ReaderOrientationPreference {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("reader_settings", Context.MODE_PRIVATE)
    }
    var mode by remember(preferences) {
        mutableStateOf(
            ReaderOrientationMode.fromPreference(
                preferences.getString("orientation", ReaderOrientationMode.AUTO.preferenceValue)
            )
        )
    }
    return ReaderOrientationPreference(mode) { next ->
        mode = next
        preferences.edit().putString("orientation", next.preferenceValue).apply()
    }
}

@Composable
internal fun ReaderOrientationEffect(active: Boolean, mode: ReaderOrientationMode) {
    val activity = LocalContext.current.findActivity()
    if (!active || activity == null) return

    val lastApplied = remember(activity) { mutableIntStateOf(Int.MIN_VALUE) }
    DisposableEffect(activity) {
        val previous = activity.requestedOrientation
        onDispose {
            if (
                lastApplied.intValue != Int.MIN_VALUE &&
                activity.requestedOrientation == lastApplied.intValue
            ) {
                activity.requestedOrientation = previous
            }
            lastApplied.intValue = Int.MIN_VALUE
        }
    }
    SideEffect {
        val requested = mode.requestedOrientation
        if (activity.requestedOrientation != requested) {
            activity.requestedOrientation = requested
        }
        lastApplied.intValue = requested
    }
}

@Composable
internal fun ReaderOrientationSelector(preference: ReaderOrientationPreference) {
    var expanded by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                Icons.Default.ScreenRotation,
                contentDescription = "阅读方向：${preference.mode.label}"
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ReaderOrientationMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(mode.label) },
                    leadingIcon = {
                        if (preference.mode == mode) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null
                            )
                        }
                    },
                    onClick = {
                        preference.update(mode)
                        expanded = false
                    }
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
