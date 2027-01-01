package eu.kanade.presentation.more.settings.screen.data

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.data.sync.optional.Pick
import eu.kanade.tachiyomi.data.sync.optional.TrackingChoice
import eu.kanade.tachiyomi.data.sync.optional.TrackingReview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
class TrackingSyncReviewPromptComposeTest {

    @get:Rule
    val compose = createComposeRule()

    private val enabled = mutableStateOf(true)
    private val confirmations = mutableListOf<Map<String, Pick>>()

    @Test
    fun firstPreviewCanBeDeferredAndConfirmedWithoutConflicts() {
        show(review(first = true).copy(preview = listOf("Add Evening Lanterns from the synced copy")))

        compose.onNodeWithText("Preview first tracked manga sync").assertIsDisplayed()
        compose.onNodeWithText("After syncing: 3").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Add Evening Lanterns from the synced copy").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Later").performClick()
        compose.runOnIdle { assertTrue(confirmations.isEmpty()) }

        openReview()
        compose.onNodeWithText("Confirm and sync").performClick()
        compose.runOnIdle { assertEquals(listOf(emptyMap<String, Pick>()), confirmations) }
    }

    @Test
    fun approvedReviewOffersManualSyncWithoutConfirmingAgain() {
        var syncRequests = 0
        compose.setContent {
            MaterialTheme {
                TrackingSyncApproved(enabled = enabled.value, onSyncNow = { syncRequests++ })
            }
        }

        compose.onNodeWithText("Review confirmed. Your changes are waiting to sync.").assertIsDisplayed()
        compose.onNodeWithText("Sync now").performClick()
        compose.runOnIdle {
            assertEquals(1, syncRequests)
            enabled.value = false
        }
        compose.onNodeWithText("Sync now").assertIsNotEnabled()
    }

    @Test
    @Config(fontScale = 2f)
    fun everyConflictNeedsAnExplicitChoiceAndLaterKeepsTheDraft() {
        show(
            review(
                first = false,
                conflicts = listOf(
                    TrackingChoice("one", "Evening Lanterns", "Chapter 42", "Chapter 31"),
                    TrackingChoice("two", "Northbound", "Stopped tracking", "Chapter 18"),
                ),
            ),
        )

        val confirm = compose.onNodeWithText("Confirm and sync")
        confirm.assertIsNotEnabled()
        compose.onNodeWithText("Chapter 42").performScrollTo().performClick().assertIsSelected()
        confirm.assertIsNotEnabled()
        compose.onNodeWithText("Later").performClick()
        compose.runOnIdle { assertTrue(confirmations.isEmpty()) }

        openReview()
        compose.onNodeWithText("Chapter 42").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Chapter 18").performScrollTo().performClick().assertIsSelected()
        confirm.performClick()
        compose.runOnIdle {
            assertEquals(listOf(mapOf("one" to Pick.LOCAL, "two" to Pick.REMOTE)), confirmations)
        }
    }

    @Test
    fun anOpenReviewCannotBeConfirmedWithTrackingSyncOff() {
        enabled.value = false
        show(review(first = true))

        compose.onNodeWithText("Confirm and sync").assertIsNotEnabled()
        compose.onNodeWithText("Turn on Tracked manga to apply this review.").performScrollTo().assertIsDisplayed()
    }

    private fun show(review: TrackingReview) {
        compose.setContent {
            MaterialTheme {
                TrackingSyncReviewPrompt(
                    review = review,
                    trackedMangaEnabled = enabled.value,
                    applying = false,
                    onConfirm = { confirmations += it },
                )
            }
        }
        openReview()
    }

    private fun openReview() = compose.onNodeWithText("Review tracked manga sync").performClick()

    private fun review(first: Boolean, conflicts: List<TrackingChoice> = emptyList()) = TrackingReview(
        token = "review",
        conflicts = conflicts,
        localCount = 2,
        remoteCount = 1,
        resultCount = 3,
        first = first,
    )
}
