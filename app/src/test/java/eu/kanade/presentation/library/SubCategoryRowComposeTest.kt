package eu.kanade.presentation.library

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.presentation.category.components.CategoryChoice
import eu.kanade.presentation.category.components.CategoryEditDialog
import eu.kanade.presentation.library.components.LibrarySectionRow
import eu.kanade.presentation.library.components.LibraryTabs
import eu.kanade.tachiyomi.ui.library.LibrarySection
import kotlinx.collections.immutable.toImmutableList
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryUpdateInterval

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class SubCategoryRowComposeTest {
    @get:Rule
    val compose = createComposeRule()

    private val manga = Category(1, "Manga", 0, 0, false)
    private val manhwa = Category(2, "Manhwa", 1, 0, false)
    private val reading = Category(3, "Reading", 2, 0, false, parentId = 1)
    private val sections = LibrarySection.of(
        manga,
        listOf(reading),
        listOf(10, 11),
        { if (it == 10L) listOf(3L) else listOf(1L) },
        setOf(listOf(3L), listOf(1L)),
    )

    private var open by mutableStateOf(true)
    private var shown by mutableStateOf(sections.first())
    private var clicked = -1

    private fun showTabs() = compose.setContent {
        Column {
            LibraryTabs(
                categories = listOf(manga, manhwa),
                pagerState = rememberPagerState { 2 },
                getItemCountForCategory = { 2 },
                onTabItemClick = { clicked = it },
                hasSections = { it == manga },
                showSectionRow = open,
                getFoldedSection = { shown.takeIf { !open } },
            )
            if (open) LibrarySectionRow(sections, shown, showCounts = false, onPick = { shown = it })
        }
    }

    @Test
    fun aFoldedRowNamesWhatIsShowingInTheTab() {
        showTabs()
        compose.onNodeWithContentDescription("Hide sub-categories").assertExists()
        compose.onNodeWithText("All").assertIsSelected()
        compose.onNodeWithText("Reading").assertIsNotSelected().performClick().assertIsSelected()

        compose.runOnIdle { open = false }
        compose.onNodeWithText("Manga › Reading", substring = true).assertExists()
        compose.onNodeWithContentDescription("Show sub-categories").performClick()
        compose.runOnIdle { assertEquals(0, clicked) }

        compose.runOnIdle { shown = sections.first() }
        compose.onAllNodesWithText("›", substring = true).assertCountEquals(0)
    }

    @Test
    fun aCategoryWithoutSubCategoriesHasNothingExtra() {
        compose.setContent {
            Column {
                LibraryTabs(
                    categories = listOf(manga, manhwa),
                    pagerState = rememberPagerState { 2 },
                    getItemCountForCategory = { null },
                    onTabItemClick = {},
                    hasSections = { false },
                    showSectionRow = true,
                    getFoldedSection = { null },
                )
                LibrarySectionRow(emptyList(), null, showCounts = true, onPick = {})
            }
        }
        compose.onAllNodesWithContentDescription("sub-categories", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("All").assertCountEquals(0)
    }

    @Test
    fun movingOthersInIsOnlyOfferedWhenThereIsOneToMove() {
        val categories = mutableStateOf(listOf(manga, reading))
        compose.setContent {
            CategoryEditDialog(
                category = manga,
                categories = categories.value.toImmutableList(),
                onDismissRequest = {},
                onConfirm = { _, _ -> },
            )
        }
        compose.onNodeWithText("Move other categories in here").assertDoesNotExist()
        compose.onNodeWithText("Manga has sub-categories, so it stays a main category.").assertExists()
        compose.runOnIdle { categories.value = categories.value + manhwa }
        compose.onNodeWithText("Move other categories in here").assertExists()
    }

    @Test
    fun howOftenACategoryIsCheckedIsSavedOnlyWhenChanged() {
        var chosen: CategoryUpdateInterval? = CategoryUpdateInterval.DAILY
        var saves = 0
        compose.setContent {
            CategoryEditDialog(
                category = reading,
                categories = listOf(manga, reading).toImmutableList(),
                onDismissRequest = {},
                onConfirm = { _, _ -> },
                updateInterval = CategoryChoice(CategoryUpdateInterval.WEEKLY) {
                    chosen = it
                    saves++
                },
            )
        }
        compose.onNodeWithText("OK").assertIsNotEnabled()
        compose.onNodeWithText("At most once a week").performClick()
        compose.onNodeWithText("Same as “Manga”").performClick()
        compose.runOnIdle { assertEquals(0, saves) }
        compose.onNodeWithText("OK").performClick()
        compose.runOnIdle {
            assertEquals(1, saves)
            assertEquals(null, chosen)
        }
    }
}
