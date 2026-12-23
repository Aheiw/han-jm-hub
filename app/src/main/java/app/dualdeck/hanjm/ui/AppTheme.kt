package app.dualdeck.hanjm.ui

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color

internal enum class FeedSize(val title: String, val width: Int) {
    COMPACT("紧凑", 135), NORMAL("标准", 158), ROOMY("宽松", 206)
}

internal enum class Appearance(val title: String) {
    SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色")
}

internal val LocalCardWidth = staticCompositionLocalOf { FeedSize.NORMAL.width.dp }

@Composable
internal fun appColors(theme: Appearance, dynamic: Boolean): androidx.compose.material3.ColorScheme {
    val dark = theme == Appearance.DARK || (theme == Appearance.SYSTEM && isSystemInDarkTheme())
    if (dynamic && android.os.Build.VERSION.SDK_INT >= 31) {
        return if (dark) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
    }
    return if (dark) DualDeckColors else DayColors
}

private val DayColors = lightColorScheme(
    primary = Color(0xFF006B53),
    onPrimary = Color.White,
    secondary = Color(0xFFA4402E),
    onSecondary = Color.White,
    background = Color(0xFFF4F6F6),
    onBackground = Color(0xFF16201F),
    surface = Color.White,
    onSurface = Color(0xFF18211F),
    surfaceVariant = Color(0xFFE3EBE9),
    onSurfaceVariant = Color(0xFF465452),
    secondaryContainer = Color(0xFFB5F2DC),
    onSecondaryContainer = Color(0xFF00392C),
    surfaceContainer = Color(0xFFF0F4F3),
    outline = Color(0xFF73807D)
)

internal val DualDeckColors = darkColorScheme(
    primary = Color(0xFF65D6B3),
    onPrimary = Color(0xFF06251E),
    secondary = Color(0xFFFF9B83),
    onSecondary = Color(0xFF35140E),
    secondaryContainer = Color(0xFF23564A),
    onSecondaryContainer = Color(0xFFB5F2DC),
    surfaceContainer = Color(0xFF141D1B),
    background = Color(0xFF101514),
    onBackground = Color(0xFFE7EEEA),
    surface = Color(0xFF19211F),
    onSurface = Color(0xFFE7EEEA),
    surfaceVariant = Color(0xFF26312E),
    onSurfaceVariant = Color(0xFFB9C7C1),
    outline = Color(0xFF485650),
    error = Color(0xFFFFB4AB)
)
