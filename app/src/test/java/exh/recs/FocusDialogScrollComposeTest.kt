package exh.recs

import android.app.Application
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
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
@Config(application = Application::class, sdk = [30], qualifiers = "w360dp-h640dp-xhdpi")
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
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                MaterialTheme {
                    var include by remember { mutableStateOf(emptySet<String>()) }
                    var exclude by remember { mutableStateOf(emptySet<String>()) }
                    var matchAll by remember { mutableStateOf(true) }
                    var query by remember { mutableStateOf("") }
                    val criteria = RecommendationFocusPolicy.FocusCriteria(include, exclude, matchAll)
                    val visible = filterFocusGroups(options, query, emptyMap())
                    AlertDialog(
                        onDismissRequest = {},
                        title = { Text("Focus") },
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
                                    item {
                                        ForYouMinChapterRow(10) {}
                                        OutlinedTextField(query, { query = it }, label = { Text("Search focus groups") })
                                        FocusMatchOptions(include.size, matchAll, onChange = { matchAll = it })
                                    }
                                    (1..12).forEach { index ->
                                        item(key = "saved-$index") { Text("Long saved focus mode number $index") }
                                    }
                                },
                                afterTags = {
                                    item { Text(if (visible.isEmpty()) "No matching tags" else "End of tags") }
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
        }
        val list = compose.onNode(hasScrollAction())
        val save = compose.onNodeWithText("Save as…")
        save.assertIsDisplayed().assertIsNotEnabled()
        list.performScrollToNode(hasText("Long saved focus mode number 12"))
        compose.onNodeWithText("Long saved focus mode number 12").assertIsDisplayed()
        list.performScrollToNode(hasText("Long Strip"))
        compose.onNodeWithText("Long Strip").performClick()
        save.assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(setOf("long strip"), saved?.include) }
        compose.onNodeWithText("Match Any").assertDoesNotExist()

        list.performScrollToNode(hasText("Manga", substring = false))
        compose.onNodeWithText("Manga").performClick()
        list.performScrollToNode(hasText("More tags (96)"))
        compose.onNodeWithText("More tags (96)").performClick()
        list.performScrollToNode(hasText("End of tags"))
        save.assertIsDisplayed().assertIsEnabled()
        compose.onAllNodes(hasText("Save as…")).assertCountEquals(1)

        list.performScrollToNode(hasText("Match Any"))
        compose.onNodeWithText("Match Any").performClick().assertIsSelected()
        list.performScrollToNode(hasText("Search focus groups"))
        compose.onNodeWithText("Search focus groups").performTextInput("no tag matches this")
        list.performScrollToNode(hasText("No matching tags"))
        save.assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(RecommendationFocusPolicy.FocusCriteria(setOf("long strip", "manga"), emptySet(), false), saved)
        }
        list.performScrollToNode(hasText("Match Any"))
        compose.onNodeWithText("Match Any").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("Clear focus").assertIsDisplayed().performClick()
        compose.onNodeWithText("Apply").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertTrue(cleared)
            assertTrue(applied)
        }
    }
}
