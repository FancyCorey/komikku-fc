package eu.kanade.domain.track.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.track.Tracker
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.recs.matching.GroupTrackingMembershipCoordinator
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.model.TrackerChapterProgressMappingPolicy
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

/** Copies newer remote progress into the local-tracking work for the same source. */
class SyncLocalTrackingFromExternal(
    private val localTrackerRepository: LocalTrackerRepository,
    private val mangaRepository: MangaRepository,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val trackPreferences: TrackPreferences,
    private val sourcePreferences: SourcePreferences,
    private val recordLocalTrackedChapterProgress: RecordLocalTrackedChapterProgress? = null,
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks,
    private val identityAuthorizationResolver: CrossSourceIdentityAuthorizationResolver,
) {
    /** Accept a confirmed tracker status without importing chapter progress or attaching an edition. */
    internal suspend fun syncStatus(track: Track, tracker: Tracker) {
        if (!trackPreferences.autoSyncLocalTrackingFromTrackers().get()) return
        GroupTrackingMembershipCoordinator.withMembershipLock {
            val manga = mangaRepository.getMangaById(track.mangaId)
            val id = resolveWorkId(manga) ?: return@withMembershipLock
            val work = localTrackerRepository.getWork(id) ?: return@withMembershipLock
            if (trackPreferences.autoSyncLocalTrackingFromTrackers().get()) {
                synchronizeStatus(work, track, tracker, System.currentTimeMillis())
            }
        }
    }

    suspend fun sync(track: Track, tracker: Tracker? = null) {
        if (!trackPreferences.autoSyncLocalTrackingFromTrackers().get()) return

        val workId = GroupTrackingMembershipCoordinator.withMembershipLock {
            // Undo may have detached the edition while this import waited for the membership lock.
            kotlin.coroutines.coroutineContext[BatchProgressScope]?.checkFollowUp()
            val manga = mangaRepository.getMangaById(track.mangaId)
            val workId = resolveWorkId(manga) ?: return@withMembershipLock null
            val work = localTrackerRepository.getWork(workId) ?: return@withMembershipLock null
            val now = System.currentTimeMillis()
            tracker?.let { synchronizeStatus(work, track, it, now) }
            if (localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url) == null) {
                localTrackerRepository.upsertSource(
                    LocalTrackedWorkSource(
                        workId = work.id,
                        source = manga.source,
                        url = manga.url,
                        title = manga.title,
                        confidence = 100,
                        confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                        createdAt = work.createdAt,
                        updatedAt = now,
                    ),
                )
            }
            saveCachedProgress(manga, workId, track, now)
            workId
        } ?: return
        // Replay outside the membership lock because synchronize acquires it again.
        recordLocalTrackedChapterProgress?.synchronize(setOf(workId))
    }

    /** Batch setup imports progress into its own saved work, keeping the chosen local status. */
    internal suspend fun syncForBatch(
        track: Track,
        expectedWorkId: String,
        isCurrentLocked: suspend () -> Boolean,
    ): Boolean = importForBatch(track, expectedWorkId, null, isCurrentLocked)

    /** Import only. A recoverable start checkpoints each cached tracker before replaying progress once. */
    internal suspend fun importForBatch(
        track: Track,
        expectedWorkId: String,
        tracker: Tracker?,
        isCurrentLocked: suspend () -> Boolean,
    ): Boolean = GroupTrackingMembershipCoordinator.withMembershipLock {
        if (!isCurrentLocked()) return@withMembershipLock false
        if (!trackPreferences.autoSyncLocalTrackingFromTrackers().get()) return@withMembershipLock true
        val manga = mangaRepository.getMangaById(track.mangaId)
        val currentWorkId = localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url)
        if (currentWorkId != expectedWorkId) return@withMembershipLock false
        val now = System.currentTimeMillis()
        if (tracker != null) {
            val work = localTrackerRepository.getWork(expectedWorkId) ?: return@withMembershipLock false
            synchronizeStatus(work, track, tracker, now)
        }
        saveCachedProgress(manga, expectedWorkId, track, now)
        true
    }

    private suspend fun saveCachedProgress(manga: Manga, workId: String, track: Track, now: Long) {
        val trackerProgress = track.lastChapterRead
        if (!trackerProgress.isFinite()) return
        val chapter = TrackerChapterProgressMappingPolicy.resolve(
            chapters = getChaptersByMangaId.await(manga.id),
            trackerProgress = trackerProgress,
            allowReadingOrderFallback = trackPreferences.matchTrackerProgressByReadingOrder().get(),
        )
        if (chapter == null || chapter.chapterNumber < trackerProgress) {
            // Keep the shared boundary pending until a concrete chapter resolves it. A shorter
            // source still gets its own chapter row, while an ordinal match can resolve the work.
            localTrackerRepository.recordPendingProgress(
                workId = workId,
                source = manga.source,
                chapterNumber = trackerProgress,
                chapterLabel = "Chapter $trackerProgress",
                progressAt = now,
            )
        } else {
            localTrackerRepository.recordProgress(
                workId = workId,
                source = manga.source,
                chapterNumber = chapter.chapterNumber,
                chapterUrl = chapter.url,
                chapterLabel = chapter.name,
                progressAt = now,
            )
        }
        if (chapter == null) return
        localTrackerRepository.recordSourceProgress(
            LocalTrackedWorkSourceProgress(
                workId = workId,
                source = manga.source,
                url = manga.url,
                chapterNumber = chapter.chapterNumber,
                chapterUrl = chapter.url,
                chapterLabel = chapter.name,
                progressAt = now,
                updatedAt = now,
            ),
        )
    }

    /** Apply only safe automatic transitions; explicit paused/terminal local choices win. */
    private suspend fun synchronizeStatus(
        work: tachiyomi.domain.tracker.model.LocalTrackedWork,
        track: Track,
        tracker: Tracker,
        now: Long,
    ) {
        val targetStatus = when {
            track.status == tracker.getCompletionStatus() -> tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.COMPLETED
            track.status == tracker.getReadingStatus() -> tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.READING
            else -> null
        } ?: return
        val nextStatus = when (work.status) {
            tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.ON_HOLD,
            tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.DROPPED,
            tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.COMPLETED,
            -> if (targetStatus == tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.COMPLETED &&
                work.status == tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.COMPLETED
            ) {
                work.status
            } else {
                return
            }
            tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.PLANNED -> targetStatus
            tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.READING ->
                targetStatus.takeIf { it == tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.COMPLETED }
                    ?: work.status
        }
        if (nextStatus == work.status) return
        localTrackerRepository.upsertWork(
            work.copy(
                status = nextStatus,
                finishDate = track.finishDate.takeIf { nextStatus == tachiyomi.domain.tracker.model.LocalTrackedWorkStatus.COMPLETED && it > 0L }
                    ?: work.finishDate,
                updatedAt = maxOf(work.updatedAt, now),
            ),
        )
    }

    /**
     * Tracker rows can be refreshed for a source that is not the source currently attached to the
     * local work. Only an explicitly confirmed cross-source identity may bridge that gap; a legacy
     * group membership by itself must never create a local-tracking relationship.
     */
    private suspend fun resolveWorkId(manga: Manga): String? {
        localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url)?.let { return it }
        if (manga.source == 0L || !sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()) return null
        if (localTrackerRepository.isLocalTrackingExcluded(manga.source, manga.url)) return null
        val originLink = getCrossSourceMangaLinks.awaitBySourceUrl(manga.source, manga.url) ?: return null
        val confirmedMembers = identityAuthorizationResolver.confirmedGroupMembers(
            originSource = manga.source,
            originUrl = manga.url,
            members = getCrossSourceMangaLinks.awaitByGroupId(originLink.groupId),
        )
        val candidates = confirmedMembers.filterNot { it.source == 0L }.mapNotNull { member ->
            localTrackerRepository.getWorkIdBySourceUrl(member.source, member.url)
                ?.let { workId -> localTrackerRepository.getWork(workId)?.let { workId to it } }
        }
        return candidates.minWithOrNull(
            compareBy<Pair<String, tachiyomi.domain.tracker.model.LocalTrackedWork>> { it.second.createdAt }
                .thenBy { it.first },
        )?.first
    }

    /**
     * Replays tracker-originated progress through the confirmed-version mapping after all
     * external tracker rows have refreshed. Running this once per refresh batch avoids concurrent
     * reconciliation passes when a manga is connected to more than one tracker.
     */
    suspend fun synchronize() {
        if (!trackPreferences.autoSyncLocalTrackingFromTrackers().get()) return
        recordLocalTrackedChapterProgress?.synchronize()
    }

    /** The same replay for one manga's work(s) only. Opening or refreshing one manga never needs the whole library replayed. */
    suspend fun synchronizeFor(manga: Manga) {
        if (!trackPreferences.autoSyncLocalTrackingFromTrackers().get()) return
        recordLocalTrackedChapterProgress?.synchronizeFor(manga)
    }

    internal suspend fun synchronizeForCapturedVersions(manga: List<Manga>, current: suspend () -> Boolean): Boolean {
        if (!trackPreferences.autoSyncLocalTrackingFromTrackers().get()) return true
        return recordLocalTrackedChapterProgress?.synchronizeForCurrentMembership(
            manga,
            restrictToProvidedManga = true,
            isCurrentLocked = current,
        ) ?: true
    }

    suspend fun synchronizeForMangaId(mangaId: Long) {
        if (!trackPreferences.autoSyncLocalTrackingFromTrackers().get()) return
        val manga = try {
            mangaRepository.getMangaById(mangaId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        recordLocalTrackedChapterProgress?.synchronizeFor(manga)
    }
}
