package eu.kanade.presentation.history

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.history.components.HistoryDeleteDialog
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.history.HistoryScreenModel
import exh.util.ActionHistoryRegistry
import exh.util.ActionHistoryScreen
import exh.util.FakePreferenceStore
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tachiyomi.domain.manga.interactor.GetManga
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [30])
class HistoryClearAndActionHistoryComposeTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() {
        Injekt.addSingleton(SourcePreferences(FakePreferenceStore()))
        Injekt.addSingleton(mockk<GetManga>())
        ActionHistoryRegistry.clearAll()
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h680dp-xhdpi", fontScale = 1.3f)
    fun phoneKeepsActionHistorySeparate() = verifyNavigation()

    @Test
    @Config(qualifiers = "en-rUS-sw800dp-w800dp-h1200dp-xhdpi")
    fun tabletKeepsActionHistorySeparate() = verifyNavigation()

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h680dp-xhdpi", fontScale = 1.3f)
    fun phoneKeepsBothClearScopesUsable() = verifyConfirmation()

    @Test
    @Config(qualifiers = "en-rUS-sw800dp-w800dp-h1200dp-xhdpi")
    fun tabletKeepsBothClearScopesUsable() = verifyConfirmation()

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h420dp-xhdpi", fontScale = 2f)
    fun phoneHistorySearchKeepsTheFieldAndActionsReachable() {
        compose.setContent { MaterialTheme { Navigator(ReadingHistoryForTest) } }

        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).assertIsDisplayed().performTextInput("Chapter")
        compose.onNodeWithText("Chapter").assertIsDisplayed()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Action history").assertIsDisplayed().performClick()
        compose.onNodeWithText("Action history").assertIsDisplayed()
    }

    private fun verifyNavigation() {
        compose.setContent {
            MaterialTheme {
                Navigator(ReadingHistoryForTest)
            }
        }
        compose.onNodeWithText("History").assertIsDisplayed()
        compose.onNodeWithText("Action history").assertDoesNotExist()
        compose.onNodeWithContentDescription("Downloads").assertIsDisplayed().performClick()
        compose.onNodeWithText("Opened queue").assertIsDisplayed()
        compose.onNodeWithContentDescription("Action history").assertIsDisplayed().performClick()
        compose.onNodeWithText("Action history").assertIsDisplayed()
        compose.onNodeWithText("History").assertDoesNotExist()
        compose.onNodeWithContentDescription("Navigate up").performClick()
        compose.onNodeWithText("History").assertIsDisplayed()
        compose.onNodeWithContentDescription("Action history").assertIsDisplayed()
        compose.onNodeWithText("Action history").assertDoesNotExist()
    }

    private fun verifyConfirmation() {
        var showDialog by mutableStateOf(false)
        val clearedScopes = mutableListOf<Boolean>()
        compose.setContent {
            MaterialTheme {
                if (showDialog) {
                    HistoryDeleteDialog(
                        entryCount = 2,
                        onDismissRequest = { showDialog = false },
                        onDelete = { clearedScopes += it },
                    )
                }
            }
        }

        fun openDialog() = compose.runOnIdle { showDialog = true }

        openDialog()
        val title = compose.onNodeWithText("Clear 2 history entries?")
        title.assertIsDisplayed()
        compose.onNodeWithText("Clears last-read dates for the selected entries. Chapter progress and downloads stay.")
            .assertIsDisplayed()
        val allChapters = compose.onNodeWithText("Include every chapter of each selected manga")
        allChapters.assertIsOff().performClick()
        compose.onNodeWithText("Clears last-read dates for every chapter of each selected manga. Chapter progress and downloads stay.")
            .assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        title.assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<Boolean>(), clearedScopes) }

        openDialog()
        allChapters.assertIsOff()
        compose.onNodeWithText("Clear").assertIsDisplayed().performClick()
        openDialog()
        allChapters.performClick()
        compose.onNodeWithText("Clear").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(false, true), clearedScopes) }
    }

    private data object ReadingHistoryForTest : Screen() {
        @Composable
        override fun Content() {
            val navigator = LocalNavigator.currentOrThrow
            var query by remember { mutableStateOf<String?>(null) }
            var opened by remember { mutableStateOf(false) }
            if (opened) androidx.compose.material3.Text("Opened queue")
            HistoryScreen(
                onOpenDownloads = { opened = true },
                state = HistoryScreenModel.State(isLoading = false, searchQuery = query),
                snackbarHostState = remember { SnackbarHostState() },
                onSearchQueryChange = { query = it },
                onClickCover = {},
                onClickResume = { _, _ -> },
                onClickFavorite = {},
                onDialogChange = {},
                toggleSelectionMode = {},
                onSelectAll = {},
                onInvertSelection = {},
                onHistorySelected = { _, _ -> },
                onFilterClicked = {},
                onOpenActionHistory = { navigator.push(ActionHistoryScreen()) },
                hasActiveFilters = false,
                usePanoramaCover = false,
            )
        }
    }
}
