package tachiyomi.domain.tracker.model

/**
 * KMK: a tracking detail that was replaced at [changedAt]. Without a [trackerId] it belongs to local tracking.
 *
 * [value] is what the database held: a time for dates, a number for scores and chapters, and the stored status.
 */
data class EarlierTrackingValue(
    val trackerId: Long?,
    val remoteId: Long?,
    val field: Field,
    val value: String,
    val changedAt: Long,
) {
    enum class Field { START_DATE, FINISH_DATE, SCORE, STATUS, CHAPTER }
}

/** An [earlier] value and the manga it belongs to, for backups. */
data class SavedEarlierTrackingValue(val source: Long, val url: String, val earlier: EarlierTrackingValue)
