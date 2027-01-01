package exh.recs.links

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModelStore
import exh.recs.TestInjektSupport
import exh.util.FakePreferenceStore
import exh.util.LocalEvaluationMode
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.get

@OptIn(InternalVoyagerApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [30], application = Application::class, qualifiers = "w384dp-h800dp")
class NewGroupFlowComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private val library = listOf("Evening Lanterns", "Evening Lanterns (Color)", "Paper Harbor").mapIndexed { i, title ->
        LinkGroupCandidate(Manga.create().copy(id = i + 1L, source = i + 1L, url = "/$i", ogTitle = title), "Sample Source $i")
    }
    private val management = mockk<LinkGroupManagementScreenModel> {
        coEvery { candidates() } returns library
        coEvery { newGroupMemberships() } returns emptyMap()
    }
    // Mirror rememberScreenModel in the app. A detached model can inherit a disposed Voyager scope.
    private val holder = "new-group-" + java.util.UUID.randomUUID()
    private val draft = ScreenModelStore.getOrPut(holder, "new_group_draft") { NewGroupDraftModel(management) }

    @After
    fun disposeDraft() {
        ScreenModelStore.onDisposeNavigator(holder)
    }

    private fun show() {
        TestInjektSupport.ensureCustomMangaInfoBound()
        // Covers read a debug switch from the preferences.
        if (runCatching { Injekt.get<PreferenceStore>() }.isFailure) Injekt.addSingleton<PreferenceStore>(FakePreferenceStore())
        compose.setContent {
            CompositionLocalProvider(LocalEvaluationMode provides false) {
                NewGroupFlow(draft, management, onClose = {}, onSaved = { _, _ -> })
            }
        }
        compose.runOnIdle { draft.open() }
        compose.waitUntil(5_000) { draft.state.value.library != null }
    }

    @Test
    fun selectAllPicksWhatIsShownAndDeselectAllClearsThePicks() {
        show()
        compose.onNodeWithText("A group is one manga from different sources. Search for a title to pick its copies.").assertExists()
        compose.onNodeWithText("Select all").performClick()
        compose.runOnIdle { assertEquals(3, draft.state.value.picks.size) }
        compose.onNodeWithText("Deselect all").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("evening")
        compose.onNodeWithText("2 matches").assertExists()
        compose.onNodeWithText("Paper Harbor").assertDoesNotExist()
        compose.onNodeWithText("Select all").performClick()
        compose.runOnIdle { assertEquals(listOf(1L, 2L), draft.state.value.picks.map { it.manga.id }) }
        compose.onNodeWithText("Select all").assertDoesNotExist()
        compose.onNodeWithText("No ungrouped library titles match. Search sources to find more.").assertDoesNotExist()
        compose.onNodeWithText("Review group").assertExists()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Deselect all"))
        compose.onNodeWithText("Deselect all").performClick()
        compose.runOnIdle { assertTrue(draft.state.value.picks.isEmpty()) }
    }

    @Test
    fun searchSourcesSaysWhatToDoAndGoesBackWithoutLosingPicks() {
        show()
        compose.onNodeWithText("Paper Harbor").performClick()
        compose.onNodeWithText("Search sources").performClick()
        compose.onNodeWithText("Type a title to search").assertExists()
        compose.onNodeWithText("Back to your library").performClick()
        compose.runOnIdle {
            assertEquals(NewGroupStep.PICKS, draft.state.value.step)
            assertEquals(listOf(3L), draft.state.value.picks.map { it.manga.id })
        }
    }
}
