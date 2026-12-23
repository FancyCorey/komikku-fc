package eu.kanade.presentation.reader

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import exh.util.FakePreferenceStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.annotation.Config
import tachiyomi.domain.chapter.model.Chapter
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

// KMK -->
/**
 * The paged reader reads every tap on a page as navigation, even one a button already handled. On the end page the
 * other-source gear sits near the edge, so a tap on it also turned back a page: returning from settings showed the
 * last page instead of the end page. Buttons here must tell the reader while they are pressed.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h800dp-xxhdpi")
class ChapterTransitionReaderTapTest {
    private val compose = createComposeRule()
    private val readerPreferences = ReaderPreferences(FakePreferenceStore()).also {
        it.alternateSourceIntroSeen().set(true)
    }
    private val bindings = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val previous = Injekt
                Injekt = InjektScope(DefaultRegistrar()).apply { addSingleton(readerPreferences) }
                try {
                    base.evaluate()
                } finally {
                    Injekt = previous
                }
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(bindings).around(compose)

    private val presses = mutableListOf<Boolean>()
    private var searches = 0

    private fun showEndPage(reportPresses: Boolean) {
        val lastChapter = Chapter.create().copy(id = 1L, mangaId = 1L, url = "/1", name = "Chapter 1", chapterNumber = 1.0)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalReaderButtonPress provides if (reportPresses) { pressed -> presses += pressed } else null,
                ) {
                    ChapterTransition(
                        transition = ChapterTransition.Next(ReaderChapter(lastChapter), null),
                        currChapterDownloaded = false,
                        goingToChapterDownloaded = false,
                        onAlternateSourceGap = { searches++ },
                        offerAtEnd = true,
                    )
                }
            }
        }
    }

    @Test
    fun findAnotherSourceTellsTheReaderItIsPressedThenReleased() {
        showEndPage(reportPresses = true)

        compose.onNodeWithText("Find another source").performClick()

        assertEquals(listOf(true, false), presses)
        assertEquals(1, searches)
    }

    @Test
    fun settingsGearTellsTheReaderItIsPressedThenReleased() {
        showEndPage(reportPresses = true)

        compose.onNodeWithContentDescription("Other source settings").performClick()

        assertEquals(listOf(true, false), presses)
        assertEquals(0, searches)
    }

    @Test
    fun buttonsStillWorkWhereTheReaderDoesNotAsk() {
        showEndPage(reportPresses = false)

        compose.onNodeWithText("Find another source").performClick()

        assertEquals(1, searches)
    }
}
// KMK <--
