package exh.recs.bestversion

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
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
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentSetOf
import mihon.domain.migration.models.MigrationFlag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun existingTargetWithZeroTransferExplainsBothDateChangesWithoutWarnings() {
        val submitted = showDialog(persistentSetOf())

        compose.onNodeWithText("Already in your library. This version’s chapter list will refresh.")
            .performScrollTo().assertIsDisplayed()
        for (effect in listOf("both link the versions", "merge separate confirmed groups", "can inherit the group’s rating", "no automatic Undo")) {
            compose.onNodeWithText(effect, substring = true).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Confirm").assertIsNotEnabled().assertIsDisplayed()
        assertEquals(
            "Keep the original and its downloads. Set this version’s Date added to now.",
            explanation("Copy"),
        )
        assertEquals(
            "Remove the original from your library if saved. Keep its downloads. " +
                "Use the original’s Date added for this version.",
            explanation("Migrate"),
        )
        action("Copy").performScrollTo().performClick()
        compose.onNodeWithText("Confirm copy").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(false), submitted) }
    }

    @Test
    fun effectiveWarningsPrecedeSelectionAndWrapWithReachableFooter() {
        val submitted = showDialog(
            persistentSetOf(
                MigrationFlag.CHAPTER,
                MigrationFlag.CATEGORY,
                MigrationFlag.TRACK,
                MigrationFlag.REMOVE_DOWNLOAD,
            ),
        )

        compose.onNodeWithText("Confirm").assertIsNotEnabled().assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Transfer options may also change", substring = true).performScrollTo().assertIsDisplayed()
        val copy = explanation("Copy")
        val migrate = explanation("Migrate")
        assertTrue(copy.startsWith("Keep the original and its downloads."))
        assertTrue(copy.contains("Set this version’s Date added to now."))
        assertFalse(copy.contains("delete downloads"))
        assertTrue(migrate.startsWith("Remove the original from your library if saved."))
        assertTrue(migrate.contains("Use the original’s Date added for this version."))
        assertTrue(migrate.contains("This can delete downloads from the original version."))
        for (details in listOf(copy, migrate)) {
            assertTrue(details.contains("may update your tracker account"))
            assertTrue(details.contains("can’t undo that update"))
        }

        val warning = compose.onNodeWithText(
            "This can delete downloads from the original version.",
            substring = true,
            useUnmergedTree = true,
        )
        warning.performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        warning.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.single().lineCount > 1)
        assertFalse(layouts.single().didOverflowWidth)
        action("Migrate").performClick()
        warning.assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Confirm migration").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(true), submitted) }
    }

    @Test
    fun savedTargetWithUndatedOriginalDisclosesClearedDate() {
        showDialog(persistentSetOf(), originDateAdded = 0L, targetDateAdded = 123L)

        val warning = compose.onNodeWithText("Clear this version’s Date added.", substring = true, useUnmergedTree = true)
        warning.performScrollTo().assertIsDisplayed()
        assertTrue(explanation("Migrate").contains("Clear this version’s Date added."))
        assertFalse(explanation("Migrate").contains("Use the original’s Date added"))
        compose.onNodeWithText("Confirm").assertIsNotEnabled().assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun unsavedVersionsExplainLibraryAdditionProgressAndUnsetMigrationDate() {
        val submitted = showDialog(
            flags = persistentSetOf(MigrationFlag.CHAPTER),
            alreadyInLibrary = false,
            originDateAdded = 0L,
            targetDateAdded = 0L,
        )

        val summary = compose.onNodeWithText(
            "Add this version to your library and refresh its chapter list. " +
                "Transfer options may also change chapter progress, bookmarks and reading history.",
        )
        summary.performScrollTo().assertIsDisplayed()
        assertEquals(
            "Keep the original and its downloads. Set this version’s Date added to now.",
            explanation("Copy"),
        )
        assertEquals(
            "Remove the original from your library if saved. Keep its downloads. " +
                "Leave this version’s Date added unset.",
            explanation("Migrate"),
        )
        action("Migrate").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Confirm migration").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(true), submitted) }
    }

    private fun action(label: String): SemanticsNodeInteraction =
        compose.onNode(hasClickAction() and hasText(label))

    private fun explanation(label: String): String {
        val text = action(label).fetchSemanticsNode().config[SemanticsProperties.Text]
        assertEquals(label, text.first().text)
        assertEquals(2, text.size)
        return text[1].text
    }

    private fun showDialog(
        flags: PersistentSet<MigrationFlag>,
        alreadyInLibrary: Boolean = true,
        originDateAdded: Long = 456L,
        targetDateAdded: Long = 123L,
    ): List<Boolean> {
        val target = mockk<Manga> {
            every { id } returns 99L
            every { source } returns 2L
            every { url } returns "/target"
            every { title } returns "A destination with a long manga title"
            every { favorite } returns alreadyInLibrary
            every { dateAdded } returns targetDateAdded
        }
        val confirmation = BestVersionMigrationConfirmation(
            target = target,
            originDateAdded = originDateAdded,
            flags = flags,
            originHasNotes = false,
            originHasCustomCover = false,
        )
        val submitted = mutableListOf<Boolean>()
        compose.setContent {
            MaterialTheme {
                MigrationConfirmDialog(
                    confirmation = confirmation,
                    sourceLabel = "Source 2".takeIf { alreadyInLibrary },
                    onDismiss = {},
                    onMigrate = { submitted += true },
                    onCopy = { submitted += false },
                )
            }
        }
        return submitted
    }
}
