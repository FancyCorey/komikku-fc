package exh.recs.bestversion

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentSetOf
import mihon.domain.migration.models.MigrationFlag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.model.Manga

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "en-rUS-w320dp-h640dp-xhdpi",
    fontScale = 2f,
)
class BestVersionMigrationConfirmDialogComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun bothExplanationsPrecedeSelectionAndWrapWithReachableFooter() {
        val target = mockk<Manga> {
            every { id } returns 99L
            every { source } returns 2L
            every { url } returns "/target"
            every { title } returns "An existing destination with a long manga title"
            every { favorite } returns true
        }
        val confirmation = BestVersionMigrationConfirmation(
            target = target,
            flags = persistentSetOf(MigrationFlag.CHAPTER, MigrationFlag.CATEGORY, MigrationFlag.REMOVE_DOWNLOAD),
            originHasNotes = false,
            originHasCustomCover = false,
        )
        val submitted = mutableListOf<Boolean>()
        compose.setContent {
            MaterialTheme {
                MigrationConfirmDialog(
                    confirmation = confirmation,
                    sourceLabel = "Source 2",
                    onDismiss = {},
                    onMigrate = { submitted += true },
                    onCopy = { submitted += false },
                )
            }
        }

        compose.onNodeWithText("Confirm").assertIsNotEnabled().assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        val copyExplanation = "Keep the original library entry"
        val migrateExplanation = "This cannot be automatically undone."
        val copy = compose.onNode(hasClickAction() and hasText("Copy") and hasText(copyExplanation, substring = true))
        val migrate = compose.onNode(hasClickAction() and hasText("Migrate") and hasText(migrateExplanation, substring = true))
        for ((option, label) in listOf(copy to "Copy", migrate to "Migrate")) {
            val text = option.fetchSemanticsNode().config[SemanticsProperties.Text]
            assertEquals(label, text.first().text)
            assertEquals(2, text.size)
        }

        val warning = compose.onNodeWithText(migrateExplanation, substring = true, useUnmergedTree = true)
        warning.performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        warning.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.single().lineCount > 1)
        migrate.performClick()
        warning.assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Confirm migration").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(true), submitted) }
    }
}
