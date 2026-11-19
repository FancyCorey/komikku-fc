package eu.kanade.presentation.more.settings.screen.about

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import exh.recs.KmkRecsReleaseNotes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "w320dp-h600dp")
class KmkRecsWhatsNewDialogComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun completedUpdateShowsBothActionsAtLargerTextSize() {
        val actions = mutableListOf<String>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.5f)) {
                MaterialTheme {
                    KmkRecsWhatsNewDialog(
                        onDismissRequest = { actions.add("dismiss") },
                        onOpenWhatsNew = { actions.add("notes") },
                    )
                }
            }
        }

        compose.onNodeWithText("Updated to ${KmkRecsReleaseNotes.DISPLAY_VERSION_NAME}").assertIsDisplayed()
        compose.onNodeWithText("See what changed in this version.").assertIsDisplayed()
        compose.onNodeWithText("What's new").assertIsDisplayed().performClick()
        compose.onNodeWithTag(KMK_RECS_WHATS_NEW_DIALOG_CONFIRM_BUTTON_TEST_TAG).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("notes", "dismiss"), actions) }
    }
}
