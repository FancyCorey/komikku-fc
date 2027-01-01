package eu.kanade.domain.track.model

import eu.kanade.domain.track.interactor.knownStartDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.track.model.Track
import java.time.LocalDate
import java.time.ZoneId

class KnownStartDateTest {
    private val today = LocalDate.of(2026, 12, 28)
    private val may = LocalDate.of(2021, 5, 12)
    private val june = LocalDate.of(2023, 6, 3)

    private fun oldest(vararg dates: KnownStartDate, finish: LocalDate? = null) = dates.toList().oldestUsable(finish, today)

    @Test
    fun `the oldest known day wins whatever the order`() {
        assertEquals(may, oldest(KnownStartDate(june), KnownStartDate(may)))
        assertEquals(may, oldest(KnownStartDate(may), KnownStartDate(june)))
        assertEquals(null, oldest())
    }

    @Test
    fun `impossible days are ignored`() {
        val impossible = arrayOf(KnownStartDate(LocalDate.of(1970, 1, 2)), KnownStartDate(today.plusDays(1)))
        assertEquals(null, oldest(*impossible))
        assertEquals(june, oldest(*impossible, KnownStartDate(june)))
    }

    @Test
    fun `an uncertain oldest day leaves the date empty instead of using a later one`() {
        val maybe = KnownStartDate(LocalDate.of(2021, 5, 1), exact = false)
        assertEquals(null, oldest(maybe, KnownStartDate(june)))
        assertEquals(maybe.date, oldest(maybe, KnownStartDate(maybe.date)))
        assertEquals(LocalDate.of(2020, 1, 9), oldest(maybe, KnownStartDate(LocalDate.of(2020, 1, 9))))
    }

    @Test
    fun `a start after the finish is not used`() {
        assertEquals(null, oldest(KnownStartDate(june), finish = may))
        assertEquals(may, oldest(KnownStartDate(may), finish = may))
    }

    @Test
    fun `only MyAnimeList's first of the month is uncertain`() {
        assertEquals(false, track(1L, LocalDate.of(2021, 5, 1)).knownStartDate()?.exact)
        assertEquals(true, track(1L, may).knownStartDate()?.exact)
        assertEquals(true, track(2L, LocalDate.of(2021, 5, 1)).knownStartDate()?.exact)
        assertEquals(null, track(2L, null).knownStartDate())
    }

    private fun track(tracker: Long, start: LocalDate?) = Track(
        id = 1L, mangaId = 1L, trackerId = tracker, remoteId = 1L, libraryId = null, title = "", lastChapterRead = 0.0,
        totalChapters = 0L, status = 1L, score = 0.0, remoteUrl = "",
        startDate = start?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L,
        finishDate = 0L, private = false,
    )
}
