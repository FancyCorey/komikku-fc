package tachiyomi.domain.category.interactor

import logcat.LogPriority
import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryUpdate
import tachiyomi.domain.category.model.inTreeOrder
import tachiyomi.domain.category.model.orderUpdates
import tachiyomi.domain.category.model.subCategoriesOf
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences

/** KMK: renames a category, or moves it into or out of a main category. Its manga stay in it. */
class EditCategory(
    private val categoryRepository: CategoryRepository,
    libraryPreferences: LibraryPreferences,
    downloadPreferences: DownloadPreferences,
) {
    private val followedChoices = FollowedCategoryChoices(libraryPreferences, downloadPreferences)

    /** @param parentId the main category to put it in, or null to make it a main category. */
    suspend fun await(categoryId: Long, name: String, parentId: Long?): Result =
        edit(listOf(categoryId), name, parentId)

    /** Puts several main categories into another one, after the sub-categories it already has. */
    suspend fun moveInto(categoryIds: List<Long>, parentId: Long): Result = edit(categoryIds, null, parentId)

    private suspend fun edit(categoryIds: List<Long>, name: String?, parentId: Long?) = withNonCancellableContext {
        try {
            val categories = categoryRepository.getAll().inTreeOrder()
            val parent = parentId?.let { id -> categories.find { it.id == id } }
            // Only two levels: the target must be a main category, and what goes in can't have sub-categories.
            if (parentId != null && (parent == null || parent.parentId != null || parent.isSystemCategory)) {
                return@withNonCancellableContext Result.NotPossible
            }
            val edited = categories.filter { it.id in categoryIds && !it.isSystemCategory }
            if (parentId != null && edited.any { it.id == parentId || categories.subCategoriesOf(it.id).isNotEmpty() }) {
                return@withNonCancellableContext Result.NotPossible
            }

            var nextOrder = (categories.maxOfOrNull { it.order } ?: 0) + 1
            val updates = edited.map { category ->
                val leaving = category.parentId.takeIf { parentId == null }?.let { id -> categories.find { it.id == id } }
                if (leaving != null) followedChoices.keep(leaving, listOf(category))
                CategoryUpdate(
                    id = category.id,
                    name = name,
                    parentId = parentId ?: Category.NO_PARENT,
                    order = if (category.parentId != parentId) nextOrder++ else null,
                    // It was shown with its main category's sort order, and hidden along with it.
                    flags = leaving?.flags,
                    hidden = leaving?.let { it.hidden || category.hidden },
                )
            }
            categoryRepository.updatePartial(updates)
            categoryRepository.updatePartial(categoryRepository.getAll().inTreeOrder().orderUpdates())
            Result.Success
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            Result.InternalError(e)
        }
    }

    sealed interface Result {
        data object Success : Result
        data object NotPossible : Result
        data class InternalError(val error: Throwable) : Result
    }
}
