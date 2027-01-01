package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.presentation.track.toLocalTrackingDate
import exh.util.TrackWriteField
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.EarlierTrackingValue
import tachiyomi.domain.tracker.model.EarlierTrackingValue.Field
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus

/** KMK: which replaced details can be put back, and how. */
internal object EarlierTrackingValuePolicy {

    fun writeField(field: Field) = when (field) {
        Field.START_DATE -> TrackWriteField.START_DATE
        Field.FINISH_DATE -> TrackWriteField.FINISH_DATE
        Field.SCORE -> TrackWriteField.SCORE
        Field.STATUS -> TrackWriteField.STATUS
        Field.CHAPTER -> TrackWriteField.CHAPTER_PROGRESS
    }

    fun localStatus(value: String): LocalTrackedWorkStatus? = LocalTrackedWorkStatus.entries.firstOrNull { it.name == value }

    /** Leaves out what's already in place, repeats, and values of an entry or tracker that's no longer linked. */
    fun restorable(values: List<EarlierTrackingValue>, work: LocalTrackedWork?, items: List<TrackItem>): List<EarlierTrackingValue> =
        values.filter { earlier ->
            val trackerId = earlier.trackerId
            if (trackerId == null) {
                work != null && restored(work, earlier).let { it != null && it != work }
            } else {
                val item = items.firstOrNull { it.tracker.id == trackerId }
                val track = item?.track
                track != null && track.remoteId == earlier.remoteId && !holds(track, earlier) && canRestore(item, earlier)
            }
        }.distinctBy { listOf(it.trackerId, it.field, it.comparable()) }

    /** [work] with the earlier value back in place, or null if the value can't be read. */
    fun restored(work: LocalTrackedWork, earlier: EarlierTrackingValue): LocalTrackedWork? {
        val number = earlier.value.toDoubleOrNull()?.takeIf { it.isFinite() }
        return when (earlier.field) {
            Field.STATUS -> localStatus(earlier.value)?.let { work.copy(status = it) }
            Field.SCORE -> number?.let { work.copy(score = it) }
            Field.CHAPTER -> number?.let { work.copy(lastChapterNumber = it) }
            Field.START_DATE -> earlier.value.toLongOrNull()?.let {
                if (work.startDate?.toLocalTrackingDate() == it.toLocalTrackingDate()) work else work.copy(startDate = it)
            }
            Field.FINISH_DATE -> earlier.value.toLongOrNull()?.let {
                if (work.finishDate?.toLocalTrackingDate() == it.toLocalTrackingDate()) work else work.copy(finishDate = it)
            }
        }
    }

    /** The choice in the tracker's own score list, or null when its scale has changed since. */
    fun scoreOption(item: TrackItem, score: Double): String? {
        val index = item.tracker.getScoreList().indices.firstOrNull { item.tracker.indexToScore(it) == score } ?: return null
        return item.tracker.getScoreList()[index]
    }

    private fun canRestore(item: TrackItem, earlier: EarlierTrackingValue): Boolean {
        val number = earlier.value.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return false
        return when (earlier.field) {
            Field.STATUS -> number.toLong() in item.tracker.getStatusList()
            Field.SCORE -> scoreOption(item, number) != null
            Field.CHAPTER -> true
            Field.START_DATE, Field.FINISH_DATE -> item.tracker.supportsReadingDates && earlier.value.toLongOrNull() != null
        }
    }

    private fun holds(track: Track, earlier: EarlierTrackingValue): Boolean {
        val number = earlier.value.toDoubleOrNull()
        return when (earlier.field) {
            Field.STATUS -> number?.toLong() == track.status
            Field.SCORE -> number == track.score
            Field.CHAPTER -> number == track.lastChapterRead
            Field.START_DATE -> track.startDate > 0L && earlier.comparable() == track.startDate.toLocalTrackingDate()
            Field.FINISH_DATE -> track.finishDate > 0L && earlier.comparable() == track.finishDate.toLocalTrackingDate()
        }
    }

    private fun EarlierTrackingValue.comparable(): Any? = when (field) {
        Field.START_DATE, Field.FINISH_DATE -> value.toLongOrNull()?.toLocalTrackingDate()
        Field.STATUS -> value
        else -> value.toDoubleOrNull()
    }
}
