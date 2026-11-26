package exh.recs.settings

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.core.screen.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// KMK -->
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h640dp-xhdpi")
class RecommendationSettingsSearchViewportComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private val query = mutableStateOf("same")
    private val showSearch = mutableStateOf(true)
    private var userScrolls = 0
    private var density = 1f
    private val entries = listOf(
        entry("Review same-manga matches"),
        entry("Manage linked manga versions", summary = "Group versions of the same manga."),
    ) + (1..8).map { entry("Other same result $it") }

    @Test
    fun visibleResultsFitBetweenInsetsAndOnlyUserScrollRequestsImeDismissal() {
        setContent()
        val root = compose.onNodeWithTag("search-root").fetchSemanticsNode().boundsInRoot
        val list = compose.onNode(hasScrollAction())
        val viewport = list.fetchSemanticsNode().boundsInRoot
        assertEquals(78f * density, viewport.top - root.top, 1f)
        assertEquals(289f * density, root.bottom - viewport.bottom, 1f)
        compose.onNodeWithText("Review same-manga matches").assertIsDisplayed()

        list.performScrollToIndex(3)
        compose.runOnIdle { assertEquals(0, userScrolls) }
        list.performTouchInput { swipeUp() }
        compose.runOnIdle { assertTrue(userScrolls > 0) }
    }

    @Test
    fun backRestoresTheSameQueryOffsetAndClearThenEditShowsTheFirstHit() {
        setContent()
        compose.onNode(hasScrollAction()).performScrollToIndex(5)
        val row = compose.onNodeWithText("Other same result 5")
        row.assertIsDisplayed()
        val top = row.fetchSemanticsNode().boundsInRoot.top

        compose.runOnIdle { showSearch.value = false }
        compose.onNodeWithText("Destination").assertIsDisplayed()
        compose.runOnIdle { showSearch.value = true }
        row.assertIsDisplayed()
        assertEquals(top, row.fetchSemanticsNode().boundsInRoot.top, 1f)

        compose.runOnIdle { query.value = "same result" }
        compose.onNodeWithText("Other same result 1").assertIsDisplayed()

        compose.runOnIdle { query.value = "linked manga" }
        compose.onNodeWithText("Manage linked manga versions").assertIsDisplayed()
        compose.runOnIdle { query.value = "" }
        compose.onNodeWithText("Manage linked manga versions").assertDoesNotExist()
        compose.runOnIdle { query.value = "s" }
        compose.waitForIdle()
        compose.runOnIdle { query.value = "same" }
        compose.onNodeWithText("Review same-manga matches").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, userScrolls) }
    }

    private fun setContent() {
        compose.setContent {
            MaterialTheme {
                density = LocalDensity.current.density
                val states = rememberSaveableStateHolder()
                Box(Modifier.fillMaxSize().testTag("search-root")) {
                    if (showSearch.value) {
                        states.SaveableStateProvider("search") {
                            if (query.value.isNotEmpty()) {
                                RecommendationSettingsSearchResult(
                                    searchKey = query.value,
                                    entries = entries,
                                    contentPadding = PaddingValues(top = 78.dp, bottom = 289.dp),
                                    onUserScroll = { userScrolls++ },
                                    onItemClick = {},
                                )
                            }
                        }
                    } else {
                        Text("Destination")
                    }
                }
            }
        }
    }

    private fun entry(title: String, summary: String = "") = RecommendationSettingsSearchIndex.Entry(
        key = title,
        title = title,
        summary = summary,
        category = "",
        destination = DummyDestination,
    )

    private object DummyDestination : Screen {
        @Composable
        override fun Content() = Unit
    }
}
// KMK <--
