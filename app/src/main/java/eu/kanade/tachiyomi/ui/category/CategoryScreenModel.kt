package eu.kanade.tachiyomi.ui.category

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import dev.icerock.moko.resources.StringResource
import eu.kanade.domain.track.interactor.FillCategoriesByStatus
import eu.kanade.presentation.category.components.CategoryChoice
import eu.kanade.presentation.category.components.ReadingStatusChoice
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.category.interactor.CreateCategoryWithName
import tachiyomi.domain.category.interactor.DeleteCategory
import tachiyomi.domain.category.interactor.EditCategory
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.HideCategory
import tachiyomi.domain.category.interactor.ReorderCategory
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryReadingMode
import tachiyomi.domain.category.model.CategoryUpdateInterval
import tachiyomi.domain.category.model.chooseReadingMode
import tachiyomi.domain.category.model.chooseReadingStatus
import tachiyomi.domain.category.model.chooseUpdateInterval
import tachiyomi.domain.category.model.chosenReadingMode
import tachiyomi.domain.category.model.chosenReadingStatus
import tachiyomi.domain.category.model.chosenUpdateInterval
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class CategoryScreenModel(
    private val getCategories: GetCategories = Injekt.get(),
    private val createCategoryWithName: CreateCategoryWithName = Injekt.get(),
    private val deleteCategory: DeleteCategory = Injekt.get(),
    private val reorderCategory: ReorderCategory = Injekt.get(),
    // KMK -->
    private val editCategory: EditCategory = Injekt.get(),
    private val hideCategory: HideCategory = Injekt.get(),
    // KMK <--
) : StateScreenModel<CategoryScreenState>(CategoryScreenState.Loading) {

    private val _events: Channel<CategoryEvent> = Channel()
    val events = _events.receiveAsFlow()

    init {
        screenModelScope.launch {
            getCategories.subscribe()
                .collectLatest { categories ->
                    mutableState.update {
                        CategoryScreenState.Success(
                            categories = categories
                                .filterNot(Category::isSystemCategory)
                                .toImmutableList(),
                            // KMK: renaming a category can go on to moving others into it
                            dialog = (it as? CategoryScreenState.Success)?.dialog,
                        )
                    }
                }
        }
    }

    fun createCategory(name: String, /* KMK --> */ parentId: Long? /* KMK <-- */) {
        screenModelScope.launch {
            when (createCategoryWithName.await(name, /* KMK --> */ parentId /* KMK <-- */)) {
                is CreateCategoryWithName.Result.InternalError -> _events.send(CategoryEvent.InternalError)
                else -> {}
            }
        }
    }

    // KMK -->
    fun hideCategory(category: Category) {
        screenModelScope.launch {
            when (hideCategory.await(category)) {
                is HideCategory.Result.InternalError -> _events.send(CategoryEvent.InternalError)
                else -> {}
            }
        }
    }
    // KMK <--

    fun deleteCategory(categoryId: Long) {
        screenModelScope.launch {
            when (deleteCategory.await(categoryId = categoryId)) {
                is DeleteCategory.Result.InternalError -> _events.send(CategoryEvent.InternalError)
                else -> {}
            }
        }
    }

    fun changeOrder(category: Category, newIndex: Int) {
        screenModelScope.launch {
            when (reorderCategory.await(category, newIndex)) {
                is ReorderCategory.Result.InternalError -> _events.send(CategoryEvent.InternalError)
                else -> {}
            }
        }
    }

    // KMK -->
    fun editCategory(category: Category, name: String, parentId: Long?) {
        screenModelScope.launch { report(editCategory.await(category.id, name, parentId)) }
    }

    /** Null while automatic updates are off, as the choice would do nothing. */
    fun updateIntervalChoice(category: Category): CategoryChoice<CategoryUpdateInterval>? {
        val libraryPreferences = Injekt.get<LibraryPreferences>()
        if (libraryPreferences.autoUpdateInterval.get() <= 0) return null
        return CategoryChoice(libraryPreferences.chosenUpdateInterval(category.id)) {
            libraryPreferences.chooseUpdateInterval(category.id, it)
        }
    }

    fun readingModeChoice(category: Category): CategoryChoice<CategoryReadingMode> {
        val libraryPreferences = Injekt.get<LibraryPreferences>()
        return CategoryChoice(libraryPreferences.chosenReadingMode(category.id)) {
            libraryPreferences.chooseReadingMode(category.id, it)
        }
    }

    /** Null without a tracker, as no manga has a reading status then. */
    fun readingStatusChoice(category: Category): ReadingStatusChoice? {
        if (Injekt.get<TrackerManager>().loggedInTrackers().isEmpty()) return null
        val fill = Injekt.get<FillCategoriesByStatus>()
        val libraryPreferences = Injekt.get<LibraryPreferences>()
        return ReadingStatusChoice(
            chosen = libraryPreferences.chosenReadingStatus(category.id),
            missing = { withIOContext { fill.missingFrom(category.id, it).size } },
            onChoose = { status ->
                val before = libraryPreferences.chosenReadingStatus(category.id)
                libraryPreferences.chooseReadingStatus(category.id, status)
                if (status != null) {
                    screenModelScope.launchIO {
                        val added = fill.add(category.id, fill.missingFrom(category.id, status))
                        if (added.isNotEmpty()) {
                            _events.send(
                                CategoryEvent.Filled(added.size) {
                                    screenModelScope.launchIO {
                                        libraryPreferences.chooseReadingStatus(category.id, before)
                                        fill.remove(category.id, added)
                                    }
                                },
                            )
                        }
                    }
                }
            },
        )
    }

    fun moveInto(main: Category, categoryIds: List<Long>) {
        screenModelScope.launch { report(editCategory.moveInto(categoryIds, main.id)) }
    }

    private suspend fun report(result: EditCategory.Result) {
        if (result != EditCategory.Result.Success) _events.send(CategoryEvent.InternalError)
    }

    fun showDeleteDialog(category: Category) {
        screenModelScope.launch {
            showDialog(CategoryDialog.Delete(category, deleteCategory.countMovedManga(category)))
        }
    }
    // KMK <--

    fun showDialog(dialog: CategoryDialog) {
        mutableState.update {
            when (it) {
                CategoryScreenState.Loading -> it
                is CategoryScreenState.Success -> it.copy(dialog = dialog)
            }
        }
    }

    fun dismissDialog() {
        mutableState.update {
            when (it) {
                CategoryScreenState.Loading -> it
                is CategoryScreenState.Success -> it.copy(dialog = null)
            }
        }
    }
}

sealed interface CategoryDialog {
    data object Create : CategoryDialog
    data class Rename(val category: Category) : CategoryDialog
    data class Delete(val category: Category, /* KMK --> */ val mangaCount: Int /* KMK <-- */) : CategoryDialog

    // KMK -->
    data class MoveInto(val categoryId: Long) : CategoryDialog
    // KMK <--
}

sealed interface CategoryEvent {
    sealed class LocalizedMessage(val stringRes: StringResource) : CategoryEvent
    data object InternalError : LocalizedMessage(MR.strings.internal_error)

    // KMK -->
    /** Manga were added to a category because of their reading status. */
    data class Filled(val count: Int, val undo: () -> Unit) : CategoryEvent
    // KMK <--
}

sealed interface CategoryScreenState {

    @Immutable
    data object Loading : CategoryScreenState

    @Immutable
    data class Success(
        val categories: ImmutableList<Category>,
        val dialog: CategoryDialog? = null,
    ) : CategoryScreenState {

        val isEmpty: Boolean
            get() = categories.isEmpty()
    }
}
