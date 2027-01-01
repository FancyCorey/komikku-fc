package eu.kanade.tachiyomi.data.sync.optional

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.more.settings.screen.data.TrackingSyncReviewPrompt
import exh.recs.SavedPageSaveDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR

@RunWith(AndroidJUnit4::class)
class OptionalSyncUiDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<Context>()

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
        compose.onNodeWithText(app.stringResource(KMR.strings.sync_tracking_review_open)).performClick()
        compose.onNodeWithText(app.stringResource(KMR.strings.sync_tracking_review_later)).performClick()
        compose.runOnIdle { check(!confirmed) }
        compose.onNodeWithText(app.stringResource(KMR.strings.sync_tracking_review_open)).performClick()
        compose.onNodeWithText(app.stringResource(KMR.strings.sync_tracking_review_confirm)).performClick()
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
        compose.onNodeWithText(app.stringResource(MR.strings.action_save)).performClick()
        compose.runOnIdle { check(saved) }
    }
}
