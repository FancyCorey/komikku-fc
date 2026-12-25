package exh.recs

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// KMK v0.9.0: the For You note names the group each manga joined, and tapping a name opens that group
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w320dp-h640dp-xxhdpi", fontScale = 2f)
class AutoGroupedNoticeComposeTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun groupNameOpensItsGroupAndAcknowledgesTheNotice() {
        val opened = mutableListOf<String>()
        val acknowledged = mutableListOf<Set<String>>()
        val joined = mutableStateOf(
            listOf(BrowsePersonalRecommendationsScreenModel.AutoGrouped("Nano Machine", "e2", "group-2")),
        )
        compose.setContent {
            MaterialTheme {
                AutoGroupedNotice(
                    joined = joined.value,
                    modifier = Modifier,
                    onUndo = {},
                    onDismiss = { ids ->
                        acknowledged += ids
                        joined.value = joined.value.filterNot { it.entryId in ids }
                    },
                    onOpenGroup = { opened += it },
                )
            }
        }

        compose.onNode(hasText("Added to Nano Machine") and hasClickAction()).performClick()
        compose.runOnIdle {
            assertEquals(listOf("group-2"), opened)
            assertEquals(listOf(setOf("e2")), acknowledged)
        }
        // Back to For You: the reviewed notice stays dismissed.
        compose.onNodeWithText("Added to Nano Machine").assertDoesNotExist()
    }

    @Test
    fun closeDismissesTheNotice() {
        val joined = mutableStateOf(
            listOf(BrowsePersonalRecommendationsScreenModel.AutoGrouped("Nano Machine", "e2", "group-2")),
        )
        compose.setContent {
            MaterialTheme {
                AutoGroupedNotice(
                    joined = joined.value,
                    modifier = Modifier,
                    onUndo = {},
                    onDismiss = { joined.value = emptyList() },
                    onOpenGroup = {},
                )
            }
        }

        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Added to Nano Machine").assertDoesNotExist()
    }

    // KMK v0.9.0: See all opens every manga that joined on the bulk tracking page, where a wrong group can be changed
    @Test
    fun seeAllOpensEveryJoinedMangaAndDismissesTheReviewedNoticeOnReturn() {
        val joined = mutableStateOf(
            (1..10).map {
                BrowsePersonalRecommendationsScreenModel.AutoGrouped("Title $it", "e$it", "group-$it", mangaId = it.toLong())
            },
        )
        val showingResults = mutableStateOf(false)
        var seeAll: List<Long>? = null
        compose.setContent {
            MaterialTheme {
                if (!showingResults.value) {
                    AutoGroupedNotice(
                        joined = joined.value,
                        modifier = Modifier,
                        onUndo = {},
                        onDismiss = { acknowledged ->
                            joined.value = joined.value.filterNot { it.entryId in acknowledged }
                        },
                        onOpenGroup = {},
                        onSeeAll = {
                            seeAll = it
                            showingResults.value = true
                        },
                    )
                }
            }
        }
        compose.onNodeWithText("10 manga joined their groups").assertIsDisplayed()
        compose.onNodeWithText("Added to Title 1").assertDoesNotExist()
        compose.onNodeWithText("See all").performClick()
        compose.runOnIdle {
            assertEquals((1L..10L).toList(), seeAll)
            showingResults.value = false
        }
        compose.onNodeWithText("See all").assertDoesNotExist()

        compose.runOnIdle {
            joined.value = listOf(BrowsePersonalRecommendationsScreenModel.AutoGrouped("Later title", "later", "later", mangaId = 11L))
        }
        compose.onNodeWithText("Added to Later title").assertIsDisplayed()
        compose.onNodeWithText("See all").assertIsDisplayed()
    }

    @Test
    fun selectionTemporarilyHidesTheNoticeAndRecoveryKeepsItsControlsDisabled() {
        val visible = mutableStateOf(true)
        val joined = listOf(BrowsePersonalRecommendationsScreenModel.AutoGrouped("Nano Machine", "e1", recoveryPending = true))
        compose.setContent {
            MaterialTheme {
                AutoGroupedNotice(
                    joined = joined,
                    modifier = Modifier,
                    visible = visible.value,
                    undoInProgress = true,
                    onUndo = {},
                    onDismiss = {},
                    onOpenGroup = {},
                )
            }
        }
        compose.onNodeWithText("Finish restoring groups").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithContentDescription("Close").assertIsNotEnabled()
        compose.runOnIdle { visible.value = false }
        compose.onNodeWithText("Finish restoring groups").assertDoesNotExist()
        compose.runOnIdle { visible.value = true }
        compose.onNodeWithText("Finish restoring groups").assertIsDisplayed()
    }

    @Test
    fun expiredJoinsKeepTheirTextButDisableActionsDuringExit() {
        val joined = mutableStateOf(
            listOf(BrowsePersonalRecommendationsScreenModel.AutoGrouped("Nano Machine", "e2", "group-2")),
        )
        compose.setContent {
            MaterialTheme {
                AutoGroupedNotice(
                    joined = joined.value,
                    modifier = Modifier,
                    onUndo = {},
                    onDismiss = { error("Expiry is not a manual dismissal") },
                    onOpenGroup = {},
                )
            }
        }
        compose.onNodeWithText("Undo").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { joined.value = emptyList() }
            // Give Robolectric a traversal between frames so the state change reaches Compose.
            repeat(4) {
                compose.mainClock.advanceTimeByFrame()
                compose.waitForIdle()
            }
            compose.onNodeWithText("Added to Nano Machine").assertIsNotEnabled()
            compose.onNodeWithText("Undo").assertIsNotEnabled()
            compose.onNodeWithContentDescription("Close").assertIsNotEnabled()
            compose.mainClock.advanceTimeBy(200)
            compose.onNodeWithText("Undo").assertDoesNotExist()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun closingRecoveryLeavesNewerJoinsAvailableForReview() {
        val joined = mutableStateOf(
            listOf(
                BrowsePersonalRecommendationsScreenModel.AutoGrouped("Pending", "e1", recoveryPending = true),
                BrowsePersonalRecommendationsScreenModel.AutoGrouped("Later", "e2", "group-2", mangaId = 2L),
            ),
        )
        compose.setContent {
            MaterialTheme {
                AutoGroupedNotice(
                    joined = joined.value,
                    modifier = Modifier,
                    onUndo = {},
                    onDismiss = { ids -> joined.value = joined.value.filterNot { it.entryId in ids } },
                    onOpenGroup = {},
                )
            }
        }
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Added to Later").assertIsDisplayed()
        compose.onNodeWithText("Undo").assertIsDisplayed()
        compose.onNodeWithText("See all").assertIsDisplayed()
    }

    @Test
    fun pendingRecoveryRetriesWithoutAcknowledgingTheOtherJoins() {
        val joined = listOf(
            BrowsePersonalRecommendationsScreenModel.AutoGrouped("Pending", "e1", recoveryPending = true),
            BrowsePersonalRecommendationsScreenModel.AutoGrouped("Later", "e2", "group-2", mangaId = 2L),
        )
        var retries = 0
        compose.setContent {
            MaterialTheme {
                AutoGroupedNotice(
                    joined = joined,
                    modifier = Modifier,
                    onUndo = { retries++ },
                    onDismiss = { error("Retry must not acknowledge joins") },
                    onOpenGroup = {},
                )
            }
        }
        compose.onNodeWithText("See all").assertDoesNotExist()
        compose.onNodeWithText("Added to Later").assertDoesNotExist()
        compose.onNodeWithText("Finish restoring groups").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun seeAllIsOfferedForAFewJoinsToo() {
        val joined = listOf(BrowsePersonalRecommendationsScreenModel.AutoGrouped("Nano Machine", "e1", "group-1", mangaId = 7L))
        var seeAll: List<Long>? = null
        compose.setContent {
            MaterialTheme {
                AutoGroupedNotice(joined = joined, modifier = Modifier, onUndo = {}, onDismiss = {}, onOpenGroup = {}, onSeeAll = { seeAll = it })
            }
        }
        compose.onNodeWithText("and", substring = true).assertDoesNotExist()
        compose.onNodeWithText("See all").performClick()
        compose.runOnIdle { assertEquals(listOf(7L), seeAll) }
    }
}
