package exh.recs.links

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "en-rUS-w320dp-h640dp-xhdpi",
    fontScale = 2f,
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BulkGroupSuggestionsScreenComposeTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun emptyScreenCentersItsMessageAndOffersNoGroupingActions() {
        compose.setContent {
            MaterialTheme {
                BulkGroupSuggestionsContent(
                    hasSuggestions = false,
                    outcome = null,
                    leftAlone = false,
                    selectedCount = 0,
                    working = false,
                    onApply = { error("Empty screen cannot apply suggestions") },
                ) {
                    item { Text("Suggestion row") }
                }
            }
        }

        assertEmpty()
        val message = compose.onNodeWithText(EMPTY).fetchSemanticsNode().boundsInRoot
        val viewport = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertEquals(viewport.center.x, message.center.x, 2f)
        assertEquals(viewport.center.y, message.center.y, 2f)
        captureEmptyScreen()
    }

    @Test
    fun populatedIntroAndApplyAreReplacedByEmptyStateWhileSuccessRemains() {
        applyLastSuggestion(failed = false, result = "Grouped 1.")
    }

    @Test
    fun partialResultAlsoRemainsVisibleWithNoSuggestions() {
        applyLastSuggestion(failed = true, result = "Grouped 1. Some titles could not be grouped.")
    }

    @Test
    fun savedLinksKeepTheirCountWhenSharingIsIncomplete() {
        val saved = LinkGroupMutationResult(succeeded = true, sharing = LinkGroupSharing.INCOMPLETE)
        val mixed = LibraryGroupingOutcome().record(saved, 1).record(LinkGroupMutationResult(false), 2)
        assertEquals(LibraryGroupingOutcome(1, failed = true, sharingIncomplete = true), mixed)
        applyLastSuggestion(failed = false, result = "Grouped 1.", incomplete = true)
    }

    private fun applyLastSuggestion(failed: Boolean, result: String, incomplete: Boolean = false) {
        val hasSuggestions = mutableStateOf(true)
        val working = mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                BulkGroupSuggestionsContent(
                    hasSuggestions = hasSuggestions.value,
                    outcome = if (hasSuggestions.value) null else LibraryGroupingOutcome(1, failed, incomplete),
                    leftAlone = false,
                    selectedCount = if (hasSuggestions.value) 1 else 0,
                    working = working.value,
                    onApply = { hasSuggestions.value = false },
                ) {
                    item { Text("Suggestion row") }
                }
            }
        }

        compose.onNodeWithText(INTRO).assertIsDisplayed()
        compose.onNodeWithText("Suggestion row").assertIsDisplayed()
        compose.onNodeWithText(EMPTY).assertDoesNotExist()
        val apply = compose.onNodeWithText("Add to groups (1)")
        apply.assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle { working.value = false }
        apply.assertIsEnabled().performClick()

        assertEmpty()
        compose.onNodeWithText(result).assertIsDisplayed()
        val sharingNotice = compose.onNodeWithText("Some sharing is incomplete. Open the group to retry.")
        if (incomplete) sharingNotice.assertIsDisplayed() else sharingNotice.assertDoesNotExist()
    }

    private fun assertEmpty() {
        compose.onNodeWithText(EMPTY).assertIsDisplayed()
        compose.onNodeWithText(INTRO).assertDoesNotExist()
        compose.onNodeWithText("Suggestion row").assertDoesNotExist()
        compose.onNodeWithText("Add to groups (", substring = true).assertDoesNotExist()
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    private fun captureEmptyScreen() = compose.runOnIdle {
        val window = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 && it.height > 0 }
        val bitmap = Bitmap.createBitmap(window.width, window.height, Bitmap.Config.ARGB_8888)
        window.draw(Canvas(bitmap))
        val directory = File("build/reports/roborazzi").apply { mkdirs() }
        File(directory, "bulk-group-suggestions-empty-320dp-large-text.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private companion object {
        const val EMPTY = "None of your library manga match a group by name."
        const val INTRO = "These library manga have the same or a similar name as one of your groups. Check the ones that belong, then add them."
    }
}
