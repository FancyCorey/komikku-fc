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
    fun eligibleSavedResultsWrapAndTapDismissesBeforeDispatch() {
        val events = mutableListOf<String>()
        val candidate = EvaluationCandidate(extension = mockk(), priorityRank = 0, savedSourceIds = setOf(1L))
        showChooser(readyState.copy(savedResultsCandidates = listOf(candidate)), events)

        val description = "1 eligible extension. Recheck its saved results using your current ratings."
        val detail = compose.onNodeWithText(description, useUnmergedTree = true)
        detail.performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        detail.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue(layout.lineCount > 1)
        assertFalse(layout.hasVisualOverflow)
        compose.onNodeWithText("Close").assertIsDisplayed()
        compose.onNode(hasText("Reassess using current tastes") and hasText(description))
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

        val reason = "No saved results match the current eligibility settings."
        compose.onNodeWithText(reason, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Reassess using current tastes") and hasText(reason))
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

    private fun showChooser(state: SourceEvaluationScreenModel.State, events: MutableList<String>) {
        val model = mockk<SourceEvaluationScreenModel>()
        every { model.reassessCurrentTaste() } answers { events += "reassess" }
        compose.setContent {
            MaterialTheme {
                var show by remember { mutableStateOf(false) }
                TextButton(onClick = { show = true }) { Text("Open chooser") }
                if (show) {
                    SourceEvaluationUpdateResultsDialog(state, model) {
                        events += "dismiss"
                        show = false
                    }
                }
            }
        }
        compose.onNodeWithText("Open chooser").performClick()
    }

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
