package tachiyomi.domain.category.model

import tachiyomi.domain.library.service.LibraryPreferences
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

/** KMK: how often, at most, automatic updates check the manga of a category. */
enum class CategoryUpdateInterval(val key: String, val interval: Duration) {
    EVERY_UPDATE("every_update", Duration.ZERO),
    DAILY("daily", 1.days),
    THREE_DAYS("three_days", 3.days),
    WEEKLY("weekly", 7.days),
    MONTHLY("monthly", 30.days),
}

/** The interval chosen for this category itself, or null when it made no choice. */
fun LibraryPreferences.chosenUpdateInterval(categoryId: Long): CategoryUpdateInterval? =
    categoriesByUpdateInterval.chosenBy(categoryId)

fun LibraryPreferences.chooseUpdateInterval(categoryId: Long, interval: CategoryUpdateInterval?) =
    categoriesByUpdateInterval.choose(categoryId, interval)

/**
 * KMK: which manga an automatic update checks. A sub-category without its own choice follows its main category.
 *
 * @param lastChecked when automatic updates last checked each category that has an interval.
 */
class CategoryUpdateSchedule(
    categories: List<Category>,
    chosen: Map<Long, CategoryUpdateInterval>,
    private val lastChecked: Map<Long, Long>,
    private val now: Long,
) {
    private val intervals = categories.associate { category ->
        category.id to (chosen[category.id] ?: chosen[category.parentId] ?: CategoryUpdateInterval.EVERY_UPDATE)
    }

    /** The categories with an interval that are checked this time. */
    val due: Set<Long> = intervals
        .filter { (id, option) -> option != CategoryUpdateInterval.EVERY_UPDATE && isDue(id, option) }
        .keys

    private fun isDue(id: Long, option: CategoryUpdateInterval): Boolean {
        val elapsed = now - (lastChecked[id] ?: return true)
        // The clock was set back, or updates run a little earlier than the last time
        return elapsed < 0 || elapsed.milliseconds >= option.interval - TOLERANCE
    }

    /**
     * A manga in several categories follows the one that is checked most often. Only categories in [included]
     * count, unless that is empty.
     */
    fun isDue(mangaCategories: Collection<Long>, included: Set<Long>): Boolean {
        val relevant = mangaCategories.filter { included.isEmpty() || it in included }
        return relevant.isEmpty() || relevant.any { id ->
            (intervals[id] ?: CategoryUpdateInterval.EVERY_UPDATE) == CategoryUpdateInterval.EVERY_UPDATE || id in due
        }
    }

    /** What to remember once this update is done. Categories without an interval, or deleted, are dropped. */
    fun checked(): Map<Long, Long> = lastChecked
        .filterKeys { intervals[it] != null && intervals[it] != CategoryUpdateInterval.EVERY_UPDATE } +
        due.associateWith { now }

    companion object {
        private val TOLERANCE = 2.hours

        fun encode(lastChecked: Map<Long, Long>): Set<String> = lastChecked.mapTo(hashSetOf()) { "${it.key}:${it.value}" }

        fun decode(saved: Set<String>): Map<Long, Long> = saved.mapNotNull { entry ->
            val id = entry.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
            val time = entry.substringAfter(':', "").toLongOrNull() ?: return@mapNotNull null
            id to time
        }.toMap()
    }
}
