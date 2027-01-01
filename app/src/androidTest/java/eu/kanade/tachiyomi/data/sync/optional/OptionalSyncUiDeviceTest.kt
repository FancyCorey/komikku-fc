package eu.kanade.tachiyomi.data.sync.optional

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.more.settings.screen.data.TrackingSyncReviewPrompt
import exh.recs.SavedPageSaveDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OptionalSyncUiDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun confirmOnlyAfterExplicitReview() {
        var confirmed = false
        val preview = TrackingReview("demo", emptyList(), 0, 1, 1, true, listOf("+ Demo"))
        compose.setContent {
            MaterialTheme {
                TrackingSyncReviewPrompt(preview, true, false) { confirmed = true }
            }
        }
        compose.onNodeWithText("Review tracked manga sync").performClick()
        compose.onNodeWithText("Later").performClick()
        compose.runOnIdle { check(!confirmed) }
        compose.onNodeWithText("Review tracked manga sync").performClick()
        compose.onNodeWithText("Confirm and sync").performClick()
        compose.runOnIdle { check(confirmed) }
    }

    @Test
    fun confirmOnlyTheVisiblePicks() {
        val manga = SavedPick(1, "/demo", "A sample story", "Sample", "source")
        var saved = false
        compose.setContent {
            MaterialTheme {
                SavedPageSaveDialog(listOf(manga), false, {}, { saved = true })
            }
        }
        compose.onNodeWithText(manga.title).assertIsDisplayed()
        compose.runOnIdle { check(!saved) }
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { check(saved) }
    }
}
