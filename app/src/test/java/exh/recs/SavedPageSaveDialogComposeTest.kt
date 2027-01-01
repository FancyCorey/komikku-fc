package exh.recs

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.data.sync.optional.SavedPick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
class SavedPageSaveDialogComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun showsExactlyWhichPicksWillBeSavedBeforeConfirming() {
        var confirmations = 0
        compose.setContent {
            MaterialTheme {
                SavedPageSaveDialog(
                    picks = listOf(SavedPick(1, "/manga/lanterns", "Evening Lanterns", "Example Source", SAVED_PAGE_TOP_PICKS)),
                    evaluationMode = false,
                    onDismiss = {},
                    onConfirm = { confirmations++ },
                )
            }
        }

        compose.onNodeWithText("1 on-screen manga to save").assertIsDisplayed()
        compose.onNodeWithText("Evening Lanterns").assertIsDisplayed()
        compose.onNodeWithText("Example Source").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, confirmations) }
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertEquals(1, confirmations) }
    }
}
