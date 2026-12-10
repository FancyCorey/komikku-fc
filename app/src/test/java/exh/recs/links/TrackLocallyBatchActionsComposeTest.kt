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
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun externalTrackingIsAvailableForAnAlreadyTrackedRow() {
        val row = TrackLocallyRow(
            manga = Manga.create().copy(ogTitle = "Tracked title"),
            sourceLabel = "Source B",
            matching = false,
            result = TrackLocallyResult.TRACKED,
        )
        var opened = 0
        compose.setContent {
            MaterialTheme {
                BatchRow(
                    row = row,
                    running = false,
                    sourceLabel = row.sourceLabel,
                    onChooseGroup = {},
                    onInclude = {},
                    onFindOtherVersions = {},
                    onSkip = {},
                    onExternalTracking = { opened++ },
                )
            }
        }

        compose.onNodeWithContentDescription("Actions for Tracked title").assertIsEnabled().performClick()
        compose.onNodeWithText("External tracking").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h731dp-420dpi", fontScale = 1f)
    fun phoneBatchRowShowsEditionAndDestinationSuffixesBeforeSkipping() {
        val title = "Fixture Shared Work perf-group-98 (5)"
        val destination = "Already in $title"
        val group = GroupChoice(
            groupId = "group-98",
            label = title,
            names = listOf(title),
            versionCount = 2,
            otherName = null,
            cover = null,
            rejected = false,
        )
        val row = mutableStateOf(
            TrackLocallyRow(Manga.create().copy(ogTitle = title), "Source B", matching = false, existingGroup = group),
        )
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(411.dp)) {
                    BatchRow(
                        row = row.value,
                        running = false,
                        sourceLabel = row.value.sourceLabel,
                        onChooseGroup = {},
                        onInclude = {},
                        onFindOtherVersions = {},
                        onSkip = { row.value = row.value.copy(target = TrackLocallyTarget.Skip) },
                    )
                }
            }
        }

        for (label in listOf(title, destination)) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse("Clipped label: $label", layouts.single().hasVisualOverflow)
        }

        val menu = compose.onNodeWithContentDescription("Actions for $title")
        menu.assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp).performClick()
        compose.onNodeWithText("Track on its own").assertDoesNotExist()
        compose.onNodeWithText("Skip").assertIsEnabled().performClick()
        compose.onNodeWithText("Skip").assertIsDisplayed()
        compose.onNodeWithText(destination).assertDoesNotExist()
        menu.assertIsDisplayed().assertHasClickAction()
    }

    @Test
    fun standaloneRowTracksByDefaultAndCanBeSkippedThenIncluded() {
        val manga = Manga.create().copy(id = 94, ogTitle = "Batch title")
        val row = mutableStateOf(TrackLocallyRow(manga, "Source", matching = false))
        compose.setContent {
            MaterialTheme {
                BatchRow(
                    row = row.value,
                    running = false,
                    sourceLabel = "Source",
                    onChooseGroup = {},
                    onInclude = { row.value = row.value.copy(target = TrackLocallyTarget.OnItsOwn) },
                    onFindOtherVersions = {},
                    onSkip = { row.value = row.value.copy(target = TrackLocallyTarget.Skip) },
                )
            }
        }

        val menu = compose.onNodeWithContentDescription("Actions for Batch title")
        menu.performClick()
        compose.onNodeWithText("Track on its own").assertDoesNotExist()
        compose.onNodeWithText("Skip").performClick()
        menu.performClick()
        compose.onNodeWithText("Include").performClick()
        compose.runOnIdle { assertEquals(TrackLocallyTarget.OnItsOwn, row.value.target) }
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
    fun previouslyTrackedStandaloneOffersDistinctGroupAndVersionRecovery() {
        val group = GroupChoice("known", "Known group", listOf("Known group", "Known alias"), 2, null, null, false)
        val matches = GroupMatches(listOf(group), emptyList(), listOf(group), group.groupId)
        val tracked = TrackLocallyRow(
            Manga.create().copy(id = 8, ogTitle = "Known alias"),
            "Source A",
            matching = false,
            matches = matches,
            result = TrackLocallyResult.TRACKED,
            trackedBeforeBatch = true,
        )
        val calls = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(360.dp)) {
                    BatchRow(
                        row = tracked,
                        running = false,
                        sourceLabel = "Source A",
                        onChooseGroup = { calls += "group" },
                        onInclude = {},
                        onFindOtherVersions = { calls += "versions" },
                        onSkip = {},
                    )
                    BatchRecoveryActions(
                        tracked,
                        busy = false,
                        onFindGroup = { calls += "group" },
                        onFindOtherVersions = { calls += "versions" },
                    )
                }
            }
        }

        compose.onNodeWithText("Already tracked").assertIsDisplayed()
        compose.onNodeWithText("Find group").assertIsEnabled().performClick()
        compose.onNodeWithText("Other versions").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Actions for Known alias").performClick()
        compose.onNodeWithText("Choose a group").assertDoesNotExist()
        compose.onNodeWithText("Create a group").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("group", "versions", "versions"), calls) }
    }

    @Test
    fun untrackedStandaloneIsClearlyLabeledAsTrackingOff() {
        val row = TrackLocallyRow(Manga.create().copy(id = 9), "Source B", matching = false, trackedBeforeBatch = false)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(360.dp)) {
                    BatchRow(
                        row = row,
                        running = false,
                        sourceLabel = "Source B",
                        onChooseGroup = {},
                        onInclude = {},
                        onFindOtherVersions = {},
                        onSkip = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Tracking off").assertIsDisplayed()
        compose.onNodeWithText("Already tracked").assertDoesNotExist()
    }

    @Test
    fun doneReturnsToCallerAndOffersStayWhenUnresolvedChoicesRemain() {
        val finished = row(1L, TrackLocallyResult.ADDED)
        val other = row(2L, TrackLocallyResult.FAILED)
        val state = mutableStateOf(TrackLocallyBatchScreenModel.State(rows = listOf(finished, other)))
        val pressBack = openBatch(state)

        val done = compose.onNodeWithText("Done")
        done.assertDoesNotExist()
        compose.onNodeWithText("Track 1 manga").assertIsEnabled()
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
    @Config(qualifiers = "en-rUS-w411dp-h731dp-420dpi", fontScale = 1f)
    fun skippedEditionIsExcludedFromTheBatchAction() {
        val skipped = row(1L, null).copy(target = TrackLocallyTarget.Skip)
        val group = GroupChoice("group-98", "Fixture Shared Work perf-group-98 (5)", emptyList(), 2, null, null, false)
        val ready = row(2L, null).copy(existingGroup = group)
        val state = mutableStateOf(TrackLocallyBatchScreenModel.State(rows = listOf(skipped, ready)))
        openBatch(state)

        compose.onNodeWithText("Track all").assertDoesNotExist()
        compose.onNodeWithText("Track 1 manga").assertIsDisplayed().assertIsEnabled()

        compose.runOnIdle {
            val retryable = row(3L, TrackLocallyResult.FAILED)
            val unresolved = row(4L, TrackLocallyResult.NEEDS_GROUP).copy(target = TrackLocallyTarget.ChooseGroup)
            state.value = state.value.copy(rows = listOf(skipped, ready, retryable, unresolved))
        }
        compose.onNodeWithText("Track 2 manga").assertIsDisplayed().assertIsEnabled()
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

    // KMK v0.9.0: a tracked manga in a group can still move to another group or leave it
    @Test
    fun trackedMangaInAGroupOffersMoveAndRemove() {
        val group = GroupChoice("group-1", "Wrong group", listOf("Wrong group"), 2, null, null, false)
        val tracked = TrackLocallyRow(
            Manga.create().copy(id = 5, ogTitle = "Nano Machine"),
            "Source A",
            matching = false,
            existingGroup = group,
            result = TrackLocallyResult.TRACKED,
        )
        val calls = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(411.dp)) {
                    BatchRow(
                        row = tracked,
                        running = false,
                        sourceLabel = "Source A",
                        onChooseGroup = { calls += "choose" },
                        onInclude = { calls += "include" },
                        onFindOtherVersions = {},
                        onSkip = { calls += "skip" },
                        onChangeGroup = { calls += "move" },
                        onRemoveFromGroup = { calls += "remove" },
                    )
                }
            }
        }

        compose.onNodeWithText("Tracked").assertIsDisplayed()
        compose.onNodeWithText("Already in Wrong group").assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(listOf("move"), calls) }

        compose.onNodeWithContentDescription("Actions for Nano Machine").assertIsEnabled().performClick()
        compose.onNodeWithText("Skip").assertDoesNotExist()
        compose.onNodeWithText("Remove from group").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("move", "remove"), calls) }

        compose.onNodeWithContentDescription("Actions for Nano Machine").performClick()
        compose.onNodeWithText("Move to another group").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("move", "remove", "move"), calls) }
    }
}
