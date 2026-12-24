package eu.kanade.presentation.theme

import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class CoverPalettesTest {
    @Test
    fun coverColorModeStyleReuseAndEviction() = runBlocking {
        val cache = CoverPalettes(2)
        val key = CoverPaletteKey(Color.Red, true, true, PaletteStyle.Vibrant)
        val first = async { cache.load(key) }
        val second = async { cache.load(key) }
        val result = first.await()
        assertSame(result, second.await())
        assertSame(result, cache.peek(key))
        assertNull(cache.peek(key.copy(amoled = false)))
        assertNull(cache.peek(key.copy(style = PaletteStyle.Fidelity)))
        assertNull(cache.peek(key.copy(dark = false)))
        val expected = dynamicColorScheme(
            seedColor = key.seed,
            isDark = key.dark,
            isAmoled = key.amoled,
            style = key.style,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
        )
        assertEquals(expected.primary, result.primary)
        assertEquals(expected.background, result.background)
        cache.load(key.copy(seed = Color.Green))
        cache.load(key.copy(seed = Color.Blue))
        assertNull(cache.peek(key))
    }
}
