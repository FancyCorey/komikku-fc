package eu.kanade.presentation.manga.components

import android.app.Application
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarTitle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h640dp-xhdpi", fontScale = 2f)
class MangaChapterSelectionActionsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun readAndUnreadAreDirectAndInvertIsInOverflowOnANarrowPhone() {
        val selected = mutableIntStateOf(240)
        val readFilters = mutableListOf<Boolean>()
        var inverted = false
        compose.setContent {
            MaterialTheme {
                AppBar(
                    titleContent = { AppBarTitle(selected.intValue.toString()) },
                    modifier = Modifier.width(320.dp),
                    navigateUp = {},
                    actions = {
                        MangaChapterSelectionActions(
                            onSelectAll = { selected.intValue = 340 },
                            onInvertSelection = { inverted = true },
                            onSelectChaptersByRead = { readFilters += it },
                        )
                    },
                )
            }
        }
        compose.onNodeWithText("240").assertIsDisplayed()
        compose.onNodeWithContentDescription("Select read").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("Select unread").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(listOf(true, false), readFilters) }
        compose.onNodeWithContentDescription("Select all").performClick()
        compose.onNodeWithText("340").assertIsDisplayed()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Select inverse").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(true, inverted) }
    }
}
