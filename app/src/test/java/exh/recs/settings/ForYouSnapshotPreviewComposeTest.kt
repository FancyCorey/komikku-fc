package exh.recs.settings

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import exh.util.EvaluationModeFormatter
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h640dp-xxhdpi")
class ForYouSnapshotPreviewComposeTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun previewShowsTheEmptyHintAndMasksPreviouslySavedSourceNames() {
        val snapshot = mutableStateOf<RecommendationForYouPreviewSnapshot?>(null)
        val hideNames = mutableStateOf(false)
        composeTestRule.setContent {
            MaterialTheme {
                ForYouSnapshotPreviewDialog(snapshot.value, hideNames.value, onDismiss = {})
            }
        }

        composeTestRule.onNodeWithText("Refresh For You once to preview recent results here.").assertExists()

        val savedName = "Private snapshot source"
        val sourceId = 51L
        composeTestRule.runOnIdle {
            snapshot.value = RecommendationForYouPreviewSnapshot(
                capturedAt = 1L,
                rows = listOf(
                    RecommendationForYouPreviewRow(
                        rowKey = sourceId.toString(),
                        rowType = RecommendationForYouPreviewRowType.SOURCE,
                        title = savedName,
                        subtitle = "",
                        mangas = listOf(RecommendationForYouPreviewManga(1L, sourceId, "/manga", "Saved manga", null)),
                    ),
                ),
            )
        }
        composeTestRule.onNodeWithText(savedName).assertExists()
        composeTestRule.onNodeWithText("Saved manga").assertExists()

        composeTestRule.runOnIdle { hideNames.value = true }
        composeTestRule.onNodeWithText(savedName).assertDoesNotExist()
        composeTestRule.onNodeWithText(EvaluationModeFormatter.sourceLabel(sourceId)).assertExists()
        composeTestRule.onNodeWithText("Saved manga").assertExists()
    }
}
