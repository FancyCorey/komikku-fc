package tachiyomi.domain.category.model

import tachiyomi.domain.library.service.LibraryPreferences

/** KMK: how manga in a category open in the reader. [flagValue] is the reader's own number for the mode. */
enum class CategoryReadingMode(val key: String, val flagValue: Int) {
    LEFT_TO_RIGHT("left_to_right", 1),
    RIGHT_TO_LEFT("right_to_left", 2),
    VERTICAL("vertical", 3),
    LONG_STRIP("long_strip", 4),
    LONG_STRIP_GAPS("long_strip_gaps", 5),
}

/** The mode chosen for this category itself, or null when it made no choice. */
fun LibraryPreferences.chosenReadingMode(categoryId: Long): CategoryReadingMode? =
    categoriesByReadingMode.chosenBy(categoryId)

fun LibraryPreferences.chooseReadingMode(categoryId: Long, mode: CategoryReadingMode?) =
    categoriesByReadingMode.choose(categoryId, mode)

/**
 * The mode for a manga in these categories. A sub-category without its own choice follows its main category, and
 * when categories disagree the first one in the library counts.
 */
fun LibraryPreferences.readingModeFor(mangaCategories: List<Category>): CategoryReadingMode? =
    mangaCategories.sortedBy { it.order }.firstNotNullOfOrNull { category ->
        chosenReadingMode(category.id) ?: category.parentId?.let(::chosenReadingMode)
    }
