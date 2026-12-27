package eu.kanade.tachiyomi.ui.library

import androidx.compose.runtime.Immutable
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.CategoryScope

/**
 * KMK: one button in the row under a main category's tab. The row only exists when the main category has
 * sub-categories to show.
 *
 * @property id the sub-category's ID, [ALL] or [OTHER].
 * @property scope what it shows, so that updating checks the same manga.
 */
@Immutable
data class LibrarySection(
    val id: Long,
    val name: String?,
    val scope: CategoryScope,
    val mangaIds: List<Long>,
) {
    companion object {
        /** The main category with all its sub-categories, each manga once. */
        const val ALL = -1L

        /** Directly in the main category and in none of its sub-categories. */
        const val OTHER = -2L

        /**
         * @param mangaIds everything in [main], already sorted. Each section keeps that order.
         * @param categoriesOf the categories of a manga.
         * @param librarySets the category sets in use in the whole library, so that "Other" doesn't come and go
         * while searching.
         */
        fun of(
            main: Category,
            subCategories: List<Category>,
            mangaIds: List<Long>,
            categoriesOf: (Long) -> List<Long>,
            librarySets: Set<List<Long>>,
        ): List<LibrarySection> {
            if (subCategories.isEmpty()) return emptyList()
            val subIds = subCategories.mapTo(linkedSetOf()) { it.id }
            fun section(id: Long, name: String?, scope: CategoryScope) =
                LibrarySection(id, name, scope, mangaIds.filter { scope.includes(categoriesOf(it)) })

            val all = section(ALL, null, CategoryScope(subIds + main.id))
            val other = CategoryScope(setOf(main.id), subIds)
            return listOf(all) +
                subCategories.map { section(it.id, it.name, CategoryScope(setOf(it.id))) } +
                listOfNotNull(section(OTHER, null, other).takeIf { librarySets.any(other::includes) })
        }

        fun readPicks(saved: Set<String>): Map<Long, Long> = saved.mapNotNull { pick ->
            val (main, section) = pick.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            (main.toLongOrNull() ?: return@mapNotNull null) to (section.toLongOrNull() ?: return@mapNotNull null)
        }.toMap()

        fun savePicks(picks: Map<Long, Long>): Set<String> = picks.mapTo(hashSetOf()) { (main, section) -> "$main:$section" }
    }
}
