package exh.recs.matching

import android.app.Application
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.source.Source
import kotlinx.collections.immutable.toPersistentMap
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.taste.model.CrossSourceRecordKey

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CrossExtensionMatchContentComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private val group = CrossExtensionMatchScreenModel.ExistingGroup(
        groupId = "hero",
        label = "Hero",
        members = listOf(CrossSourceRecordKey(1L, "/hero"), CrossSourceRecordKey(2L, "/hero")),
        exactName = true,
    )

    @Test
    fun zeroSourceMatcherOffersAddHereAndShowsTheJoinedGroup() {
        val state = mutableStateOf(CrossExtensionMatchScreenModel.State(originLoaded = true))
        val joined = mutableListOf<CrossExtensionMatchScreenModel.ExistingGroup>()
        compose.setContent {
            MaterialTheme {
                CrossExtensionMatchContent(
                    state = state.value,
                    onJoin = { selected ->
                        joined += selected
                        state.value = state.value.copy(existingGroups = emptyList(), joinedGroupLabel = selected.label)
                    },
                    search = { error("Search is unavailable without sources") },
                    sourceResults = { error("Source results are unavailable without sources") },
                )
            }
        }

        compose.onNodeWithText("No sources enabled").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(existingGroups = listOf(group)) }
        compose.onNodeWithText("Already in your groups").assertIsDisplayed()
        compose.onAllNodesWithText("Add here").assertCountEquals(1)
        compose.onNodeWithText("Add here").assertIsDisplayed().performClick()

        compose.runOnIdle { assertEquals(listOf(group), joined) }
        compose.onNodeWithText("Added to Hero").assertIsDisplayed()
        compose.onNodeWithText("Add here").assertDoesNotExist()
        compose.onNodeWithText("select them below", substring = true).assertDoesNotExist()
    }

    @Test
    fun lateGroupAppearsBelowSearchWithoutScrollingAndShowsJoinFeedback() {
        val state = seededSourceRows()
        val joined = mutableListOf<CrossExtensionMatchScreenModel.ExistingGroup>()
        renderSourceRows(state) { selected ->
            joined += selected
            state.value = state.value.copy(existingGroups = emptyList(), joinedGroupLabel = selected.label)
        }

        compose.onNodeWithText("Source 1").assertIsDisplayed()
        compose.onNodeWithText("Add here").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(existingGroups = listOf(group)) }

        compose.onNodeWithText("Search").assertIsDisplayed()
        compose.onAllNodesWithText("Add here").assertCountEquals(1)
        compose.onNodeWithText("Add here").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(group), joined) }
        compose.onNodeWithText("Added to Hero", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Add here").assertDoesNotExist()
    }

    @Test
    fun lateGroupDoesNotJumpBackAfterScrollingThroughSources() {
        val state = seededSourceRows()
        renderSourceRows(state) { error("No join is expected") }

        val list = compose.onNode(hasScrollToKeyAction())
        list.performScrollToKey(8L)
        compose.onNodeWithText("Source 9").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(existingGroups = listOf(group)) }

        compose.onNodeWithText("Search").assertIsDisplayed()
        compose.onNodeWithText("Source 9").assertIsDisplayed()
        list.performScrollToKey("match_search")
        compose.onNodeWithText("Add here").assertIsDisplayed()
    }

    private fun seededSourceRows(): MutableState<CrossExtensionMatchScreenModel.State> {
        val sources: List<Source> = (1L..16L).map { StubSource(it, "en", "Source $it") }
        return mutableStateOf(
            CrossExtensionMatchScreenModel.State(
                originLoaded = true,
                items = sources.associateWith<Source, MatchItemResult> { MatchItemResult.Loading }.toPersistentMap(),
            ),
        )
    }

    private fun renderSourceRows(
        state: MutableState<CrossExtensionMatchScreenModel.State>,
        onJoin: (CrossExtensionMatchScreenModel.ExistingGroup) -> Unit,
    ) {
        compose.setContent {
            val current = state.value
            MaterialTheme {
                CrossExtensionMatchContent(
                    state = current,
                    onJoin = onJoin,
                    search = { Text("Search", modifier = Modifier.height(56.dp)) },
                    sourceResults = {
                        items(current.items.keys.sortedBy { it.id }, key = { it.id }) { source ->
                            Text(source.name, modifier = Modifier.height(80.dp))
                        }
                    },
                )
            }
        }
    }
}
