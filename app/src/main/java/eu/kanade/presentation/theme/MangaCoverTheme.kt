package eu.kanade.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.ktx.animateColorScheme
import eu.kanade.domain.ui.UiPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK: only manga details have an existing app theme to show during cover palette generation.
internal data class CoverPaletteKey(val seed: Color, val dark: Boolean, val amoled: Boolean, val style: PaletteStyle)

internal class CoverPalettes(private val capacity: Int = 12) {
    private val cache = LinkedHashMap<CoverPaletteKey, ColorScheme>(capacity, 0.75f, true)
    private val worker = Mutex()

    fun peek(key: CoverPaletteKey): ColorScheme? = synchronized(cache) { cache[key] }

    suspend fun load(key: CoverPaletteKey): ColorScheme = withContext(Dispatchers.Default) {
        worker.withLock {
            peek(key) ?: dynamicColorScheme(
                seedColor = key.seed,
                isDark = key.dark,
                isAmoled = key.amoled,
                style = key.style,
                specVersion = ColorSpec.SpecVersion.SPEC_2025,
            ).also { colors ->
                synchronized(cache) {
                    cache[key] = colors
                    if (cache.size > capacity) cache.remove(cache.keys.first())
                }
            }
        }
    }
}

private val palettes = CoverPalettes()

@Composable
internal fun MangaCoverTheme(seedColor: Color?, content: @Composable () -> Unit) {
    val prefs = remember { Injekt.get<UiPreferences>() }
    val dark = isSystemInDarkTheme()
    val key = seedColor?.let {
        CoverPaletteKey(it, dark, prefs.themeDarkAmoled.get(), prefs.themeCoverBasedStyle.get())
    }
    var colors by remember(key) { mutableStateOf(key?.let(palettes::peek)) }
    LaunchedEffect(key) {
        if (key != null && colors == null) colors = palettes.load(key)
    }
    MaterialExpressiveTheme(
        colorScheme = animateColorScheme(colorScheme = colors ?: MaterialTheme.colorScheme),
        typography = MaterialTheme.typography,
        content = content,
    )
}
