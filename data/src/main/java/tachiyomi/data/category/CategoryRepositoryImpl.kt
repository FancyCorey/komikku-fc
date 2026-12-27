package tachiyomi.data.category

import kotlinx.coroutines.flow.Flow
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryUpdate
import tachiyomi.domain.category.repository.CategoryRepository

class CategoryRepositoryImpl(
    private val handler: DatabaseHandler,
) : CategoryRepository {

    override suspend fun get(id: Long): Category? {
        return handler.awaitOneOrNull { categoriesQueries.getCategory(id, CategoryMapper::mapCategory) }
    }

    override suspend fun getAll(): List<Category> {
        return handler.awaitList { categoriesQueries.getCategories(CategoryMapper::mapCategory) }
    }

    override fun getAllAsFlow(): Flow<List<Category>> {
        return handler.subscribeToList { categoriesQueries.getCategories(CategoryMapper::mapCategory) }
    }

    override suspend fun getCategoriesByMangaId(mangaId: Long): List<Category> {
        return handler.awaitList {
            categoriesQueries.getCategoriesByMangaId(mangaId, CategoryMapper::mapCategory)
        }
    }

    override fun getCategoriesByMangaIdAsFlow(mangaId: Long): Flow<List<Category>> {
        return handler.subscribeToList {
            categoriesQueries.getCategoriesByMangaId(mangaId, CategoryMapper::mapCategory)
        }
    }

    // SY -->
    override suspend fun insert(category: Category): Long {
        return handler.awaitOneExecutable(true) {
            categoriesQueries.insert(
                name = category.name,
                order = category.order,
                flags = category.flags,
                // KMK -->
                hidden = if (category.hidden) 1L else 0L,
                parentId = category.parentId ?: Category.NO_PARENT,
                // KMK <--
            )
            categoriesQueries.selectLastInsertedRowId()
        }
    }
    // SY <--

    override suspend fun updatePartial(update: CategoryUpdate) {
        handler.await {
            updatePartialBlocking(update)
        }
    }

    override suspend fun updatePartial(updates: List<CategoryUpdate>) {
        handler.await(inTransaction = true) {
            for (update in updates) {
                updatePartialBlocking(update)
            }
        }
    }

    private fun Database.updatePartialBlocking(update: CategoryUpdate) {
        categoriesQueries.update(
            name = update.name,
            order = update.order,
            flags = update.flags,
            // KMK -->
            hidden = update.hidden?.let { if (it) 1L else 0L },
            parentId = update.parentId,
            // KMK <--
            categoryId = update.id,
        )
    }

    override suspend fun updateAllFlags(flags: Long?) {
        handler.await {
            categoriesQueries.updateAllFlags(flags)
        }
    }

    override suspend fun delete(
        categoryId: Long,
        // KMK -->
        moveMangaTo: Long?,
        updates: List<CategoryUpdate>,
        // KMK <--
    ) {
        handler.await(/* KMK --> */ inTransaction = true /* KMK <-- */) {
            // KMK -->
            if (moveMangaTo != null) {
                mangas_categoriesQueries.moveMangaToCategory(toCategoryId = moveMangaTo, fromCategoryId = categoryId)
            }
            for (update in updates) {
                updatePartialBlocking(update)
            }
            // The ID can be used again, so nothing may still point to it.
            categoriesQueries.clearParent(categoryId)
            // KMK <--
            categoriesQueries.delete(
                categoryId = categoryId,
            )
        }
    }

    // KMK -->
    override suspend fun countManga(categoryId: Long, onlyThere: Boolean): Int = handler.awaitOne {
        if (onlyThere) {
            mangas_categoriesQueries.countLibraryMangaOnlyThere(categoryId)
        } else {
            mangas_categoriesQueries.countLibraryManga(categoryId)
        }
    }.toInt()
    // KMK <--
}
