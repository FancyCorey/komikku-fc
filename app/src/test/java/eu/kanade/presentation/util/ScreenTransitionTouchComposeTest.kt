package eu.kanade.presentation.util

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.core.stack.StackEvent
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import soup.compose.material.motion.animation.materialSharedAxisX
import soup.compose.material.motion.animation.rememberSlideDistance

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w360dp-h800dp")
class ScreenTransitionTouchComposeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navigator: Navigator

    @Test
    fun aSecondTapDuringTheSlideOpensOnePage() {
        show()
        val results = listOf(false, true).flatMap { shared ->
            useShared = shared
            compose.waitForIdle()
            listOf(8f, 180f).flatMap { x ->
                listOf(0L, 32L, 64L, 120L, 200L).map { gap ->
                    tap("list", x)
                    if (gap > 0) compose.mainClock.advanceTimeBy(gap)
                    if (compose.onAllNodes(hasTestTag("list")).fetchSemanticsNodes().isNotEmpty()) tap("list", x)
                    settle()
                    val opened = navigator.size - 1
                    compose.runOnUiThread { navigator.popUntilRoot() }
                    settle()
                    "shared=$shared x=$x gap=$gap opened=$opened"
                }
            }
        }
        assertEquals(emptyList<String>(), results.filter { "shared=true" in it && "opened=1" !in it })
        assertEquals("the unguarded transition shows the bug", 10, results.count { "shared=false" in it && "opened=2" in it })
    }

    @Test
    fun aTapOnAPageThatIsClosingDoesNothing() {
        show()
        tap("list")
        settle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { navigator.pop() }
        compose.mainClock.advanceTimeBy(120)
        tap("page")
        settle()
        assertEquals(1, navigator.size)
    }

    @Test
    fun theListOpensAPageAgainAfterReturning() {
        show()
        tap("list")
        settle()
        compose.runOnUiThread { navigator.pop() }
        settle()
        tap("list")
        settle()
        assertEquals(2, navigator.size)
    }

    // Same nesting as Home > Browse > For You: Home's Back handler is composed first, the tab page later.
    @Test
    fun backEndsSelectionInATabBeforeHomeHandlesIt() {
        var selecting by mutableStateOf(false)
        var home = 0
        compose.setContent {
            BackHandler { home++ }
            Scaffold { padding ->
                HorizontalPager(rememberPagerState { 2 }, modifier = Modifier.padding(padding)) {
                    BackHandler(enabled = selecting) { selecting = false }
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        compose.runOnIdle { selecting = true }
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(false, selecting)
        assertEquals(0, home)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, home)
    }

    private var useShared by mutableStateOf(true)

    private fun tap(tag: String, x: Float = 180f) {
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(tag).performTouchInput { click(Offset(x.dp.toPx(), centerY)) }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun settle() {
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun show() = compose.setContent {
        MaterialTheme {
            Navigator(Page("list")) {
                navigator = it
                if (useShared) DefaultNavigatorScreenTransition(it) else TransitionWithoutTheGuard(it)
            }
        }
    }

    @Composable
    private fun TransitionWithoutTheGuard(navigator: Navigator) {
        val distance = rememberSlideDistance()
        AnimatedContent(
            targetState = navigator.lastItem,
            transitionSpec = { materialSharedAxisX(navigator.lastEvent != StackEvent.Pop, distance) },
            contentKey = { it.key },
            label = "transition",
        ) { screen -> navigator.saveableState("transition", screen) { screen.Content() } }
    }

    private class Page(private val tag: String) : Screen() {
        @Composable
        override fun Content() {
            val navigator = LocalNavigator.currentOrThrow
            Scaffold { padding ->
                val open = if (tag == "list") Modifier.clickable { navigator.push(Page("page")) } else Modifier
                Box(Modifier.padding(padding).fillMaxSize().testTag(tag).then(open)) { Text(tag) }
            }
        }
    }
}
