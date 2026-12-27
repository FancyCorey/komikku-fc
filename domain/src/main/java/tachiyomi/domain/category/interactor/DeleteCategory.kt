package tachiyomi.domain.category.interactor

import logcat.LogPriority
import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryUpdate
import tachiyomi.domain.category.model.inTreeOrder
import tachiyomi.domain.category.model.orderUpdates
import tachiyomi.domain.category.model.promotedNames
import tachiyomi.domain.category.model.subCategoriesOf
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences

class DeleteCategory(
    private val categoryRepository: CategoryRepository,
    private val libraryPreferences: LibraryPreferences,
    private val downloadPreferences: DownloadPreferences,
) {

    // KMK -->
    /** The manga that deleting this category moves: to its main category, or else to "Default". */
    suspend fun countMovedManga(category: Category): Int =
        categoryRepository.countManga(category.id, onlyThere = category.parentId == null)
    // KMK <--

    suspend fun await(categoryId: Long) = withNonCancellableContext {
        // KMK -->
        val existing = categoryRepository.getAll().inTreeOrder()
        val deleted = existing.find { it.id == categoryId }
        val subCategories = existing.subCategoriesOf(categoryId)
        // KMK <--
        try {
            // KMK -->
            // The manga of a sub-category stay in its main category. The sub-categories of a main category become
            // main categories, with the sort order they were shown in.
            val names = deleted?.let(existing::promotedNames).orEmpty()
            categoryRepository.delete(
                categoryId,
                moveMangaTo = deleted?.parentId,
                updates = subCategories.map { sub ->
                    CategoryUpdate(
                        id = sub.id,
                        name = names[sub.id],
                        parentId = Category.NO_PARENT,
                        flags = deleted?.flags,
                        hidden = deleted?.hidden == true || sub.hidden,
                    )
                },
            )
            if (deleted != null) {
                FollowedCategoryChoices(libraryPreferences, downloadPreferences).keep(deleted, subCategories)
            }
            // KMK <--
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            return@withNonCancellableContext Result.InternalError(e)
        }

        // KMK -->
        val updates = categoryRepository.getAll().inTreeOrder().orderUpdates()
        // KMK <--

        val defaultCategory = libraryPreferences.defaultCategory.get()
        if (defaultCategory == categoryId.toInt()) {
            // KMK -->
            val main = deleted?.parentId
            if (main != null) {
                libraryPreferences.defaultCategory.set(main.toInt())
            } else {
                // KMK <--
                libraryPreferences.defaultCategory.delete()
            }
        }

        val categoryPreferences = listOf(
            libraryPreferences.updateCategories,
            libraryPreferences.updateCategoriesExclude,
            downloadPreferences.removeExcludeCategories,
            downloadPreferences.downloadNewChapterCategories,
            downloadPreferences.downloadNewChapterCategoriesExclude,
            // KMK -->
            libraryPreferences.filterCategoriesInclude,
            libraryPreferences.filterCategoriesExclude,
            libraryPreferences.historyCategoriesInclude,
            libraryPreferences.historyCategoriesExclude,
            // KMK <--
        ) + /* KMK --> */ libraryPreferences.categoryChoices /* KMK <-- */
        val categoryIdString = categoryId.toString()
        categoryPreferences.forEach { preference ->
            val ids = preference.get()
            if (categoryIdString !in ids) return@forEach
            preference.set(ids.minus(categoryIdString))
        }

        try {
            categoryRepository.updatePartial(updates)
            Result.Success
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            Result.InternalError(e)
        }
    }

    sealed interface Result {
        data object Success : Result
        data class InternalError(val error: Throwable) : Result
    }
}
