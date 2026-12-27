package tachiyomi.domain.category.model

// KMK: two levels only. A category is a main category, or a sub-category of one main category.

/**
 * Main categories in order, each followed by its own sub-categories. A category whose main category is
 * missing, or is itself a sub-category, comes back as a main category, so nothing can go missing from a list.
 */
fun List<Category>.inTreeOrder(): List<Category> {
    val byId = associateBy { it.id }
    val (subs, mains) = partition { category ->
        val parent = category.parentId?.let(byId::get)
        parent != null && parent.parentId == null && !parent.isSystemCategory && !category.isSystemCategory
    }
    val subsByMain = subs.sortedBy { it.order }.groupBy { it.parentId }
    return mains
        .sortedWith(compareBy({ !it.isSystemCategory }, { it.order }))
        .flatMap { main ->
            listOf(if (main.parentId == null) main else main.copy(parentId = null)) + subsByMain[main.id].orEmpty()
        }
}

fun List<Category>.subCategoriesOf(categoryId: Long): List<Category> = filter { it.parentId == categoryId }

/** Main categories the user made, without "Default". */
fun List<Category>.mainCategories(): List<Category> = filter { it.parentId == null && !it.isSystemCategory }

/** The updates that make the saved order match this list. */
fun List<Category>.orderUpdates(): List<CategoryUpdate> = filterNot(Category::isSystemCategory)
    .mapIndexedNotNull { index, category ->
        CategoryUpdate(id = category.id, order = index.toLong()).takeIf { category.order != index.toLong() }
    }

/**
 * The names the sub-categories of [main] get when it is deleted and they become main categories. One whose name
 * is already taken becomes "Name (Main)".
 */
fun List<Category>.promotedNames(main: Category): Map<Long, String> {
    val taken = mainCategories().filterNot { it.id == main.id }.mapTo(hashSetOf()) { it.name }
    return subCategoriesOf(main.id).associate { sub ->
        val withMain = "${sub.name} (${main.name})"
        val name = (sequenceOf(sub.name, withMain) + generateSequence(2) { it + 1 }.map { "$withMain $it" })
            .first { it !in taken }
        taken += name
        sub.id to name
    }
}

/**
 * Include and exclude choices made per category. A sub-category without its own choice follows its main
 * category, and an exclusion always wins.
 */
class CategoryChoices(categories: List<Category>, included: Set<Long>, excluded: Set<Long>) {
    private val followers = categories
        .filter { it.parentId != null && it.id !in included && it.id !in excluded }
        .groupBy({ it.parentId }, { it.id })

    /** One set for each included category: itself and the sub-categories that follow it. */
    private val includedGroups = included.map { covered(it) }
    val allIncluded: Set<Long> = includedGroups.flatten().toSet()
    val allExcluded: Set<Long> = excluded.flatMapTo(hashSetOf()) { covered(it) }

    private fun covered(id: Long) = followers[id].orEmpty().toSet() + id

    fun isExcluded(mangaCategories: Collection<Long>): Boolean = mangaCategories.any { it in allExcluded }

    /** In at least one included category, or nothing is included; and in no excluded one. */
    fun allows(mangaCategories: Collection<Long>): Boolean =
        !isExcluded(mangaCategories) && (includedGroups.isEmpty() || mangaCategories.any { it in allIncluded })

    /** In every included category, and in no excluded one. */
    fun matchesAll(mangaCategories: Collection<Long>): Boolean =
        !isExcluded(mangaCategories) && includedGroups.all { group -> mangaCategories.any { it in group } }
}

/** The manga in at least one of [anyOf] and in none of [noneOf]. */
data class CategoryScope(val anyOf: Set<Long>, val noneOf: Set<Long> = emptySet()) {
    fun includes(mangaCategories: Collection<Long>): Boolean =
        mangaCategories.any { it in anyOf } && mangaCategories.none { it in noneOf }
}
