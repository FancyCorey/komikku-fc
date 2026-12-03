package exh.recs.links

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GroupAddedNoticeComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun narrowNoticeKeepsBothActionsReachableAndRemovesStaleRetry() {
        val actions = mutableListOf<String>()
        val busy = mutableStateOf(false)
        val changed = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                Box(Modifier.width(180.dp)) {
                    GroupAddedNotice(
                        groupLabel = "A long group name",
                        undoResult = null,
                        enabled = !busy.value,
                        onUndo = { actions += "undo" },
                        setupIncomplete = !changed.value,
                        membershipChanged = changed.value,
                        onRetrySetup = { actions += "retry" },
                    )
                }
            }
        }

        compose.onNodeWithText("Retry to finish setting up tracking", substring = true).assertIsDisplayed()
        val retry = compose.onNodeWithText("Retry setup").assertIsDisplayed()
        val undo = compose.onNodeWithText("Undo").assertIsDisplayed()
        assertTrue(undo.fetchSemanticsNode().boundsInRoot.top >= retry.fetchSemanticsNode().boundsInRoot.bottom)
        retry.performClick()
        undo.performClick()
        assertEquals(listOf("retry", "undo"), actions)

        compose.runOnIdle { busy.value = true }
        retry.assertIsNotEnabled()
        undo.assertIsNotEnabled()
        compose.runOnIdle {
            busy.value = false
            changed.value = true
        }
        retry.assertDoesNotExist()
        undo.assertIsDisplayed()
    }
}
