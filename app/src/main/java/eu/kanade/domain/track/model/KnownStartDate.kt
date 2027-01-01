package eu.kanade.domain.track.model

import java.time.LocalDate

/**
 * KMK: a day reading is known to have started. [exact] is false when the tracker may only know the month.
 */
internal data class KnownStartDate(val date: LocalDate, val exact: Boolean = true)

/**
 * KMK: the oldest known start, for filling in a start date nobody has set. Null when there is none, and also when the oldest one
 * can't be trusted or doesn't fit [finish]: a later date would then be wrong, so the date is better left empty.
 */
internal fun List<KnownStartDate>.oldestUsable(finish: LocalDate? = null, today: LocalDate = LocalDate.now()): LocalDate? {
    val possible = filter { it.date.year >= EARLIEST_YEAR && it.date <= today }
    val oldest = possible.minOfOrNull { it.date } ?: return null
    return oldest.takeIf { day -> possible.any { it.date == day && it.exact } && (finish == null || day <= finish) }
}

// Older dates are what trackers return for an unknown one
private const val EARLIEST_YEAR = 1990
