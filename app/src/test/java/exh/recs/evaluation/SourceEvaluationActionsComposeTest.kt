package exh.recs.evaluation

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "en-rUS-w320dp-h640dp-xhdpi",
    fontScale = 2f,
)
class SourceEvaluationActionsComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun updateResultsKeepsItsExplanationBelowTheActionAtLargeTextSize() {
        val candidate = EvaluationCandidate(extension = mockk(), priorityRank = 0, savedSourceIds = setOf(1L))
        val model = mockk<SourceEvaluationScreenModel>()
        var state by mutableStateOf(readyState.copy(savedResultsCandidates = listOf(candidate)))
        var opens = 0
        compose.setContent {
            MaterialTheme {
                LazyColumn(Modifier.fillMaxSize()) {
                    sourceEvaluationUpdateItems(state, model, onShowUpdateResults = { opens++ })
                }
            }
        }

        val label = "Refresh suggestions"
        val summary = "Check extensions again so your suggestions stay current."
        assertWrappedDescriptionBelow(label, summary)
        compose.onNode(hasText(label) and hasText(summary)).assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, opens)
            state = readyState
        }

        val reason = "Nothing to refresh right now."
        assertWrappedDescriptionBelow(label, reason)
        compose.onNode(hasText(label) and hasText(reason)).assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun eligibleSavedResultsWrapAndTapDismissesBeforeDispatch() {
        val events = mutableListOf<String>()
        val candidate = EvaluationCandidate(extension = mockk(), priorityRank = 0, savedSourceIds = setOf(1L))
        showChooser(readyState.copy(savedResultsCandidates = listOf(candidate)), events)

        val label = "Recheck with my current ratings"
        val description = "Check 1 extension again with your current ratings."
        assertWrappedDescriptionBelow(label, description)
        compose.onNodeWithText("Close").assertIsDisplayed()
        compose.onNode(hasText(label) and hasText(description))
            .assertIsDisplayed()
            .assertIsEnabled()
            .performTouchInput { click() }

        compose.onNodeWithText("Close").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("dismiss", "reassess"), events) }
    }

    @Test
    fun emptySavedResultsExposeTheReasonAndIgnoreATap() {
        val events = mutableListOf<String>()
        showChooser(readyState, events)

        val reason = "No saved results match your filters."
        compose.onNodeWithText(reason, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Recheck with my current ratings") and hasText(reason))
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .performTouchInput { click() }

        compose.runOnIdle { assertEquals(emptyList<String>(), events) }
        compose.onNodeWithText("Close").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("dismiss"), events) }
    }

    @Test
    fun runAllAppearsForMoreThanOneBatchAndDispatchesATap() {
        var remaining by mutableIntStateOf(0)
        var requests = 0
        compose.setContent {
            MaterialTheme {
                LazyColumn(Modifier.fillMaxSize()) {
                    sourceEvaluationRunAllItem(remaining, installerReady = true, onClick = { requests++ })
                }
            }
        }

        val action = compose.onNodeWithText("Run all eligible sources")
        action.assertDoesNotExist()
        compose.runOnIdle { remaining = 203 }

        compose.onNodeWithText("203 extensions remaining.", substring = true).assertIsDisplayed()
        action.assertIsDisplayed().assertIsEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, requests) }
    }

    private fun assertWrappedDescriptionBelow(label: String, description: String) {
        val title = compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
        val detail = compose.onNodeWithText(description, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        val titleBounds = title.getUnclippedBoundsInRoot()
        val detailBounds = detail.getUnclippedBoundsInRoot()
        assertEquals(titleBounds.left, detailBounds.left)
        assertTrue(detailBounds.top >= titleBounds.bottom)

        val layouts = mutableListOf<TextLayoutResult>()
        detail.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue(layout.lineCount > 1)
        assertFalse(layout.hasVisualOverflow)
    }

    private fun showChooser(state: SourceEvaluationScreenModel.State, events: MutableList<String>) {
        val model = mockk<SourceEvaluationScreenModel>()
        every { model.reassessCurrentTaste() } answers { events += "reassess" }
        every { model.startReassessUpdated() } answers { events += "updated" }
        every { model.startOrContinueStaleReassessment() } answers { events += "stale" }
        every { model.restartStaleReassessment() } answers { events += "restart" }
        compose.setContent {
            MaterialTheme {
                var show by remember { mutableStateOf(false) }
                TextButton(onClick = { show = true }) { Text("Open chooser") }
                if (show) {
                    SourceEvaluationUpdateResultsDialog(
                        state,
                        model,
                        onDismiss = {
                            events += "dismiss"
                            show = false
                        },
                        onSetUpInstaller = { events += "setup" },
                    )
                }
            }
        }
        compose.onNodeWithText("Open chooser").performClick()
    }

    private fun showRefreshRow(
        state: SourceEvaluationScreenModel.State,
        rowOnly: Boolean = false,
        onOpen: () -> Unit = {},
    ) {
        val model = mockk<SourceEvaluationScreenModel>(relaxed = true)
        compose.setContent {
            MaterialTheme {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (rowOnly) {
                        sourceEvaluationRefreshRow(state, onShowUpdateResults = onOpen)
                    } else {
                        sourceEvaluationUpdateItems(state, model, onShowUpdateResults = onOpen)
                    }
                }
            }
        }
    }

    private fun candidate() = EvaluationCandidate(extension = mockk(), priorityRank = 0, savedSourceIds = setOf(1L))

    // KMK v0.9.2 -->
    @Test
    fun refreshStaysAvailableBelowTheReminderThreshold() {
        var opens = 0
        showRefreshRow(
            readyState.copy(savedResultsCandidates = listOf(candidate()), currentRatedCount = 59, reassessmentBaselineCount = 50),
        ) { opens++ }
        compose.onNodeWithText("Your ratings have changed since the last check. Suggestions may be out of date.").assertDoesNotExist()
        compose.onNode(hasText("Refresh suggestions") and hasText("Check extensions again so your suggestions stay current."))
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun theReminderAppearsAtTheProportionalThresholdWithoutACount() {
        showRefreshRow(
            readyState.copy(savedResultsCandidates = listOf(candidate()), currentRatedCount = 60, reassessmentBaselineCount = 50),
        )
        compose.onNode(hasText("Refresh suggestions") and hasText("Your ratings have changed since the last check. Suggestions may be out of date.")).assertIsEnabled()
        compose.onNodeWithText("10", substring = true).assertDoesNotExist()
    }

    @Test
    fun anUpdatedExtensionAloneKeepsRefreshAvailableAndCountsExtensions() {
        val events = mutableListOf<String>()
        showChooser(readyState.copy(updatedEvaluatedExtensionCount = 2), events)
        compose.onNode(hasText("Check newer extension versions") and hasText("2 checked extensions have newer versions available."))
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle { assertEquals(listOf("dismiss", "updated"), events) }
    }

    @Test
    fun aPausedBatchContinuesOrStartsOver() {
        val events = mutableListOf<String>()
        showChooser(
            readyState.copy(staleCandidates = listOf(candidate()), canContinueStale = true, remainingStaleCandidateCount = 3),
            events,
        )
        compose.onNode(hasText("Continue checking outdated results") and hasText("3 extensions left to check."))
            .assertIsEnabled()
        compose.onNodeWithText("Start over").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("dismiss", "restart"), events) }
    }

    @Test
    fun theDialogSaysWhereResultsAppearAndThatInstallsAreTemporary() {
        showChooser(readyState.copy(savedResultsCandidates = listOf(candidate())), mutableListOf())
        compose.onNodeWithText("See results in Check new sources. Your suggestions may change.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Checks install extensions temporarily. Android may ask you to confirm removal.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun anInstallerThatIsNotReadyOffersSetUpAndBlocksTheChoices() {
        val events = mutableListOf<String>()
        val notReady = readyState.copy(
            savedResultsCandidates = listOf(candidate()),
            installerPolicy = readyState.installerPolicy!!.copy(readiness = SourceEvaluationInstallerPolicy.InstallerReadiness.UNAVAILABLE),
        )
        showChooser(notReady, events)
        compose.onNodeWithText("Installer: Private (recommended)").assertIsDisplayed()
        compose.onNode(hasText("Recheck with my current ratings") and hasText("Check 1 extension again with your current ratings."))
            .assertIsNotEnabled()
        compose.onNodeWithText("Set up installer").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("dismiss", "setup"), events) }
    }

    @Test
    fun theLeftoverNoticeKeepsTheNamePrivateAndHidesItsButtonWhileACheckRuns() {
        val model = mockk<SourceEvaluationScreenModel>(relaxed = true)
        var state by mutableStateOf(readyState.copy(leftoverPkgName = "com.example.leftover"))
        compose.setContent {
            MaterialTheme {
                LazyColumn(Modifier.fillMaxSize()) { sourceEvaluationLeftoverItem(state, model) }
            }
        }
        compose.onNodeWithText("An extension from a check may still be installed.").assertIsDisplayed()
        compose.onNodeWithText("com.example.leftover", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Request uninstall").assertIsDisplayed().performClick()
        compose.runOnIdle {
            io.mockk.verify(exactly = 1) { model.dismissLeftoverExtension() }
            state = state.copy(queueState = SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Running))
        }
        compose.onNodeWithText("Request uninstall").assertDoesNotExist()
        compose.onNodeWithText("Wait for the check to finish before uninstalling.", substring = true).assertIsDisplayed()
    }

    @Test
    fun refreshSaysWhenItComesBackWhileACheckRuns() {
        var opens = 0
        val running = readyState.copy(
            savedResultsCandidates = listOf(candidate()),
            queueState = SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Running),
        )
        assertEquals(RefreshSuggestionsRowState.RUNNING, refreshSuggestionsRowState(running))
        // Only the row: the progress card below it reads app preferences this test doesn't provide.
        showRefreshRow(running, onOpen = { opens++ }, rowOnly = true)
        compose.onNode(hasText("Refresh suggestions") and hasText("Available when the current check ends."))
            .assertIsNotEnabled()
            .performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, opens) }
    }

    @Test
    fun theFinishedOutdatedNoticeCanBeDismissed() {
        val model = mockk<SourceEvaluationScreenModel>(relaxed = true)
        val finished = readyState.copy(
            continuationCursorStale = SourceEvaluationCursor("f", lastCandidateKey = "k", completedCandidateKeys = setOf("k"), updatedAt = 1L),
        )
        compose.setContent {
            MaterialTheme {
                LazyColumn(Modifier.fillMaxSize()) { sourceEvaluationUpdateItems(finished, model, onShowUpdateResults = {}) }
            }
        }
        compose.onNodeWithText("Finished checking outdated results.").assertIsDisplayed()
        compose.onNodeWithText("Dismiss").performClick()
        compose.runOnIdle { io.mockk.verify(exactly = 1) { model.dismissStaleCompletion() } }
    }

    @Test
    fun theInstallerSectionStaysAsALandingSpotWhileACheckRuns() {
        val model = mockk<SourceEvaluationScreenModel>(relaxed = true)
        val running = readyState.copy(queueState = SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Running))
        compose.setContent {
            MaterialTheme {
                LazyColumn(Modifier.fillMaxSize()) { sourceEvaluationInstallerItems(running, model) }
            }
        }
        compose.onNodeWithText("How checks install extensions").assertIsDisplayed()
        compose.onNodeWithText("Wait for the check to finish before changing the installer.").assertIsDisplayed()
        assertEquals(listOf("installer_header", "installer_busy"), sourceEvaluationInstallerKeys(running))
    }

    @Test
    fun aOneRunInstallerIsLabelledForTheNextCheckOnly() {
        val model = mockk<SourceEvaluationScreenModel>(relaxed = true)
        val shizuku = SourceEvaluationInstallerPolicy.InstallerMode.SHIZUKU
        val oneRun = readyState.copy(
            options = readyState.options.copy(installerMode = shizuku),
            oneRunInstallerMode = shizuku,
        )
        compose.setContent {
            MaterialTheme {
                LazyColumn(Modifier.fillMaxSize()) { sourceEvaluationInstallerItems(oneRun, model) }
            }
        }
        compose.onNodeWithText("Installer for the next check: Shizuku").assertIsDisplayed()
    }
    // KMK <--

    private val readyState = SourceEvaluationScreenModel.State(
        isLoadingCandidates = false,
        installerPolicy = SourceEvaluationInstallerPolicy.PolicyResult(
            readiness = SourceEvaluationInstallerPolicy.InstallerReadiness.READY,
            maxRecommendedBatchSize = 100,
            requiresPromptWarning = false,
            cleanupIsSilent = true,
            messageKey = null,
        ),
    )
}
