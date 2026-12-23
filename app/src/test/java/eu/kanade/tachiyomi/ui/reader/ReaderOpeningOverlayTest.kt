package eu.kanade.tachiyomi.ui.reader

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h640dp")
class ReaderOpeningOverlayTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun loadingShowsLoadingAndTapsTheMenusAndAFailureCanRetryCompareOrLeave() {
        val failure = mutableStateOf<ReaderInitialChapterLoadFailurePolicy.Category?>(null)
        val choices = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                ReaderOpeningOverlay(
                    failure = failure.value,
                    retry = { choices.add("retry") },
                    alternate = { choices.add("compare") },
                    back = { choices.add("back") },
                    onTap = { choices.add("menus") },
                )
            }
        }
        // Loading shows Loading, not a Back button; system Back still leaves. A tap toggles the reader menus.
        compose.onNodeWithText("Loading…").assertIsDisplayed().performClick()
        compose.onNodeWithText("Back").assertDoesNotExist()
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.runOnIdle { failure.value = ReaderInitialChapterLoadFailurePolicy.Category.OFFLINE }
        compose.onNodeWithText("Loading…").assertDoesNotExist()
        compose.onNodeWithText("Retry").assertIsDisplayed().performClick()
        compose.onNodeWithText("Try another source").assertIsDisplayed().performClick()
        compose.onNodeWithText("Back").assertIsDisplayed().performClick()
        assertEquals(listOf("menus", "retry", "compare", "back"), choices)
    }

    @Test
    fun unavailableOcrTargetCannotSwitchToAnotherEdition() {
        compose.setContent {
            MaterialTheme {
                ReaderOpeningOverlay(ReaderInitialChapterLoadFailurePolicy.Category.OCR, {}, null, {})
            }
        }
        compose.onNodeWithText("Try another source").assertDoesNotExist()
        compose.onNodeWithText("Back").assertIsDisplayed()
    }
}
