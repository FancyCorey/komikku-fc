package tachiyomi.domain.category.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryUpdate

interface CategoryRepository {

    suspend fun get(id: Long): Category?

    suspend fun getAll(): List<Category>

    fun getAllAsFlow(): Flow<List<Category>>

    suspend fun getCategoriesByMangaId(mangaId: Long): List<Category>

    fun getCategoriesByMangaIdAsFlow(mangaId: Long): Flow<List<Category>>

    // SY -->
    suspend fun insert(category: Category): Long
    // SY <--

    suspend fun updatePartial(update: CategoryUpdate)

    suspend fun updatePartial(updates: List<CategoryUpdate>)

    suspend fun updateAllFlags(flags: Long?)

    suspend fun delete(
        categoryId: Long,
        // KMK -->
        /** Put its manga in this category first. */
        moveMangaTo: Long? = null,
        /** Applied together with the deletion. */
        updates: List<CategoryUpdate> = emptyList(),
        // KMK <--
    )

    // KMK -->
    /** Library manga in this category. [onlyThere] leaves out the ones that are also in another category. */
    suspend fun countManga(categoryId: Long, onlyThere: Boolean): Int
    // KMK <--
}
