package exh.recs.settings

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.more.settings.screen.hiddenMangaSearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.text.Bidi

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en")
class RecommendationSettingsPresentationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun mainSettingsSearchOpensHiddenMangaDirectly() {
        compose.setContent {
            val result = requireNotNull(hiddenMangaSearchResult("HiDdEn"))
            assertEquals("Hidden manga", result.title)
            assertTrue(result.route is HiddenMangaScreen)
            assertNull(result.highlightKey)
            assertTrue(hiddenMangaSearchResult("Unhide")?.route is HiddenMangaScreen)
            assertNull(hiddenMangaSearchResult("folders"))
            assertNull(hiddenMangaSearchResult(""))
        }
    }

    @Test
    fun rtlFallbackKeepsLocalizedCountsAndFinalPeriodInTheEnglishRun() {
        val english = "\u0662 languages selected."
        val arabic = "\u0645\u0635\u0627\u062f\u0631."
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                val text = recommendationSummary("$english\n$arabic")
                val (first, second) = text.lines()
                assertEquals(arabic, second)
                val bidi = Bidi(first, Bidi.DIRECTION_RIGHT_TO_LEFT)
                val word = bidi.getLevelAt(first.indexOf("languages"))
                assertEquals(0, word % 2)
                assertEquals(word, bidi.getLevelAt(first.indexOf('.')))
                assertEquals(word, bidi.getLevelAt(first.indexOf(' ')))
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                assertEquals(english, recommendationSummary(english))
            }
        }
    }
}
