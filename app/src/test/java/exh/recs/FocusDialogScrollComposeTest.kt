package exh.recs

import android.app.Application
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "w360dp-h640dp-xhdpi",
    fontScale = 2f,
)
class FocusDialogScrollComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun largeTextKeepsDraftActionsVisibleThroughManyTagsAndAnEmptySearch() {
        val options = listOf("long strip", "manga", "adventure") + (1..96).map { "extra tag $it" }
        var saved: RecommendationFocusPolicy.FocusCriteria? = null
        var applied = false
        var cleared = false
        compose.setContent {
            MaterialTheme {
                var include by remember { mutableStateOf(emptySet<String>()) }
                var exclude by remember { mutableStateOf(emptySet<String>()) }
                var matchAll by remember { mutableStateOf(true) }
                var query by remember { mutableStateOf("") }
                val criteria = RecommendationFocusPolicy.FocusCriteria(include, exclude, matchAll)
                val visible = filterFocusGroups(options, query, emptyMap())
                AlertDialog(
                    onDismissRequest = {},
                    title = {
                        assertEquals(2f, LocalView.current.resources.configuration.fontScale, 0f)
                        assertEquals(2f, LocalDensity.current.fontScale, 0f)
                        Text("Focus")
                    },
                    text = {
                        FocusTagPicker(
                            layout = FocusPickerLayout.build(visible, emptySet(), emptySet(), include + exclude),
                            include = include,
                            exclude = exclude,
                            searching = query.isNotBlank(),
                            onCycle = { group ->
                                val (newInclude, newExclude) = cycleFocusGroup(group, include, exclude)
                                include = newInclude
                                exclude = newExclude
                            },
                            beforeTags = {
                                item(key = "focus-controls") {
                                    ForYouMinChapterRow(10) {}
                                    OutlinedTextField(query, { query = it }, label = { Text("Search focus groups") })
                                    FocusMatchOptions(include.size, matchAll, onChange = { matchAll = it })
                                }
                                (1..12).forEach { index ->
                                    item(key = "saved-$index") { Text("Long saved focus mode number $index") }
                                }
                            },
                            afterTags = {
                                item(key = "focus-footer") {
                                    Text(if (visible.isEmpty()) "No matching tags" else "End of tags")
                                }
                            },
                        )
                    },
                    confirmButton = {
                        FocusDraftActions(
                            canSave = criteria.isActive,
                            onClear = { cleared = true },
                            onSaveAs = { saved = criteria },
                            onApply = { applied = true },
                        )
                    },
                )
            }
        }
        // Jump to the lazy item once. A text scan restarts at the top and pages through the resized controls.
        val list = compose.onNode(hasScrollToKeyAction())
        val save = compose.onNodeWithText("Save as…")
        save.assertIsDisplayed().assertIsNotEnabled()
        list.performScrollToKey("saved-12")
        compose.onNodeWithText("Long saved focus mode number 12").assertIsDisplayed()
        list.performScrollToKey("dim-FORMAT")
        compose
            .onNodeWithText("Long Strip")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        save.assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(setOf("long strip"), saved?.include) }
        list.performScrollToKey("focus-controls")
        compose.onNodeWithText("Search focus groups").assertExists()
        compose.onNodeWithText("Match Any").assertDoesNotExist()

        list.performScrollToKey("dim-FORMAT")
        compose
            .onNodeWithText("Manga", substring = false)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        list.performScrollToKey("cat-OTHER")
        compose.onNodeWithText("More tags (96)").assertIsDisplayed().performClick()
        list.performScrollToKey("focus-footer")
        compose.onNodeWithText("End of tags").assertIsDisplayed()
        save.assertIsDisplayed().assertIsEnabled()
        compose.onAllNodes(hasText("Save as…")).assertCountEquals(1)

        list.performScrollToKey("focus-controls")
        compose
            .onNodeWithText("Match Any")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
            .assertIsSelected()
        compose
            .onNodeWithText("Search focus groups")
            .performScrollTo()
            .assertIsDisplayed()
            .performTextInput("no tag matches this")
        list.performScrollToKey("focus-footer")
        compose.onNodeWithText("No matching tags").assertIsDisplayed()
        save.assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(RecommendationFocusPolicy.FocusCriteria(setOf("long strip", "manga"), emptySet(), false), saved)
        }
        list.performScrollToKey("focus-controls")
        compose
            .onNodeWithText("Match Any")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsSelected()
        compose.onNodeWithText("Clear focus").assertIsDisplayed().performClick()
        compose.onNodeWithText("Apply").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertTrue(cleared)
            assertTrue(applied)
        }
    }
}
