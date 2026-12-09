package exh.recs.settings

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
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
import tachiyomi.domain.taste.model.RecommendationExposure

// KMK v0.9.0: Repeat history lists what clearing removes, with Clear per manga, Clear all and Undo
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h800dp-xxhdpi")
class RepeatHistoryComposeTest {

    @get:Rule
    val compose = createComposeRule()

    private val now = System.currentTimeMillis()
    private fun row(url: String, title: String?, count: Int, lower: Boolean) = RepeatHistoryScreenModel.Row(
        RecommendationExposure(1L, url, null, now - 60_000, now - 60_000, count),
        title,
        "Source A",
        null,
        lower,
    )

    @Test
    fun listsBothSectionsClearsOneAndOffersUndo() {
        val repeated = row("/a", "Nano Machine", 3, lower = true)
        val once = row("/b", null, 1, lower = false)
        val state = mutableStateOf(RepeatHistoryScreenModel.State(loading = false, rows = listOf(repeated, once)))
        val cleared = mutableListOf<String>()
        var clearedAll = false
        var undone: RepeatHistoryScreenModel.Cleared? = null
        compose.setContent {
            MaterialTheme {
                RepeatHistoryContent(
                    state = state.value,
                    onBack = {},
                    onClear = { cleared += it.exposure.url },
                    onClearAll = { clearedAll = true },
                    onUndo = { undone = it },
                    onCleared = {},
                )
            }
        }

        compose.onNodeWithText("May appear lower (1)").assertIsDisplayed()
        compose.onNodeWithText("Shown before (1)").assertIsDisplayed()
        compose.onNodeWithText("Nano Machine").assertIsDisplayed()
        compose.onNodeWithText("Unknown title").assertIsDisplayed()
        compose.onNodeWithText("Source A · Shown 3 times", substring = true).assertIsDisplayed()

        compose.onNodeWithContentDescription("Clear Nano Machine from repeat history").performClick()
        compose.onNodeWithText("Clear repeat history for “Nano Machine”?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), cleared) }
        compose.onNodeWithContentDescription("Clear Nano Machine from repeat history").performClick()
        compose.onNodeWithText("For You forgets that it showed this manga before.").assertIsDisplayed()
        compose.onNode(hasText("Clear") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle { assertEquals(listOf("/a"), cleared) }
        compose.onNodeWithText("Clear all").performClick()
        compose.onNodeWithText("Clear all repeat history?").assertIsDisplayed()
        compose.onNode(hasText("Clear") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle { assertEquals(true, clearedAll) }

        val removed = RepeatHistoryScreenModel.Cleared(listOf(repeated.exposure), "Nano Machine", 1)
        state.value = state.value.copy(rows = listOf(once), cleared = removed)
        compose.onNodeWithText("Cleared Nano Machine").assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        compose.runOnIdle { assertEquals(removed, undone) }
    }

    @Test
    fun emptyHistorySaysSo() {
        compose.setContent {
            MaterialTheme {
                RepeatHistoryContent(RepeatHistoryScreenModel.State(loading = false), {}, {}, {}, {}, {})
            }
        }
        compose.onNodeWithText("No repeat history yet. Manga that For You shows will be listed here.").assertIsDisplayed()
        compose.onNodeWithText("Clear all").assertDoesNotExist()
    }
}
