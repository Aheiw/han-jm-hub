package app.dualdeck.hanjm.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal fun automaticReaderPercent(widthDp: Int, smallestDp: Int, paged: Boolean): Int =
    if (paged || smallestDp < 600 || widthDp < 600) 100
    else (56000f / widthDp).roundToInt().coerceIn(30, 70)

internal class ReaderWidth(val percent: Int, val automatic: Boolean, val update: (Int) -> Unit) {
    val fraction get() = percent / 100f
}

@Composable
internal fun rememberReaderWidth(paged: Boolean): ReaderWidth {
    val config = LocalConfiguration.current
    val width = config.screenWidthDp
    val smallest = config.smallestScreenWidthDp
    val layout = when {
        smallest < 600 || width < 600 -> "compact"
        width > config.screenHeightDp -> "wide"
        else -> "portrait"
    }
    val key = "reader_width_${layout}_$paged"
    val prefs = LocalContext.current.getSharedPreferences("reader_settings", 0)
    var custom by remember(prefs, key) { mutableIntStateOf(prefs.getInt(key, 0)) }
    val auto = automaticReaderPercent(width, smallest, paged)
    return ReaderWidth(if (custom == 0) auto else custom, custom == 0) {
        custom = it
        val editor = prefs.edit()
        if (it == 0) editor.remove(key) else editor.putInt(key, it)
        editor.apply()
    }
}

@Composable
internal fun ReaderWidthButton(width: ReaderWidth) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.Tune, "漫画大小") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.width(264.dp).padding(horizontal = 16.dp)) {
                Text("漫画大小  ${width.percent}%", style = MaterialTheme.typography.titleMedium)
                Slider(value = width.percent.toFloat(), valueRange = 30f..100f, steps = 13,
                    onValueChange = { width.update(it.roundToInt()) },
                    modifier = Modifier.semantics { contentDescription = "漫画大小比例" })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { width.update(0) }, enabled = !width.automatic) { Text("自动适配") }
                    TextButton(onClick = { width.update(100) }) { Text("100%") }
                }
            }
        }
    }
}
