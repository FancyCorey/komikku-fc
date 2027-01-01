package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.tachiyomi.ui.manga.track.TrackingSyncPolicy.Value
import eu.kanade.test.DummyTracker
import exh.util.TrackWriteField
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class TrackingSyncPolicyTest {
    private val may = LocalDate.of(2021, 5, 12)
    private val june = LocalDate.of(2024, 6, 3)
    private fun LocalDate.utc() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun LocalDate.here() = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private val work = LocalTrackedWork(
        id = "work", title = "Work", normalizedTitle = "work", status = LocalTrackedWorkStatus.READING, lastChapterSource = null,
        lastChapterNumber = 42.0, lastChapterUrl = null, lastChapterLabel = null, lastProgressAt = null, createdAt = 1L, updatedAt = 1L,
    )

    private fun item(
        id: Long,
        chapter: Double = 42.0,
        status: Long = 1L,
        score: Double = 0.0,
        start: Long = 0L,
        finish: Long = 0L,
        dates: Boolean = true,
    ) = TrackItem(
        Track(
            id = id, mangaId = 1L, trackerId = id, remoteId = id, libraryId = null, title = "T", lastChapterRead = chapter,
            totalChapters = 0, status = status, score = score, remoteUrl = "", startDate = start, finishDate = finish, private = false,
        ),
        DummyTracker(id, "Tracker $id", supportsReadingDates = dates, val10PointScore = score),
    )

    private fun plan(work: LocalTrackedWork, items: List<TrackItem>, choices: Map<TrackWriteField, Value> = emptyMap()) =
        TrackingSyncPolicy.plan(work, items, TrackingSyncPolicy.differences(work, items), choices)

    @Test
    fun `nothing is offered when everything matches`() {
        val same = work.copy(startDate = may.utc(), score = 80.0)
        val items = listOf(item(1L, start = may.here(), score = 8.0), item(2L, start = may.utc(), score = 8.0))
        assertEquals(emptyList<Any>(), TrackingSyncPolicy.differences(same, items))
        // Trackers keep whole chapters
        assertEquals(emptyList<Any>(), TrackingSyncPolicy.differences(work.copy(lastChapterNumber = 42.5), listOf(item(1L))))
        assertEquals(emptyList<Any>(), TrackingSyncPolicy.differences(work, listOf(TrackItem(null, DummyTracker(9L, "Not linked")))))
    }

    @Test
    fun `a blank is filled on either side and never replaces a value`() {
        val items = listOf(item(1L, start = may.here()), item(2L))
        val plan = plan(work, items)
        assertEquals(may.utc(), plan.local.startDate)
        assertEquals(mapOf(2L to setOf(TrackWriteField.START_DATE)), plan.trackers)

        val kept = plan(work.copy(startDate = may.utc(), score = 80.0), listOf(item(2L)))
        assertFalse(kept.changesLocal)
        assertEquals(mapOf(2L to setOf(TrackWriteField.SCORE, TrackWriteField.START_DATE)), kept.trackers)
    }

    @Test
    fun `different values wait for a choice, whatever order the trackers are in`() {
        val here = work.copy(startDate = may.utc())
        val items = listOf(item(1L, start = may.here()), item(2L, start = june.here()), item(3L))
        for (order in listOf(items, items.reversed())) {
            val difference = TrackingSyncPolicy.differences(here, order).single()
            assertTrue(difference.needsChoice)
            assertEquals(setOf(Value.Day(may.utc()), Value.Day(june.utc())), difference.options.map { it.value }.toSet())
            assertTrue(plan(here, order).isEmpty)

            val chosen = plan(here, order, mapOf(TrackWriteField.START_DATE to Value.Day(june.utc())))
            assertEquals(june.utc(), chosen.local.startDate)
            assertEquals(setOf(1L, 3L), chosen.trackers.keys)
        }
    }

    @Test
    fun `trackers behind catch up, but one that is ahead needs a choice`() {
        val behind = plan(work, listOf(item(1L, chapter = 40.0), item(2L, chapter = 0.0), item(3L)))
        assertEquals(setOf(1L, 2L), behind.trackers.keys)
        assertFalse(behind.changesLocal)

        val ahead = listOf(item(1L, chapter = 50.0), item(2L, chapter = 40.0))
        assertTrue(plan(work, ahead).isEmpty)
        val chosen = plan(work, ahead, mapOf(TrackWriteField.CHAPTER_PROGRESS to Value.Number(50.0)))
        assertEquals(50.0, chosen.local.lastChapterNumber)
        assertEquals(setOf(2L), chosen.trackers.keys)
    }

    @Test
    fun `a chapter below one is not sent as nothing read`() {
        assertEquals(emptyList<Any>(), TrackingSyncPolicy.differences(work.copy(lastChapterNumber = 0.5), listOf(item(1L, chapter = 0.0))))
    }

    @Test
    fun `rereading on a tracker is neither blank nor replaced`() {
        assertEquals(emptyList<Any>(), TrackingSyncPolicy.differences(work, listOf(item(1L, status = 6L))))
        val other = TrackingSyncPolicy.differences(work, listOf(item(1L, status = 6L), item(2L, status = 5L))).single()
        assertEquals(listOf(null, 2L), other.options.flatMap { it.places })
        assertEquals(emptyList<Long?>(), other.blank)
    }

    @Test
    fun `a filled date never ends up after the other one`() {
        val items = listOf(item(1L, start = june.here()))
        val plan = plan(work.copy(finishDate = may.utc()), items)
        assertEquals(null, plan.local.startDate)
        assertEquals(emptyMap<Long, Any>(), plan.trackers)
        assertTrue(plan.datesReversed)
    }

    @Test
    fun `a tracker without dates is left out of them`() {
        assertEquals(emptyList<Any>(), TrackingSyncPolicy.differences(work.copy(startDate = may.utc()), listOf(item(1L, dates = false))))
    }
}
