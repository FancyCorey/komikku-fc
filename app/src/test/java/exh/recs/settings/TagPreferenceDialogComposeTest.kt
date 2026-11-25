package exh.recs.settings

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.taste.model.TagPreference

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-w320dp-h640dp-xhdpi")
class TagPreferenceDialogComposeTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun failedAddKeepsTheDraftAvailableForRetry() {
        val failed = mutableStateOf(false)
        var submitted = ""
        composeTestRule.setContent {
            MaterialTheme {
                TagPreferenceDialog(
                    initialName = "",
                    initialPreference = TagPreference.PREFER,
                    saveFailed = failed.value,
                    onDismiss = {},
                    onConfirm = { name, _ ->
                        submitted = name
                        failed.value = true
                    },
                )
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Historical")
        composeTestRule.onNodeWithText("OK").performClick()
        composeTestRule.onNodeWithText("Couldn’t save this tag preference. Try again.").assertExists()
        composeTestRule.onNodeWithText("Historical").assertExists()
        composeTestRule.runOnIdle { assertEquals("Historical", submitted) }
    }

    @Test
    fun editingAtLargeTextKeepsTheTagIdentityAndCanSelectBlock() {
        var saved: Pair<String, TagPreference>? = null
        composeTestRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.8f)) {
                MaterialTheme {
                    TagPreferenceDialog(
                        initialName = "Science Fiction",
                        initialPreference = TagPreference.PREFER,
                        editing = true,
                        onDismiss = {},
                        onConfirm = { name, preference -> saved = name to preference },
                    )
                }
            }
        }

        composeTestRule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        composeTestRule.onNodeWithText("Block").performScrollTo().performClick()
        composeTestRule.onNodeWithText("OK").performClick()
        composeTestRule.runOnIdle {
            assertEquals("Science Fiction" to TagPreference.BLOCK, saved)
        }
    }
}
