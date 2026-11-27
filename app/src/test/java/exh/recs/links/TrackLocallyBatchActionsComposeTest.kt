package exh.recs.links

import android.app.Application
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.model.Manga

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "en-rUS-w320dp-h640dp-xhdpi",
    fontScale = 2f,
)
class TrackLocallyBatchActionsComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun destinationLabelOpensPickerByTouchAndAccessibilityAndDisablesWhileBusy() {
        val enabled = mutableStateOf(true)
        var opened = 0
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(104.dp)) {
                    BatchTargetLabel("Choose a group", canChooseGroup = true, enabled = enabled.value) { opened++ }
                }
            }
        }

        val label = compose.onNodeWithText("Choose a group")
        label.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        assertEquals("Choose a group", label.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        label.performTouchInput { click() }
        label.performClick()
        compose.runOnIdle {
            assertEquals(2, opened)
            enabled.value = false
        }
        label.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(2, opened) }
    }

    @Test
    fun staleJoinWithNoGroupExposesBothRecoveryChoicesAtLargeFont() {
        val stale = row(1L, TrackLocallyResult.NEEDS_GROUP).copy(
            target = TrackLocallyTarget.ChooseGroup,
            groupChanged = true,
        )
        var choice: TrackLocallyTarget? = null
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(320.dp)) {
                    BatchSetupStatus(
                        row = stale,
                        finishing = false,
                        retryEnabled = true,
                        onRetry = { error("Stale setup cannot be retried") },
                        onTrack = { choice = TrackLocallyTarget.OnItsOwn },
                        onSkip = { choice = TrackLocallyTarget.Skip },
                    )
                }
            }
        }

        compose.onNodeWithText("Group setup changed. Review this title before tracking it again.").assertIsDisplayed()
        compose.onNodeWithText("Track on its own").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(TrackLocallyTarget.OnItsOwn, choice) }
        compose.onNodeWithText("Skip").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(TrackLocallyTarget.Skip, choice) }
    }

    @Test
    fun doneReturnsToCallerAndOffersStayWhenUnresolvedChoicesRemain() {
        val finished = row(1L, TrackLocallyResult.ADDED)
        val other = row(2L, TrackLocallyResult.FAILED)
        val state = mutableStateOf(TrackLocallyBatchScreenModel.State(rows = listOf(finished, other)))
        val pressBack = openBatch(state)

        val done = compose.onNodeWithText("Done")
        done.assertDoesNotExist()
        compose.onNodeWithText("Track all").assertIsEnabled()
        compose.onNodeWithContentDescription("Navigate up").performClick()
        compose.onNodeWithText("Leave without tracking?").assertIsDisplayed()
        compose.onNodeWithText("Stay").performClick()
        done.assertDoesNotExist()
        compose.onNodeWithContentDescription("Navigate up").performClick()
        compose.onNodeWithText("Leave").performClick()
        compose.onNodeWithText("Open batch").assertIsDisplayed().performClick()

        compose.runOnIdle {
            state.value = state.value.copy(
                rows = listOf(finished, other.copy(target = TrackLocallyTarget.ChooseGroup, result = TrackLocallyResult.NEEDS_GROUP)),
            )
        }
        done.assertIsEnabled().performClick()
        compose.onNodeWithText("Leave without tracking?").assertIsDisplayed()
        compose.onNodeWithText("Stay").performClick()

        compose.runOnIdle {
            state.value = state.value.copy(rows = listOf(finished, other.copy(result = TrackLocallyResult.TRACKED)), running = true)
        }
        done.assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { pressBack() }
        compose.onNodeWithContentDescription("Navigate up").assertDoesNotExist()
        compose.onNodeWithText("Open batch").assertDoesNotExist()

        compose.runOnIdle { state.value = state.value.copy(running = false) }
        done.assertIsEnabled().performTouchInput { click() }
        compose.onNodeWithText("Open batch").assertIsDisplayed()
        compose.onNodeWithText("Open caller").assertDoesNotExist()
    }

    @Test
    fun allSkippedRowsOfferDoneAndReturnWithoutAWarning() {
        val state = mutableStateOf(TrackLocallyBatchScreenModel.State())
        openBatch(state)
        val done = compose.onNodeWithText("Done")
        done.assertDoesNotExist()

        val skipped = row(1L, null).copy(target = TrackLocallyTarget.Skip)
        compose.runOnIdle {
            state.value = state.value.copy(
                rows = listOf(skipped, skipped.copy(manga = skipped.manga.copy(id = 2L), result = TrackLocallyResult.SKIPPED)),
            )
        }
        done.assertIsEnabled().performTouchInput { click() }
        compose.onNodeWithText("Leave without tracking?").assertDoesNotExist()
        compose.onNodeWithText("Open batch").assertIsDisplayed()
    }

    private fun openBatch(state: State<TrackLocallyBatchScreenModel.State>): () -> Unit {
        val batch = object : Screen() {
            @Composable
            override fun Content() {
                TrackLocallyBatchTopBar(state.value, key, onTrackAll = {})
            }
        }
        val caller = LaunchScreen("Open batch", batch)
        val root = LaunchScreen("Open caller", caller)
        lateinit var pressBack: () -> Unit
        compose.setContent {
            val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            SideEffect { pressBack = dispatcher::onBackPressed }
            MaterialTheme {
                Navigator(root) { navigator ->
                    key(navigator.lastItem.key) { navigator.lastItem.Content() }
                }
            }
        }
        compose.onNodeWithText("Open caller").performClick()
        compose.onNodeWithText("Open batch").performClick()

        return pressBack
    }

    private fun row(id: Long, result: TrackLocallyResult?): TrackLocallyRow =
        TrackLocallyRow(Manga.create().copy(id = id), "Source", matching = false, result = result)

    private class LaunchScreen(private val label: String, private val next: Screen) : Screen() {
        @Composable
        override fun Content() {
            val navigator = LocalNavigator.currentOrThrow
            TextButton(onClick = { navigator.push(next) }) { Text(label) }
        }
    }
}
