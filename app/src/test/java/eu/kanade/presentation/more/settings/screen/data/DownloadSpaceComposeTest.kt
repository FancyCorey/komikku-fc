package eu.kanade.presentation.more.settings.screen.data

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.data.download.DownloadSpaceDeletion
import exh.recs.TestInjektSupport
import exh.util.LocalEvaluationMode
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.manga.model.Manga

@RunWith(AndroidJUnit4::class)
@Config(sdk = [30], application = Application::class)
class DownloadSpaceComposeTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() = TestInjektSupport.ensureCustomMangaInfoBound()

    @Test
    fun nothingIsDeletedBeforeTheQuestionIsAnswered() {
        val big = Manga.create().copy(id = 1, ogTitle = "Big")
        val small = Manga.create().copy(id = 2, ogTitle = "Small")
        val checked = mutableListOf<Long>()
        val deleted = mutableListOf<DownloadSpaceDeletion>()
        val plan = DownloadSpaceDeletion(big, 1_000, setOf("verified-file"))
        var deletion by mutableStateOf<DownloadSpaceDeletion?>(null)
        compose.setContent {
            CompositionLocalProvider(LocalEvaluationMode provides false) {
                DownloadSpaceContent(
                    state = DownloadSpaceScreenModel.State(
                        progress = null,
                        items = persistentListOf(
                            DownloadSpaceScreenModel.Item(big, "Source", 5_000_000),
                            DownloadSpaceScreenModel.Item(small, "Source", 1_000),
                        ),
                        deletion = deletion,
                    ),
                    navigateUp = {},
                    onOpen = {},
                    onCheckDelete = { checked += it.id },
                    onCancelDelete = { deletion = null },
                    onConfirmDelete = { deleted += it },
                )
            }
        }
        val deleteButton = compose.onAllNodesWithContentDescription("Delete").onFirst()
        deleteButton.performClick()
        compose.onNodeWithText("Cancel").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(1L), checked)
            assertEquals(emptyList<DownloadSpaceDeletion>(), deleted)
            deletion = plan
        }
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(emptyList<DownloadSpaceDeletion>(), deleted) }
        deleteButton.performClick()
        compose.runOnIdle { deletion = plan }
        compose.onNodeWithText("Delete").performClick()
        compose.runOnIdle { assertEquals(listOf(plan), deleted) }
    }

    @Test
    fun documentFoldersOfferChapterManagementWithoutDeleteConfirmation() {
        val manga = Manga.create().copy(id = 1, ogTitle = "Big")
        val opened = mutableListOf<Long>()
        compose.setContent {
            CompositionLocalProvider(LocalEvaluationMode provides false) {
                DownloadSpaceContent(
                    state = DownloadSpaceScreenModel.State(
                        progress = null,
                        deletion = DownloadSpaceDeletion(manga, 0, emptySet(), skippedDocumentFolders = true),
                    ),
                    navigateUp = {},
                    onOpen = { opened += it.id },
                    onCheckDelete = {},
                    onConfirmDelete = { error("Document folders cannot be deleted by this screen") },
                )
            }
        }
        compose.onNodeWithText("unpacked chapters in document folders", substring = true).assertExists()
        compose.onNodeWithText("Delete").assertDoesNotExist()
        compose.onNodeWithText("Open manga").performClick()
        compose.runOnIdle { assertEquals(listOf(1L), opened) }
    }

    @Test
    fun theEmptyPageOnlyShowsOnceEverythingWasChecked() {
        var state by mutableStateOf(DownloadSpaceScreenModel.State(progress = 0.5f))
        compose.setContent {
            CompositionLocalProvider(LocalEvaluationMode provides false) {
                DownloadSpaceContent(state, navigateUp = {}, onOpen = {}, onCheckDelete = {})
            }
        }
        compose.onNodeWithText("No downloads").assertDoesNotExist()
        compose.runOnIdle { state = DownloadSpaceScreenModel.State(progress = null) }
        compose.onNodeWithText("No downloads").assertExists()
    }

    @Test
    fun sourceNamesAreHiddenWhenAskedTo() {
        val item = DownloadSpaceScreenModel.Item(Manga.create().copy(id = 1, ogTitle = "Big"), "Real name", 5_000_000)
        val state = DownloadSpaceScreenModel.State(progress = null, items = persistentListOf(item))
        var hide by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalEvaluationMode provides hide) {
                DownloadSpaceContent(state, navigateUp = {}, onOpen = {}, onCheckDelete = {})
            }
        }
        compose.onNodeWithText("Real name", substring = true).assertExists()
        compose.runOnIdle { hide = true }
        compose.onNodeWithText("Real name", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Big").assertExists()
    }
}
