package eu.kanade.presentation.reader

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderCandidateRow
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderLoadState
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderOpaqueToken
import eu.kanade.tachiyomi.ui.reader.bridge.AlternateSourceReaderPresentation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** v0.8.25: the reader's source chooser can open Best Version to compare the versions and pick one to read from. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [30],
    qualifiers = "en-rUS-w360dp-h640dp-xxhdpi",
)
class AlternateSourceReaderCompareVersionsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setChooser(
        searched: Boolean = false,
        onCompareVersions: (() -> Unit)? = null,
        onSearchMore: () -> Unit = {},
        onSearchInApp: () -> Unit = {},
        items: List<AlternateSourceReaderCandidateRow> = listOf(
            AlternateSourceReaderCandidateRow(
                token = AlternateSourceReaderOpaqueToken("source-choice"),
                primaryLabel = "Some manga",
                secondaryLabel = "Source A",
            ),
        ),
        onConfirm: (AlternateSourceReaderOpaqueToken?) -> Unit = {},
    ) {
        val selected = mutableStateOf<AlternateSourceReaderOpaqueToken?>(null)
        composeTestRule.setContent {
            MaterialTheme {
                AlternateSourceReaderDialog(
                    presentation = AlternateSourceReaderPresentation.ChoosingSource(
                        searchedInstalledSources = searched,
                        content = if (items.isEmpty()) {
                            AlternateSourceReaderLoadState.Empty
                        } else {
                            AlternateSourceReaderLoadState.Content(
                                items = items,
                                hasPartialFailure = false,
                            )
                        },
                        currentSourceLabel = "Source R",
                        selectedToken = selected.value,
                    ),
                    onDismiss = {},
                    onSearchMore = onSearchMore,
                    onSearchInApp = onSearchInApp,
                    onCompareVersions = onCompareVersions,
                    onSelectSource = { selected.value = it },
                    onConfirmSource = { onConfirm(selected.value) },
                    onSelectChapter = {},
                    onConfirmChapter = {},
                    onConfirmPair = {},
                    onConfirmProvisional = {},
                    onConfirmSkip = {},
                    onRetry = {},
                )
            }
        }
    }

    @Test
    fun `empty installed search offers another title without dead comparison or repeat search`() {
        var opened = false
        setChooser(searched = true, items = emptyList(), onCompareVersions = {}, onSearchInApp = { opened = true })
        composeTestRule.onNodeWithText("Compare sources").assertDoesNotExist()
        composeTestRule.onNodeWithText("Search more sources").assertDoesNotExist()
        composeTestRule.onNodeWithText("Search another title").assertIsDisplayed().performClick()
        assertTrue(opened)
    }

    @Test
    fun `compare and both search actions are reachable`() {
        val calls = mutableListOf<String>()
        setChooser(
            onCompareVersions = { calls += "compare" },
            onSearchMore = { calls += "search sources" },
            onSearchInApp = { calls += "search title" },
        )

        composeTestRule.onNodeWithText("Compare sources").assertIsDisplayed().performClick()
        val search = composeTestRule.onNodeWithContentDescription("Search")
        search.assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Search another title").assertIsDisplayed().performClick()
        search.performClick()
        composeTestRule.onNodeWithText("Search more sources").assertIsDisplayed().performClick()
        assertEquals(listOf("compare", "search title", "search sources"), calls)
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h568dp-mdpi", fontScale = 2f)
    fun narrowChooserScrollsTheListWithoutLosingUseSource() {
        val items = (1..12).map {
            AlternateSourceReaderCandidateRow(
                token = AlternateSourceReaderOpaqueToken("source-$it"),
                primaryLabel = "The same manga title on every source",
                secondaryLabel = if (it == 2) null else "Translation team $it",
            )
        }
        var confirmed: AlternateSourceReaderOpaqueToken? = null
        setChooser(onCompareVersions = {}, items = items, onConfirm = { confirmed = it })

        val confirm = composeTestRule.onNodeWithText("Use source")
        confirm.assertIsDisplayed().assertIsNotEnabled()
        composeTestRule.onNodeWithText("Translation team 1").assertIsDisplayed()
        val cancel = composeTestRule.onNodeWithText("Cancel").assertIsDisplayed()
        val cancelBounds = cancel.getUnclippedBoundsInRoot()
        val confirmBounds = confirm.getUnclippedBoundsInRoot()
        assertTrue(cancelBounds.top < confirmBounds.bottom && confirmBounds.top < cancelBounds.bottom)
        val list = composeTestRule.onNode(hasScrollAction())
        val unavailable = hasText("Unavailable source")
        list.performScrollToNode(unavailable)
        composeTestRule.onNode(unavailable).assertIsDisplayed()
        val last = hasText("Translation team 12")
        list.performScrollToNode(last)
        composeTestRule.onNode(last).assertIsDisplayed().performClick()
        confirm.assertIsDisplayed().performClick()

        assertEquals(items.last().token, confirmed)
    }

    @Test
    fun `without a callback the chooser has no Compare versions button`() {
        setChooser(onCompareVersions = null)

        assertEquals(0, composeTestRule.onAllNodes(hasText("Compare sources")).fetchSemanticsNodes().size)
    }
}
