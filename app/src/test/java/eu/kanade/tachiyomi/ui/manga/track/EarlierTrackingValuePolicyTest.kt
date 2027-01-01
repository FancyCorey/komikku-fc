package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.test.DummyTracker
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.EarlierTrackingValue
import tachiyomi.domain.tracker.model.EarlierTrackingValue.Field
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus

class EarlierTrackingValuePolicyTest {
    private val day = 86_400_000L
    private val work = LocalTrackedWork(
        id = "work", title = "Work", normalizedTitle = "work", status = LocalTrackedWorkStatus.READING, lastChapterSource = null,
        lastChapterNumber = 42.0, lastChapterUrl = null, lastChapterLabel = null, lastProgressAt = null, score = 85.0,
        startDate = 20_000 * day, createdAt = 1L, updatedAt = 1L,
    )
    private val item = TrackItem(
        Track(
            id = 1L, mangaId = 1L, trackerId = 2L, remoteId = 7L, libraryId = null, title = "T", lastChapterRead = 40.0,
            totalChapters = 0, status = 1L, score = 8.0, remoteUrl = "", startDate = 20_000 * day, finishDate = 0L, private = false,
        ),
        DummyTracker(2L, "Tracker", supportsReadingDates = true),
    )

    private fun local(field: Field, value: String, at: Long = 1L) = EarlierTrackingValue(null, null, field, value, at)
    private fun tracker(field: Field, value: String, remote: Long = 7L, id: Long = 2L) = EarlierTrackingValue(id, remote, field, value, 1L)
    private fun shown(vararg values: EarlierTrackingValue) = EarlierTrackingValuePolicy.restorable(values.toList(), work, listOf(item))

    @Test
    fun `only values that can still be put back are listed`() {
        val good = listOf(
            local(Field.SCORE, "80.0"),
            local(Field.STATUS, "PLANNED"),
            local(Field.START_DATE, "${19_000 * day}"),
            tracker(Field.SCORE, "7.0"),
            tracker(Field.STATUS, "6"),
            tracker(Field.START_DATE, "${19_000 * day}"),
        )
        assertEquals(good, shown(*good.toTypedArray()))
        assertEquals(
            emptyList<EarlierTrackingValue>(),
            shown(
                local(Field.SCORE, "85.0"),
                local(Field.START_DATE, "${20_000 * day}"),
                local(Field.STATUS, "UNKNOWN"),
                tracker(Field.CHAPTER, "40.0"),
                // Another entry was linked since, or the tracker was signed out
                tracker(Field.CHAPTER, "12.0", remote = 8L),
                tracker(Field.CHAPTER, "12.0", id = 3L),
                // The tracker's score steps have changed since
                tracker(Field.SCORE, "7.3"),
                tracker(Field.STATUS, "99"),
            ),
        )
    }

    @Test
    fun `a repeated value is listed once, with the newest change`() {
        assertEquals(listOf(9L), shown(local(Field.SCORE, "80.0", 9L), local(Field.SCORE, "80", 3L)).map { it.changedAt })
    }

    @Test
    fun `restoring changes only its own detail`() {
        assertEquals(work.copy(score = 80.0), EarlierTrackingValuePolicy.restored(work, local(Field.SCORE, "80.0")))
        assertEquals(work.copy(finishDate = 21_000 * day), EarlierTrackingValuePolicy.restored(work, local(Field.FINISH_DATE, "${21_000 * day}")))
        assertEquals(null, EarlierTrackingValuePolicy.restored(work, local(Field.SCORE, "NaN")))
    }
}
