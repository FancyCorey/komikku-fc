package eu.kanade.tachiyomi.ui.manga

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MangaDetailsLoadingTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun savedTitleIsVisibleWhileDetailsLoad() {
        compose.setContent {
            MaterialTheme {
                MangaDetailsLoading("Saved library title", navigateUp = {})
            }
        }

        compose.onNodeWithText("Saved library title").assertIsDisplayed()
    }

    @Test
    fun waitingForTheTitleUsesTheSameDelay() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MangaDetailsLoading(null, showProgress = rememberMangaLoadingVisibility().value) {}
        }
        val indicator = androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(
            androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo,
        )
        compose.mainClock.advanceTimeBy(MANGA_DETAILS_LOADING_DELAY_MS / 2)
        compose.onRoot().assertWidthIsEqualTo(360.dp).assertHeightIsEqualTo(640.dp)
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        compose.onAllNodes(indicator).assertCountEquals(0)
        compose.mainClock.advanceTimeBy(MANGA_DETAILS_LOADING_DELAY_MS)
        compose.onAllNodes(indicator).assertCountEquals(1)
    }

    @Test
    fun savedTitleAndBackAreAvailableBeforeTheSpinner() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme {
                MangaDetailsLoading("Saved library title", showProgress = rememberMangaLoadingVisibility().value) {}
            }
        }
        compose.mainClock.advanceTimeBy(MANGA_DETAILS_LOADING_DELAY_MS / 2)
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        compose.onNodeWithText("Saved library title").assertIsDisplayed()
    }

    @Test
    fun failedInitialLoadOffersRetryAfterTheSpinnerDelay() {
        var retried = false
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme {
                MangaDetailsLoading(
                    title = null,
                    showProgress = rememberMangaLoadingVisibility().value,
                    onRetry = { retried = true },
                    navigateUp = {},
                )
            }
        }

        compose.mainClock.advanceTimeBy(MANGA_DETAILS_LOADING_DELAY_MS)
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(MANGA_RETRY_DELAY_MS)
        compose.onNodeWithText("Retry").assertIsDisplayed().performClick()
        assertTrue(retried)
    }
}
