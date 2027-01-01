package eu.kanade.domain.track.interactor

import eu.kanade.domain.chapter.interactor.SetReadStatus
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.store.DelayedTrackingStore
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.GroupTrackingMembershipCoordinator
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetMergedMangaById
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

/**
 * KMK: starts a finished manga over. Every place that remembers how far it was read has to start over with it,
 * because each of them marks chapters as read again: the trackers, local tracking and the manga's linked versions.
 */
class ReadAgain(
    private val getTracks: GetTracks,
    private val getTracker: (Long) -> Tracker?,
    private val setReadStatus: SetReadStatus,
    private val localTrackerRepository: LocalTrackerRepository,
    private val groupTargets: ConfirmedMangaGroupTargets,
    private val getMergedMangaById: GetMergedMangaById,
    private val delayedTrackingStore: DelayedTrackingStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** The trackers that will be changed, to say so before it happens. */
    suspend fun trackers(manga: Manga): List<Tracker> = linked(versions(manga)).map { it.second }.distinct()

    sealed interface Result {
        data object Done : Result
        data class Incomplete(val reset: List<String>, val failed: List<String> = emptyList()) : Result
    }

    /** A retry reads the saved links again. A tracker already at the beginning needs no second write. */
    suspend fun await(manga: Manga): Result = withNonCancellableContext {
        val reset = mutableSetOf<String>()
        val failed = mutableSetOf<String>()
        try {
            val versions = versions(manga)
            for ((track, tracker) in linked(versions)) {
                if (restart(track, tracker)) reset += tracker.name else failed += tracker.name
            }
            if (failed.isNotEmpty()) {
                return@withNonCancellableContext Result.Incomplete((reset - failed).toList(), failed.toList())
            }

            GroupTrackingMembershipCoordinator.withMembershipLock {
                versions.mapNotNull { localTrackerRepository.getWorkIdBySourceUrl(it.source, it.url) }.distinct()
                    .forEach { restartLocal(it) }
            }
            if (setReadStatus.resetForReread(versions) is SetReadStatus.Result.InternalError) {
                return@withNonCancellableContext Result.Incomplete(reset.toList())
            }
            Result.Done
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN) { "Couldn't finish starting over: ${e::class.simpleName}" }
            Result.Incomplete(reset.toList())
        }
    }

    private suspend fun versions(manga: Manga): List<Manga> =
        (groupTargets.await(manga) + getMergedMangaById.await(manga.id)).distinctBy { it.id }

    /** Versions often share an entry on a tracker. It only has to be changed once. */
    private suspend fun linked(versions: List<Manga>): List<Pair<Track, Tracker>> =
        versions.flatMap { getTracks.getByMangaId(it.id) }.distinctBy { it.trackerId to it.remoteId }.mapNotNull { track ->
            getTracker(track.trackerId)?.takeIf { it.isLoggedIn && it !is EnhancedTracker }?.let { track to it }
        }

    private suspend fun restart(track: Track, tracker: Tracker): Boolean = try {
        // Not every tracker knows rereading
        val status = tracker.getRereadingStatus().takeIf { it > 0 } ?: tracker.getReadingStatus()
        if (track.status != status || track.lastChapterRead > 0) {
            tracker.setRemoteStatus(track.toDbTrack().also { it.last_chapter_read = 0.0 }, status)
        }
        // Progress that was still waiting to be sent belongs to the last time it was read
        delayedTrackingStore.removeIfAtMost(track, Double.MAX_VALUE)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logcat(LogPriority.WARN) { "Couldn't start over on a tracker: ${e::class.simpleName}" }
        false
    }

    private suspend fun restartLocal(workId: String) {
        val work = localTrackerRepository.getWork(workId) ?: return
        localTrackerRepository.getSourceProgressForWork(workId).forEach {
            localTrackerRepository.deleteSourceProgress(workId, it.source, it.url)
        }
        localTrackerRepository.upsertWork(
            work.copy(
                status = LocalTrackedWorkStatus.READING,
                lastChapterSource = null,
                lastChapterNumber = null,
                lastChapterUrl = null,
                lastChapterLabel = null,
                lastProgressAt = null,
                finishDate = null,
                updatedAt = maxOf(work.updatedAt, now()),
            ),
        )
    }
}
