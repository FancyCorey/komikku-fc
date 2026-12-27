package eu.kanade.presentation.history.components

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.kanade.tachiyomi.ui.history.HistorySettingsScreenModel
import exh.util.FakePreferenceStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.history.service.HistoryPreferences
import tachiyomi.domain.library.service.LibraryPreferences

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "en-rUS-w400dp-h800dp")
class HistoryFilterDialogComposeTest {

    @get:Rule
    val compose = createComposeRule()

    private val library = LibraryPreferences(FakePreferenceStore())
    private val default = Category(id = 0, name = "", order = -1, flags = 0, hidden = false)
    private val reading = Category(id = 1, name = "Reading", order = 0, flags = 0, hidden = false)
    private val dropped = Category(id = 2, name = "Dropped", order = 1, flags = 0, hidden = false)

    private fun show(categories: List<Category>) {
        val getCategories = mockk<GetCategories> { every { subscribe() } returns flowOf(categories) }
        val model = HistorySettingsScreenModel(HistoryPreferences(FakePreferenceStore()), library, getCategories)
        compose.setContent { MaterialTheme { HistoryFilterDialog(onDismissRequest = {}, screenModel = model) } }
    }

    @Test
    fun categoriesAreChosenInTheFilterPanel() {
        show(listOf(default, reading, dropped))
        compose.onNodeWithText("All").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Categories").performClick()
        // once to include, twice to leave out
        compose.onNodeWithText("Reading").performClick()
        compose.onNodeWithText("Dropped").performClick()
        compose.onNodeWithText("Dropped").performClick()
        compose.onNodeWithText("OK").performClick()
        assertEquals(setOf("1"), library.historyCategoriesInclude.get())
        assertEquals(setOf("2"), library.historyCategoriesExclude.get())
        compose.onNodeWithText("Include: Reading", substring = true).assertIsDisplayed()
    }

    @Test
    fun nothingIsAddedWithoutCategories() {
        show(listOf(default))
        compose.onNodeWithText("Categories").assertDoesNotExist()
    }
}
