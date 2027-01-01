package eu.kanade.domain.track.interactor

import eu.kanade.domain.track.model.KnownStartDate
import eu.kanade.domain.track.model.oldestUsable
import eu.kanade.presentation.track.toLocalTrackingDate
import eu.kanade.tachiyomi.data.track.TrackerManager
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import java.time.LocalDate

/** KMK: when a manga was started, from the reading history, local tracking and the other linked trackers. */
class GetKnownStartDate(
    private val mangaRepository: MangaRepository,
    private val getHistory: GetHistory,
    private val getTracks: GetTracks,
    private val localTrackerRepository: LocalTrackerRepository,
) {
    /** @param finish the finish date the start has to fit, if there is one. */
    suspend fun await(mangaId: Long, exceptTrackerId: Long, finish: LocalDate?): LocalDate? {
        val history = getHistory.await(mangaId).mapNotNull { it.readAt?.time?.takeIf { time -> time > 0L } }.minOrNull()
        val manga = mangaRepository.getMangaById(mangaId)
        val local = localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url)
            ?.let { localTrackerRepository.getWork(it) }?.startDate
        val linked = getTracks.getByMangaId(mangaId).filter { it.trackerId != exceptTrackerId }.mapNotNull { it.knownStartDate() }
        return (listOfNotNull(history, local).map { KnownStartDate(it.toLocalTrackingDate()) } + linked).oldestUsable(finish)
    }
}

/** MyAnimeList sends a date it only knows the month of as the first day of that month. */
internal fun Track.knownStartDate(): KnownStartDate? = startDate.takeIf { it > 0L }?.toLocalTrackingDate()?.let {
    KnownStartDate(it, exact = trackerId != TrackerManager.MYANIMELIST || it.dayOfMonth != 1)
}
