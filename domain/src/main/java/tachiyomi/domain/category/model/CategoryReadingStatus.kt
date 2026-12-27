package tachiyomi.domain.category.model

import tachiyomi.domain.library.service.LibraryPreferences

/** KMK: the reading status, on a tracker, of the manga that go into a category by themselves. */
enum class CategoryReadingStatus(val key: String) {
    READING("reading"),
    PLAN_TO_READ("plan_to_read"),
    ON_HOLD("on_hold"),
    COMPLETED("completed"),
    DROPPED("dropped"),
}

fun LibraryPreferences.chosenReadingStatus(categoryId: Long): CategoryReadingStatus? =
    categoriesByReadingStatus.chosenBy(categoryId)

fun LibraryPreferences.chooseReadingStatus(categoryId: Long, status: CategoryReadingStatus?) =
    categoriesByReadingStatus.choose(categoryId, status)

/**
 * KMK: the categories of a manga once its reading status changed to [status].
 *
 * @param filledBy the categories that chose a status. No other category is ever added or taken away.
 */
fun categoriesForStatus(
    current: Set<Long>,
    filledBy: Map<Long, CategoryReadingStatus>,
    status: CategoryReadingStatus,
): Set<Long> = current.filterTo(linkedSetOf()) { filledBy[it] == null || filledBy[it] == status } +
    filledBy.filterValues { it == status }.keys
