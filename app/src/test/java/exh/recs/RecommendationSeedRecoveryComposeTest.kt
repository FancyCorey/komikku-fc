package exh.recs

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import exh.recs.components.RecommendsScreen as RecommendationContent

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-w320dp-h640dp-xhdpi")
class RecommendationSeedRecoveryComposeTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun missingMangaExplainsRecoveryAndRetryRuns() {
        var retryCount = 0
        composeTestRule.setContent {
            MaterialTheme {
                RecommendationContent(
                    title = "Recommendations",
                    state = RecommendsScreenModel.State(seedProblem = RecommendsScreenModel.SeedProblem.Missing),
                    navigateUp = {},
                    onRetry = { retryCount++ },
                    broaderBrowse = true,
                    getManga = { rememberUpdatedState(it) },
                    onClickSource = {},
                    onClickItem = {},
                    onLongClickItem = {},
                )
            }
        }

        composeTestRule.onNodeWithText("This manga is no longer available on this device.", substring = true).assertExists()
        composeTestRule.onNodeWithText("Retry").performClick()
        composeTestRule.runOnIdle { assertEquals(1, retryCount) }
    }
}
