package exh.recs.settings

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import exh.recs.ForYouHiddenManga
import exh.recs.MangaTasteKey
import exh.util.EvaluationModeFormatter
import exh.util.FakePreferenceStore
import exh.util.LocalEvaluationMode
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.source.service.SourceManager

// KMK: manga hidden from For You without a rating can be shown again, one or all, with Undo
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h800dp-xxhdpi")
class HiddenMangaScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val preferences = SourcePreferences(FakePreferenceStore())
    private val hidden = ForYouHiddenManga(preferences.forYouHiddenManga())

    private val evaluation = mutableStateOf(false)

    private fun show() {
        val getManga = mockk<GetManga>()
        coEvery { getManga.await(any<String>(), any()) } returns null
        val source = mockk<Source> { every { name } returns "Catalog North" }
        val sources = mockk<SourceManager> { every { getOrStub(any()) } returns source }
        val model = HiddenMangaScreenModel(getManga, sources, preferences, Dispatchers.Unconfined)
        compose.setContent {
            CompositionLocalProvider(LocalEvaluationMode provides evaluation.value) {
                MaterialTheme {
                    val state by model.state.collectAsState()
                    HiddenMangaContent(
                        state = state,
                        onBack = {},
                        onToggle = model::toggle,
                        onSelectAll = model::selectAll,
                        onClearSelection = model::clearSelection,
                        onUnhideSelected = model::unhideSelected,
                        onUnhideAll = model::unhideAll,
                        onUndo = model::undo,
                        onMessageShown = model::messageShown,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun evaluationModeMasksTheSourceEvenForMissingMangaAndUpdatesInPlace() {
        hidden.hide(listOf(MangaTasteKey(17L, "/missing")), 1L)
        show()
        compose.onNodeWithText("Catalog North").assertIsDisplayed()
        compose.runOnIdle { evaluation.value = true }
        compose.onNodeWithText("Catalog North", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(EvaluationModeFormatter.sourceLabel(17L)).assertIsDisplayed()
        compose.runOnIdle { evaluation.value = false }
        compose.onNodeWithText("Catalog North").assertIsDisplayed()
    }

    @Test
    fun unhideAllEmptiesTheListAndUndoPutsItBackWithItsTimes() {
        hidden.hide(listOf(MangaTasteKey(1L, "/a")), 5L)
        hidden.hide(listOf(MangaTasteKey(1L, "/b")), 9L)
        val before = hidden.entries().toSet()
        show()
        compose.onNodeWithText("Unhide all").performClick()
        compose.onNodeWithText("Nothing hidden", substring = true).assertIsDisplayed()
        assertEquals(emptyList<ForYouHiddenManga.Entry>(), hidden.entries())
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(before, hidden.entries().toSet())
        compose.onNodeWithText("Nothing hidden", substring = true).assertDoesNotExist()
    }

    @Test
    fun onlyTheSelectedMangaAreUnhiddenEvenWhenTheirDetailsAreGone() {
        listOf("/a", "/b", "/c").forEachIndexed { index, url -> hidden.hide(listOf(MangaTasteKey(1L, url)), index.toLong()) }
        show()
        // Newest first: /c, /b, /a
        val rows = compose.onAllNodes(isToggleable())
        rows.assertCountEquals(3)
        rows[0].performClick().assertIsOn()
        rows[2].performClick().assertIsOn()
        rows[1].assertIsOff()
        compose.onNodeWithText("Unhide all").assertDoesNotExist()
        capture("hidden-manga-selection")
        compose.onNodeWithText("Unhide").performClick()
        compose.waitForIdle()
        assertEquals(listOf("/b"), hidden.entries().map { it.url })
        compose.onNodeWithText("2 manga can appear in For You again").assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(setOf("/a", "/b", "/c"), hidden.entries().map { it.url }.toSet())
    }

    @Test
    fun selectAllAndCloseChangeOnlyTheSelection() {
        hidden.hide(listOf(MangaTasteKey(1L, "/a"), MangaTasteKey(1L, "/b")), 5L)
        show()
        compose.onAllNodes(isToggleable())[0].performClick()
        compose.onNodeWithContentDescription("Select all").performClick()
        compose.onAllNodes(isToggleable())[1].assertIsOn()
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.onAllNodes(isToggleable())[0].assertIsOff()
        compose.onNodeWithText("Unhide all").assertIsDisplayed()
        assertEquals(2, hidden.entries().size)
    }

    private fun capture(name: String) = compose.runOnIdle {
        val view = android.view.inspector.WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 && it.height > 0 }
        val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        val directory = java.io.File("build/reports/roborazzi").apply { mkdirs() }
        java.io.File(directory, "$name.png").outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
