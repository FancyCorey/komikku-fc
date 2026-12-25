package eu.kanade.presentation.history.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h640dp-xhdpi", fontScale = 2f)
class HistoryDownloadCardTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun cardOpensTheQueueAndOnlyShowsProgressForActiveWork() {
        var opened = 0
        val active = mutableStateOf(true)
        val fraction = mutableStateOf(0.4f)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(272.dp)) {
                    HistoryDownloadCard(
                        title = "Example manga",
                        cover = null,
                        statusLabel = if (active.value) "Downloading" else "Paused",
                        progress = if (active.value) ({ fraction.value }) else null,
                        onOpenQueue = { opened++ },
                    )
                }
            }
        }
        val card = compose.onNodeWithContentDescription("Download queue")
        val progress = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo), useUnmergedTree = true)
        card.assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Downloading", useUnmergedTree = true).assertIsDisplayed()
        progress.assertIsDisplayed()
        // KMK: The indicator reads the live fraction without rebuilding the card.
        compose.runOnIdle { fraction.value = 0.8f }
        val range = progress.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(0.8f, range.current, 0.001f)
        compose.runOnIdle {
            assertEquals(1, opened)
            active.value = false
        }
        compose.onNodeWithText("Paused", useUnmergedTree = true).assertIsDisplayed()
        progress.assertDoesNotExist()
    }
}
