package eu.kanade.presentation.util

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.navigator.Navigator
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.PreferenceScreen
import eu.kanade.presentation.more.settings.screen.SearchableSettings
import eu.kanade.presentation.more.settings.widget.softFlash
import eu.kanade.tachiyomi.ui.setting.showSettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** Settings pages are single objects, so the same one can be open inside Settings and on its own. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h800dp")
class SamePageTwiceComposeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navigator: Navigator

    @Test
    fun aNotificationOpensThePageThatSettingsIsAlreadyShowing() {
        show()
        compose.runOnUiThread { navigator.push(Settings()) }
        compose.waitForIdle()
        repeat(2) {
            openFromNotification()
            compose.waitForIdle()
            compose.onNodeWithTag("data").assertIsDisplayed()
            assertEquals(2, navigator.size)
        }
    }

    @Test
    fun settingsReopensOnTheSamePageWhileTheOldOneIsClosing() {
        show()
        compose.runOnUiThread { navigator.push(Settings()) }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { navigator.pop() }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnUiThread { navigator.push(Settings()) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag("data").assertIsDisplayed()
    }

    @Test
    fun aPageKeepsItsPlaceUnderAnotherPage() {
        show()
        compose.runOnUiThread { navigator.push(Data) }
        compose.waitForIdle()
        compose.runOnUiThread { count = count + 5 }
        compose.waitForIdle()
        compose.runOnUiThread { navigator.push(Home()) }
        compose.waitForIdle()
        compose.runOnUiThread { navigator.pop() }
        compose.waitForIdle()
        compose.onNodeWithTag("data").assertTextEquals("5")
    }

    @Test
    fun aNotificationReturnsToAPageThatIsAlreadyOpen() {
        show()
        compose.runOnUiThread { navigator.showSettingsPage(Data) }
        compose.waitForIdle()
        compose.runOnUiThread { navigator.push(Home()) }
        compose.waitForIdle()
        compose.runOnUiThread { navigator.showSettingsPage(Data) }
        compose.waitForIdle()
        compose.onNodeWithTag("data").assertIsDisplayed()
        assertEquals("the page under the other one is used, not a second copy", 2, navigator.size)

        compose.runOnUiThread { count = 5 }
        repeat(2) {
            compose.runOnUiThread { navigator.showSettingsPage(Data) }
            compose.waitForIdle()
            compose.onNodeWithTag("data").assertTextEquals("5")
            assertEquals(2, navigator.size)
        }
    }

    @Test
    fun anOpenPageScrollsToTheHighlightedSetting() {
        SearchableSettings.highlightKey = null
        compose.setContent {
            MaterialTheme {
                PreferenceScreen(List(60) { Preference.PreferenceItem.TextPreference(title = "Setting $it") })
            }
        }
        compose.onNodeWithText("Setting 50").assertDoesNotExist()
        repeat(2) {
            compose.runOnUiThread {
                SearchableSettings.highlightKey = "Setting ${50 - it * 40}"
                SearchableSettings.highlightAgain()
            }
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(5_000)
            compose.waitForIdle()
            compose.onNodeWithText("Setting ${50 - it * 40}").assertIsDisplayed()
            assertEquals(null, SearchableSettings.highlightKey)
        }
    }

    @Test
    fun theFlashIsOneSlowFadeAndNeverABlink() {
        val strength = Animatable(0f)
        compose.mainClock.autoAdvance = false
        compose.setContent { LaunchedEffect(Unit) { strength.softFlash() } }
        val seen = List(300) {
            compose.mainClock.advanceTimeByFrame()
            strength.value
        }
        val steps = seen.zipWithNext { a, b -> b - a }.filter { it != 0f }
        assertEquals("changes direction once", 1, steps.zipWithNext().count { (a, b) -> (a > 0) != (b > 0) })
        assertTrue("fades instead of jumping", steps.all { abs(it) < 0.1f })
        assertEquals(1f, seen.max())
        assertEquals(0f, seen.last())
    }

    // The worst case: the same page opens on top while Settings is still showing it.
    private fun openFromNotification() = compose.runOnUiThread {
        navigator.popUntilRoot()
        navigator.push(Data)
    }

    private fun show() = compose.setContent {
        Navigator(Home()) {
            navigator = it
            DefaultNavigatorScreenTransition(it)
        }
    }

    private class Home : Screen() {
        @Composable
        override fun Content() = Text("home")
    }

    private class Settings : Screen() {
        @Composable
        override fun Content() = Navigator(Data, onBackPressed = null) { DefaultNavigatorScreenTransition(it) }
    }

    private object Data : cafe.adriel.voyager.core.screen.Screen {
        private fun readResolve(): Any = Data

        @Composable
        override fun Content() {
            var saved by rememberSaveable { mutableIntStateOf(0) }
            read = { saved }
            write = { saved = it }
            Text("$saved", Modifier.testTag("data"))
        }
    }

    private companion object {
        var read: () -> Int = { 0 }
        var write: (Int) -> Unit = {}
        var count: Int
            get() = read()
            set(value) = write(value)
    }
}
