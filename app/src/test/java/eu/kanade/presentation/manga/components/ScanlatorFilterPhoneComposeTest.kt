package eu.kanade.presentation.manga.components

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.collections.immutable.persistentSetOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h420dp-mdpi", fontScale = 2f)
class ScanlatorFilterPhoneComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun bulkActionLeavesTheConfirmationRowAvailable() {
        val teams = persistentSetOf("Dawn Editions", "Ink Lantern", "Moonlit Pages", "Paper Bridge")
        var confirmed: Set<String>? = null
        compose.setContent {
            MaterialTheme {
                ScanlatorFilterDialog(
                    availableScanlators = teams,
                    excludedScanlators = persistentSetOf(),
                    onDismissRequest = {},
                    onConfirm = { confirmed = it },
                )
            }
        }
        val confirm = compose.onNodeWithText("OK").assertIsDisplayed()
        val cancel = compose.onNodeWithText("Cancel").assertIsDisplayed()
        assertEquals(cancel.getUnclippedBoundsInRoot().top, confirm.getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("Dawn Editions").assertIsDisplayed()
        compose.onNodeWithText("Select all").performClick()
        compose.onNodeWithText("Reset").performClick()
        compose.onNodeWithText("Select all").performClick()
        confirm.performClick()
        assertEquals(teams, confirmed)
    }
}
