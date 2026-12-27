package tachiyomi.domain.category.interactor

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryUpdate
import tachiyomi.domain.category.model.inTreeOrder
import tachiyomi.domain.category.model.mainCategories
import tachiyomi.domain.category.model.subCategoriesOf
import tachiyomi.domain.category.repository.CategoryRepository

class ReorderCategory(
    private val categoryRepository: CategoryRepository,
) {
    private val mutex = Mutex()

    // KMK -->
    /**
     * @param newIndex the place among the main categories, or among the sub-categories of the same main category.
     * A main category takes its sub-categories along.
     */
    // KMK <--
    suspend fun await(category: Category, newIndex: Int) = withNonCancellableContext {
        mutex.withLock {
            // KMK -->
            val allCategories = categoryRepository.getAll().inTreeOrder()
            val parentId = allCategories.find { it.id == category.id }?.parentId
            val categories = allCategories
                .filter { it.parentId == parentId && !it.isSystemCategory }
                .toMutableList()
            // KMK <--

            val currentIndex = categories.indexOfFirst { it.id == category.id }
            if (currentIndex == -1) {
                return@withNonCancellableContext Result.Unchanged
            }

            try {
                categories.add(newIndex, categories.removeAt(currentIndex))

                // KMK -->
                val reordered = if (parentId == null) {
                    categories.flatMap { listOf(it) + allCategories.subCategoriesOf(it.id) }
                } else {
                    allCategories.mainCategories().flatMap { main ->
                        listOf(main) + if (main.id == parentId) categories else allCategories.subCategoriesOf(main.id)
                    }
                }
                // KMK <--
                val updates = /* KMK --> */ reordered /* KMK <-- */.mapIndexed { index, category ->
                    CategoryUpdate(
                        id = category.id,
                        order = index.toLong(),
                    )
                }

                categoryRepository.updatePartial(updates)
                Result.Success
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e)
                Result.InternalError(e)
            }
        }
    }

    sealed interface Result {
        data object Success : Result
        data object Unchanged : Result
        data class InternalError(val error: Throwable) : Result
    }
}
