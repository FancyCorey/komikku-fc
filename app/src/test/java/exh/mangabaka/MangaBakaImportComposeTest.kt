package exh.mangabaka

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import exh.mangabaka.MangaBakaImportScreenModel.Match
import exh.recs.TestInjektSupport
import exh.util.FakePreferenceStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@RunWith(AndroidJUnit4::class)
@Config(sdk = [30], application = Application::class)
class MangaBakaImportComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var previousInjekt: InjektScope

    @Before
    fun setUp() {
        previousInjekt = Injekt
        Injekt = InjektScope(DefaultRegistrar()).apply { addSingleton(SourcePreferences(FakePreferenceStore())) }
        TestInjektSupport.ensureCustomMangaInfoBound()
    }

    @After
    fun tearDown() {
        Injekt = previousInjekt
    }

    @Test
    fun eachRowDoesWhatItsStateCallsFor() {
        fun row(name: String, match: Match) = MangaBakaImportScreenModel.Row(
            MangaBakaTitle(1, listOf(name), null, MangaBaka.READING, 12.0, 0, 0.0, false, 0, 0),
            match,
        )
        val rows = listOf(
            row("One", Match.Found(Manga.create().copy(id = 5), 1, "Fixture source")),
            row("Two", Match.Nowhere),
            row("Three", Match.InLibrary(9)),
            row("Four", Match.NoAnswer),
        )
        val done = mutableListOf<String>()
        compose.setContent {
            MangaBakaImportContent(
                state = MangaBakaImportScreenModel.State(rows = rows, selected = setOf(0)),
                rows = rows,
                contentPadding = PaddingValues(),
                onToggle = { done += "toggle $it" },
                onOpen = { done += "open $it" },
                onSearch = { done += "search $it" },
                onRetry = { done += "retry" },
                onAdd = { done += "add" },
            )
        }
        compose.onNodeWithText("Fixture source").assertExists()
        listOf("One", "Two", "Three", "Retry", "Add selected (1)").forEach { compose.onNodeWithText(it).performClick() }
        compose.runOnIdle { assertEquals(listOf("toggle 0", "search Two", "open 9", "retry", "add"), done) }
    }
}
