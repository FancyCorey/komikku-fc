package eu.kanade.presentation.manga.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.time.format.DateTimeFormatter
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class LocalTrackingDecimalDialogsDeviceTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun detailsSaveValidatesTheOriginalTextAndCanClearScore() {
        val saved = mutableListOf<Double?>()
        var saveLabel = ""
        setCommaDecimalContent({ saveLabel = it }) {
            LocalTrackDetailsDialog(
                work = work,
                dateFormat = DateTimeFormatter.ISO_LOCAL_DATE,
                focus = LocalTrackDetailsFocus.SCORE,
                onSave = { score, start, finish ->
                    assertEquals(work.startDate, start)
                    assertEquals(work.finishDate, finish)
                    saved.add(score)
                },
                onDismissRequest = {},
            )
        }

        exerciseDecimalInput(
            saveLabel = saveLabel,
            saved = saved,
            invalid = listOf("0.5", "100,1"),
            valid = listOf("1" to 1.0, "100" to 100.0),
        )
    }

    @Test
    fun chapterSaveValidatesTheOriginalTextAndCanClearProgress() {
        val saved = mutableListOf<Double?>()
        var saveLabel = ""
        setCommaDecimalContent({ saveLabel = it }) {
            LocalTrackChapterDialog(
                currentChapter = 5.5,
                onSave = { saved.add(it) },
                onDismissRequest = {},
            )
        }

        compose.onNodeWithText(saveLabel).performClick()
        compose.runOnIdle {
            assertEquals(listOf(5.5), saved)
            saved.clear()
        }
        val chapter = compose.onNode(hasSetTextAction())
        chapter.performClick()
        compose.waitForIdle()
        chapter.assertIsDisplayed()
        compose.onNodeWithText(saveLabel).assertIsDisplayed()
        exerciseDecimalInput(
            saveLabel = saveLabel,
            saved = saved,
            invalid = emptyList(),
            valid = listOf("0" to 0.0, "10000,5" to 10000.5),
        )
    }

    private fun setCommaDecimalContent(onSaveLabel: (String) -> Unit, content: @Composable () -> Unit) {
        compose.setMeasuredTrackingDialogContent(Locale.GERMANY) {
            val saveLabel = stringResource(MR.strings.action_save)
            SideEffect { onSaveLabel(saveLabel) }
            content()
        }
        compose.waitForIdle()
    }

    private fun exerciseDecimalInput(
        saveLabel: String,
        saved: List<Double?>,
        invalid: List<String>,
        valid: List<Pair<String, Double>>,
    ) {
        val field = compose.onNode(hasSetTextAction())
        val save = compose.onNodeWithText(saveLabel)
        val malformed = listOf("-2", "8x5", "8,5.1", "1e1", "NaN", "Infinity", "9".repeat(309))
        (malformed + invalid).forEach { input ->
            field.performTextReplacement(input)
            field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(input)))
            save.performClick()
            compose.runOnIdle { assertEquals("Unexpected save for '$input'", emptyList<Double?>(), saved) }
        }

        val accepted = listOf("8,5" to 8.5, "8.5" to 8.5) + valid
        accepted.forEach { (input, _) ->
            field.performTextReplacement(input)
            field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(input)))
            save.performClick()
        }
        field.performTextReplacement("")
        save.performClick()
        compose.runOnIdle { assertEquals(accepted.map { it.second } + listOf(null), saved) }
    }

    private val work = LocalTrackedWork(
        id = "work",
        title = "Work",
        normalizedTitle = "work",
        status = LocalTrackedWorkStatus.READING,
        lastChapterSource = null,
        lastChapterNumber = null,
        lastChapterUrl = null,
        lastChapterLabel = null,
        lastProgressAt = null,
        score = 5.0,
        startDate = 0L,
        finishDate = 86_400_000L,
        createdAt = 0L,
        updatedAt = 0L,
    )
}
