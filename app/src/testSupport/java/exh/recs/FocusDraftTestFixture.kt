package exh.recs

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.kmk.KMR

internal class FocusDraftTestLabels(
    context: Context,
) {
    val title = context.stringResource(KMR.strings.rec_for_you_focus_title)
    val search = context.stringResource(KMR.strings.rec_for_you_focus_search_hint)
    val emptySearch = context.stringResource(KMR.strings.rec_for_you_focus_search_empty)
    val matchAny = context.stringResource(KMR.strings.rec_for_you_focus_match_any)
    val moreTags = context.stringResource(KMR.strings.rec_focus_more_tags, 96)
    val save = context.stringResource(KMR.strings.rec_for_you_focus_save_as)
    val clear = context.stringResource(KMR.strings.rec_for_you_focus_clear)
    val apply = context.stringResource(KMR.strings.rec_for_you_focus_apply)
}

internal class FocusDraftTestEvents {
    var saved: RecommendationFocusPolicy.FocusCriteria? = null
    var applied = false
    var cleared = false
}

private val focusDraftOptions = listOf("long strip", "manga", "adventure") + (1..96).map { "extra tag $it" }

@Composable
internal fun FocusDraftTestContent(
    labels: FocusDraftTestLabels,
    events: FocusDraftTestEvents,
    frame: @Composable (picker: @Composable (Modifier) -> Unit, actions: @Composable () -> Unit) -> Unit,
) {
    var include by remember { mutableStateOf(emptySet<String>()) }
    var exclude by remember { mutableStateOf(emptySet<String>()) }
    var matchAll by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    val criteria =
        remember(include, exclude, matchAll) {
            RecommendationFocusPolicy.FocusCriteria(include, exclude, matchAll)
        }
    val visible = remember(query) { filterFocusGroups(focusDraftOptions, query, emptyMap()) }
    val layout =
        remember(visible, include, exclude) {
            FocusPickerLayout.build(visible, emptySet(), emptySet(), include + exclude)
        }

    frame(
        { modifier ->
            FocusTagPicker(
                layout = layout,
                include = include,
                exclude = exclude,
                searching = query.isNotBlank(),
                onCycle = { group ->
                    val (newInclude, newExclude) = cycleFocusGroup(group, include, exclude)
                    include = newInclude
                    exclude = newExclude
                },
                modifier = modifier,
                beforeTags = {
                    item(key = "focus-controls") {
                        ForYouMinChapterRow(10) {}
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text(labels.search) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FocusMatchOptions(include.size, matchAll, onChange = { matchAll = it })
                    }
                    (1..12).forEach { index ->
                        item(key = "saved-$index") { Text("Long saved focus mode number $index") }
                    }
                },
                afterTags = {
                    item(key = "focus-footer") {
                        Text(if (visible.isEmpty()) labels.emptySearch else "End of tags")
                    }
                },
            )
        },
        {
            FocusDraftActions(
                canSave = criteria.isActive,
                onClear = { events.cleared = true },
                onSaveAs = { events.saved = criteria },
                onApply = { events.applied = true },
            )
        },
    )
}

internal fun ComposeContentTestRule.exerciseFocusDraft(
    labels: FocusDraftTestLabels,
    events: FocusDraftTestEvents,
    assertFooter: () -> Unit = {},
    beforeTyping: (SemanticsNodeInteraction) -> Unit = {},
    afterEmptySearch: () -> Unit = {},
) {
    val list = onNode(hasScrollToKeyAction())
    val save = onNodeWithText(labels.save, substring = false)
    save.assertIsDisplayed().assertIsNotEnabled()
    assertFooter()
    list.performScrollToKey("saved-12")
    onNodeWithText("Long saved focus mode number 12").assertIsDisplayed()
    list.performScrollToKey("dim-FORMAT")
    onNodeWithText("Long Strip").performScrollTo().assertIsDisplayed().performClick()
    save.assertIsDisplayed().assertIsEnabled().performClick()
    runOnIdle { assertEquals(setOf("long strip"), events.saved?.include) }
    list.performScrollToKey("focus-controls")
    onNodeWithText(labels.search).assertExists()
    onNodeWithText(labels.matchAny).assertDoesNotExist()

    list.performScrollToKey("dim-FORMAT")
    onNodeWithText("Manga", substring = false).performScrollTo().assertIsDisplayed().performClick()
    list.performScrollToKey("cat-OTHER")
    onNodeWithText(labels.moreTags).assertIsDisplayed().performClick()
    list.performScrollToKey("focus-footer")
    onNodeWithText("End of tags").assertIsDisplayed()
    save.assertIsDisplayed().assertIsEnabled()
    onAllNodes(hasText(labels.save)).assertCountEquals(1)
    assertFooter()

    list.performScrollToKey("focus-controls")
    onNodeWithText(labels.matchAny)
        .performScrollTo()
        .assertIsDisplayed()
        .performClick()
        .assertIsSelected()
    val search = onNode(hasText(labels.search) and hasSetTextAction()).performScrollTo().assertIsDisplayed()
    beforeTyping(search)
    search.performTextReplacement("no tag matches this")
    list.performScrollToKey("focus-footer")
    onNodeWithText(labels.emptySearch).assertIsDisplayed()
    assertFooter()
    afterEmptySearch()
    save.assertIsDisplayed().assertIsEnabled().performClick()
    runOnIdle {
        assertEquals(RecommendationFocusPolicy.FocusCriteria(setOf("long strip", "manga"), emptySet(), false), events.saved)
    }
    list.performScrollToKey("focus-controls")
    onNodeWithText(labels.matchAny).performScrollTo().assertIsDisplayed().assertIsSelected()
    onNodeWithText(labels.clear).assertIsDisplayed().performClick()
    onNodeWithText(labels.apply).assertIsDisplayed().performClick()
    runOnIdle {
        assertTrue(events.cleared)
        assertTrue(events.applied)
    }
}
