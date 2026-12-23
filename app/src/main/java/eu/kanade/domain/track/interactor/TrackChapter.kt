package eu.kanade.domain.track.interactor

import android.content.Context
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.domain.track.service.DelayedTrackingUpdateJob
import eu.kanade.domain.track.store.DelayedTrackingStore
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.mdlist.MdList
import exh.md.utils.FollowStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.model.hasSameRemoteEntry
import kotlin.math.absoluteValue

// Automatic writes for the same remote entry must hold the lock across refresh, upload and persistence.
private val progressUploadLocks = List(64) { Mutex() }

internal suspend fun <T> Track.withProgressUploadLock(action: suspend () -> T): T {
    val entry = if (remoteId > 0) remoteId.hashCode() else remoteUrl.hashCode()
    val slot = ((31 * trackerId.hashCode() + entry) % progressUploadLocks.size).absoluteValue
    return progressUploadLocks[slot].withLock { action() }
}

class TrackChapter(
    private val getTracks: GetTracks,
    private val trackerManager: TrackerManager,
    private val insertTrack: InsertTrack,
    private val delayedTrackingStore: DelayedTrackingStore,
) {

    /**
     * Fetches updated tracking data from all logged in trackers.
     * Then update chapter progress to all trackers.
     * This does not update local chapters' read status.
     */
    suspend fun await(context: Context, mangaId: Long, chapterNumber: Double, setupJobOnFailure: Boolean = true) {
        withNonCancellableContext {
            val tracks = getTracks.await(mangaId)
            if (tracks.isEmpty()) return@withNonCancellableContext

            tracks.map { track ->
                async { updateBinding(context, track, chapterNumber, setupJobOnFailure) }
            }
                .awaitAll()
                .mapNotNull { it.exceptionOrNull() }
                .forEach { logcat(LogPriority.WARN, it) }
        }
    }

    internal suspend fun retry(context: Context, track: Track, item: DelayedTrackingStore.DelayedTrackingItem) {
        withNonCancellableContext {
            updateBinding(context, track, item.lastChapterRead.toDouble(), setupJobOnFailure = false, replay = item)
                .exceptionOrNull()
                ?.let { logcat(LogPriority.WARN, it) }
        }
    }

    private suspend fun updateBinding(
        context: Context,
        snapshot: Track,
        chapterNumber: Double,
        setupJobOnFailure: Boolean,
        replay: DelayedTrackingStore.DelayedTrackingItem? = null,
    ): Result<Unit> {
        val service = trackerManager.get(snapshot.trackerId) ?: return Result.success(Unit)
        val revision = service.signInRevision
        fun sameAccount() = service.isLoggedIn && service.signInRevision == revision
        return snapshot.withProgressUploadLock {
            if (!sameAccount()) return@withProgressUploadLock Result.success(Unit)
            val track = try {
                if (insertTrack.isCurrent(snapshot)) snapshot else insertTrack.findSavedBinding(snapshot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withProgressUploadLock Result.failure(e)
            } ?: return@withProgressUploadLock Result.success(Unit)
            if (replay != null && !replay.matches(track)) return@withProgressUploadLock Result.success(Unit)
            if (service is MdList && track.status == FollowStatus.UNFOLLOWED.long) {
                return@withProgressUploadLock Result.success(Unit)
            }
            val target = maxOf(chapterNumber, delayedTrackingStore.getTarget(track) ?: 0.0)
            if (target <= track.lastChapterRead || !sameAccount()) return@withProgressUploadLock Result.success(Unit)
            try {
                val response = service.refresh(track.toDbTrack()).toDomainTrack(idRequired = false)
                val refreshed = checkNotNull(response).copy(id = track.id)
                if (!track.hasSameRemoteEntry(refreshed) || track.mangaId != refreshed.mangaId) return@withProgressUploadLock Result.success(Unit)
                if (!insertTrack.isCurrent(track) || !sameAccount()) return@withProgressUploadLock Result.success(Unit)

                val updated = if (refreshed.lastChapterRead < target) {
                    val request = refreshed.copy(lastChapterRead = target).toDbTrack()
                    checkNotNull(service.update(request, true).toDomainTrack(idRequired = false)).copy(id = track.id)
                } else {
                    refreshed
                }
                if (!sameAccount()) return@withProgressUploadLock Result.success(Unit)
                if (insertTrack.updateIfUnchanged(track, updated)) {
                    delayedTrackingStore.removeIfAtMost(track, updated.lastChapterRead)
                    MirrorTrackToLinkedVersions({ getTracks }, { insertTrack }).await(updated)
                } else {
                    val current = getTracks.getById(track.id)
                    if (current != null && current.mangaId == track.mangaId && track.hasSameRemoteEntry(current) &&
                        current.lastChapterRead < target && sameAccount()
                    ) {
                        delayedTrackingStore.add(track, target)
                        if (setupJobOnFailure) DelayedTrackingUpdateJob.setupTask(context)
                    }
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Replay refreshes first, including when an upload succeeded but the local save failed.
                if (sameAccount()) {
                    delayedTrackingStore.add(track, target)
                    if (setupJobOnFailure) DelayedTrackingUpdateJob.setupTask(context)
                }
                Result.failure(e)
            }
        }
    }
}
