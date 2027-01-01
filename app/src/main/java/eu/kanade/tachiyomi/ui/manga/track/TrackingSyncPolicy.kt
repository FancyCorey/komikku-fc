package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.presentation.track.toLocalTrackingDate
import eu.kanade.presentation.track.toTrackingPickerMillis
import exh.util.TrackWriteField
import tachiyomi.domain.tracker.model.EarlierTrackingValue
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus

/**
 * KMK: compares this device with every linked tracker, one detail at a time.
 *
 * A blank is filled and a tracker that's behind catches up. Nothing else is replaced without the reader choosing a value,
 * and a value a tracker holds that can't be shown here, like Repeating, is left out.
 */
internal object TrackingSyncPolicy {

    /** One value and who has it. A null place is this device. */
    data class Option(val value: Value, val places: List<Long?>)

    /** A detail's value, in the form this device saves it. */
    sealed interface Value {
        data class Status(val status: LocalTrackedWorkStatus) : Value
        data class Number(val number: Double) : Value

        /** Midnight UTC, so the same day compares equal however it was saved. */
        data class Day(val millis: Long) : Value
    }

    /** Whoever lacks the value, or is [blank], gets it. With more than one of [options], the reader has to choose. */
    data class Difference(val field: TrackWriteField, val options: List<Option>, val blank: List<Long?>, val catchUp: Value? = null) {
        val needsChoice get() = options.size > 1 && catchUp == null

        /** What would be written, or null to leave everything as it is. */
        fun target(choice: Value?): Value? = catchUp ?: if (needsChoice) choice else options.single().value

        fun placesToChange(value: Value): List<Long?> = options.filter { it.value != value }.flatMap { it.places } + blank
    }

    /** What to write on this device and to each tracker. */
    data class Plan(val local: LocalTrackedWork, val trackers: Map<Long, Set<TrackWriteField>>, val changesLocal: Boolean, val datesReversed: Boolean) {
        val isEmpty get() = trackers.isEmpty() && !changesLocal
    }

    private val fields = listOf(
        TrackWriteField.STATUS,
        TrackWriteField.CHAPTER_PROGRESS,
        TrackWriteField.SCORE,
        TrackWriteField.START_DATE,
        TrackWriteField.FINISH_DATE,
    )

    fun differences(work: LocalTrackedWork, items: List<TrackItem>): List<Difference> {
        val linked = items.filter { it.track != null }
        return fields.mapNotNull { field -> difference(field, work, linked) }
    }

    private fun difference(field: TrackWriteField, work: LocalTrackedWork, linked: List<TrackItem>): Difference? {
        val local = localValue(field, work)
        val options = mutableListOf<Option>()
        val blank = mutableListOf<Long?>()
        if (local != null) options += Option(local, listOf(null)) else blank += null
        for (item in linked) {
            if (!supports(field, item)) continue
            val value = trackerValue(field, item)
            if (value == null) {
                // A status this device can't show isn't blank
                if (field != TrackWriteField.STATUS) blank += item.tracker.id
                continue
            }
            val same = options.indexOfFirst { it.value == value || holds(field, item, value, it.value) }
            if (same >= 0) {
                options[same] = options[same].let { it.copy(places = it.places + item.tracker.id) }
            } else {
                options += Option(value, listOf(item.tracker.id))
            }
        }
        // A blank that this value can't be written to isn't a difference
        val values = options.map { it.value }
        val fillable = blank.filter { place -> place == null || values.any { canHold(field, linked.first { it.tracker.id == place }, it) } }
        if (options.isEmpty() || (options.size == 1 && fillable.isEmpty())) return null
        val ahead = (local as? Value.Number)?.takeIf { here ->
            field == TrackWriteField.CHAPTER_PROGRESS && values.all { it is Value.Number && it.number <= here.number }
        }
        return Difference(field, options, fillable, ahead)
    }

    /** Filling a detail that was cleared here would undo that, so it starts switched off. */
    fun clearedHere(work: LocalTrackedWork, earlier: List<EarlierTrackingValue>): Set<TrackWriteField> =
        earlier.filter { it.trackerId == null }.map { EarlierTrackingValuePolicy.writeField(it.field) }
            .filterTo(mutableSetOf()) { localValue(it, work) == null }

    /** [choices] holds what the reader picked. A detail without one, or [skipped] by the reader, stays as it is. */
    fun plan(
        work: LocalTrackedWork,
        items: List<TrackItem>,
        differences: List<Difference>,
        choices: Map<TrackWriteField, Value>,
        skipped: Set<TrackWriteField> = emptySet(),
    ): Plan {
        var local = work
        val trackers = mutableMapOf<Long, Set<TrackWriteField>>()
        var changesLocal = false
        var reversed = false
        val targets = differences.filter { it.needsChoice || it.field !in skipped }.mapNotNull { difference ->
            difference.target(choices[difference.field])?.let { difference to it }
        }
        fun datesAfter(place: Long?): Pair<Long?, Long?> {
            val item = items.firstOrNull { it.tracker.id == place }
            fun after(field: TrackWriteField): Long? {
                val written = targets.firstOrNull { it.first.field == field }?.takeIf { place in it.first.placesToChange(it.second) }?.second
                val current = if (item == null) localValue(field, work) else trackerValue(field, item)
                return ((written ?: current) as? Value.Day)?.millis
            }
            return after(TrackWriteField.START_DATE) to after(TrackWriteField.FINISH_DATE)
        }
        for ((difference, value) in targets) {
            for (place in difference.placesToChange(value)) {
                if (difference.field == TrackWriteField.START_DATE || difference.field == TrackWriteField.FINISH_DATE) {
                    val (start, finish) = datesAfter(place)
                    if (start != null && finish != null && start > finish) {
                        reversed = true
                        continue
                    }
                }
                if (place == null) {
                    local = local.with(difference.field, value)
                    changesLocal = true
                } else {
                    trackers[place] = trackers[place].orEmpty() + difference.field
                }
            }
        }
        return Plan(local, trackers, changesLocal, reversed)
    }

    /** The values to send, whatever this device keeps. */
    fun outbound(work: LocalTrackedWork, differences: List<Difference>, choices: Map<TrackWriteField, Value>): LocalTrackedWork =
        differences.fold(work) { result, difference ->
            difference.target(choices[difference.field])?.let { result.with(difference.field, it) } ?: result
        }

    fun localValue(field: TrackWriteField, work: LocalTrackedWork): Value? = when (field) {
        TrackWriteField.STATUS -> Value.Status(work.status)
        TrackWriteField.CHAPTER_PROGRESS -> work.lastChapterNumber?.takeIf { it > 0.0 }?.let(Value::Number)
        TrackWriteField.SCORE -> work.score?.let(Value::Number)
        TrackWriteField.START_DATE -> work.startDate?.toDay()
        TrackWriteField.FINISH_DATE -> work.finishDate?.toDay()
        else -> null
    }

    fun trackerValue(field: TrackWriteField, item: TrackItem): Value? {
        val metadata = LocalTrackingReconciliationPolicy.externalSnapshot(item.track ?: return null, item.tracker)
        return when (field) {
            TrackWriteField.STATUS -> metadata.status?.let(Value::Status)
            TrackWriteField.CHAPTER_PROGRESS -> metadata.chapterNumber?.takeIf { it > 0.0 }?.let(Value::Number)
            TrackWriteField.SCORE -> metadata.score?.let(Value::Number)
            TrackWriteField.START_DATE -> metadata.startDate?.toDay()
            TrackWriteField.FINISH_DATE -> metadata.finishDate?.toDay()
            else -> null
        }
    }

    private fun supports(field: TrackWriteField, item: TrackItem): Boolean = when (field) {
        TrackWriteField.SCORE -> item.tracker.getScoreList().isNotEmpty()
        TrackWriteField.START_DATE, TrackWriteField.FINISH_DATE -> item.tracker.supportsReadingDates
        else -> true
    }

    /** Whether sending [wanted] would leave the tracker as it is: it keeps whole chapters and its own score steps. */
    private fun holds(field: TrackWriteField, item: TrackItem, current: Value, wanted: Value): Boolean = when {
        current !is Value.Number || wanted !is Value.Number -> false
        field == TrackWriteField.CHAPTER_PROGRESS -> LocalTrackingReconciliationPolicy.exportChapter(wanted.number)?.toDouble() == current.number
        else -> {
            val track = item.track
            val sent = LocalTrackingReconciliationPolicy.scoreString(item.tracker, wanted.number)
            track != null && sent != null &&
                item.tracker.indexToScore(item.tracker.getScoreList().indexOf(sent)) == track.score
        }
    }

    private fun canHold(field: TrackWriteField, item: TrackItem, value: Value): Boolean = when {
        value !is Value.Number -> true
        // Chapter 0.5 would be sent as nothing read
        field == TrackWriteField.CHAPTER_PROGRESS -> (LocalTrackingReconciliationPolicy.exportChapter(value.number) ?: 0) > 0
        else -> LocalTrackingReconciliationPolicy.scoreString(item.tracker, value.number) != null
    }

    private fun Long.toDay() = Value.Day(toLocalTrackingDate().toTrackingPickerMillis())

    private fun LocalTrackedWork.with(field: TrackWriteField, value: Value): LocalTrackedWork = when (value) {
        is Value.Status -> copy(status = value.status)
        is Value.Number -> if (field == TrackWriteField.SCORE) copy(score = value.number) else copy(lastChapterNumber = value.number)
        is Value.Day -> if (field == TrackWriteField.START_DATE) copy(startDate = value.millis) else copy(finishDate = value.millis)
    }
}
