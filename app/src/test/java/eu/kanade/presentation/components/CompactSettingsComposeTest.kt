package eu.kanade.presentation.components

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.more.settings.widget.SwitchPreferenceWidget
import exh.recs.links.GroupListFilter
import exh.recs.links.TrackedGroupSort
import exh.recs.links.TrackedGroupsOptions
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w320dp-h568dp-mdpi", fontScale = 2f)
class CompactSettingsComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun trackedGroupTabsKeepWordsIntactAndRemainReachable() {
        compose.setContent {
            MaterialTheme {
                TrackedGroupsOptions(
                    categories = emptyList(),
                    category = null,
                    filter = GroupListFilter.ALL,
                    sort = TrackedGroupSort.RELEVANCE,
                    onCategory = {},
                    onFilter = {},
                    onSort = {},
                    onManage = {},
                    onDismiss = {},
                )
            }
        }
        for (label in listOf("Categories", "Filter", "Sort", "Categories")) {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                .performClick().assertIsSelected()
            val layout = results.single()
            assertTrue(layout.lineCount == 1)
            assertFalse("$label at ${layout.size}, width=${layout.didOverflowWidth}, height=${layout.didOverflowHeight}", layout.hasVisualOverflow)
            assertTrue(layout.getLineEnd(0, visibleEnd = true) == label.length)
        }
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun longSettingsTabsKeepTheirLabelsAndCanBeOpened() {
        val longLabel = "Chapter display preferences"
        compose.setContent {
            MaterialTheme {
                TabbedDialog(
                    onDismissRequest = {},
                    tabTitles = persistentListOf(longLabel, "General", "Custom filter"),
                ) { page ->
                    Text("Settings page ${page + 1}")
                }
            }
        }

        val first = compose.onNodeWithText(longLabel)
        val results = mutableListOf<TextLayoutResult>()
        first.assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        // Android may fit the whole title on one line. Assert the visible text, not a forced wrap.
        assertTrue(layout.lineCount in 1..2)
        assertFalse("layout=${layout.size}, lines=${layout.lineCount}, text end=${layout.getLineEnd(layout.lineCount - 1, true)}, height=${layout.didOverflowHeight}, width=${layout.didOverflowWidth}", layout.hasVisualOverflow)
        assertFalse(layout.isLineEllipsized(layout.lineCount - 1))
        assertTrue(layout.getLineEnd(layout.lineCount - 1, visibleEnd = true) == longLabel.length)

        compose.onNodeWithText("Custom filter").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("Settings page 3").assertIsDisplayed()
    }

    @Test
    fun longSwitchTitleCanBeReadAndTapped() {
        val title = "Keep downloading the next unread chapter while reading from another source"
        var enabled = false
        compose.setContent {
            MaterialTheme {
                SwitchPreferenceWidget(title = title, onCheckedChanged = { enabled = it })
            }
        }

        val preference = compose.onNodeWithText(title)
        val results = mutableListOf<TextLayoutResult>()
        preference.assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        assertFalse(layout.didOverflowHeight)
        assertFalse(layout.isLineEllipsized(layout.lineCount - 1))
        preference.performClick()
        assertTrue(enabled)
    }
}
