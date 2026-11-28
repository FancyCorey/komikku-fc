package exh.recs

import android.app.Application
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import exh.recs.components.RecommendsScreen as RecommendationContent

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
class ExtensionSearchToggleTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun labeledSwitchInLightTheme() = verifyToggle(lightColorScheme())

    @Test
    fun labeledSwitchInDarkTheme() = verifyToggle(darkColorScheme())

    private fun verifyToggle(scheme: ColorScheme) {
        val checked = mutableStateOf(false)
        val changes = mutableListOf<Boolean>()
        val title = "Similar to Fixture Shared Work"
        val label = "Search installed sources"
        compose.setContent {
            MaterialTheme(colorScheme = scheme) {
                RecommendationContent(
                    title = title,
                    state = RecommendsScreenModel.State(loadFinished = true),
                    navigateUp = {},
                    onRetry = {},
                    broaderBrowse = false,
                    getManga = { rememberUpdatedState(it) },
                    onClickSource = {},
                    onClickItem = {},
                    onLongClickItem = {},
                    extensionSearchEnabled = checked.value,
                    onExtensionSearchChange = {
                        changes += it
                        checked.value = it
                    },
                )
            }
        }

        val switch = compose.onNodeWithText(label)
        switch.assertIsDisplayed().assertIsOff()
        assertEquals(Role.Switch, switch.fetchSemanticsNode().config[SemanticsProperties.Role])
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)).assertCountEquals(1)
        val titleBounds = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot
        assertTrue("The switch should be below the title", switch.fetchSemanticsNode().boundsInRoot.top >= titleBounds.bottom)

        compose.onNodeWithText(label, useUnmergedTree = true).performTouchInput { click() }
        switch.assertIsOn().performClick().assertIsOff()
        compose.runOnIdle { assertEquals(listOf(true, false), changes) }
    }
}
