package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.RecordLocalTrackedChapterProgress
import eu.kanade.domain.track.interactor.SyncLocalTrackingFromExternal
import eu.kanade.domain.track.interactor.knownStartDate
import eu.kanade.domain.track.model.KnownStartDate
import eu.kanade.domain.track.model.LocalTrackingActionPolicy
import eu.kanade.domain.track.model.oldestUsable
import eu.kanade.presentation.track.toLocalTrackingDate
import eu.kanade.presentation.track.toTrackingPickerMillis
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.all.MergedSource
import exh.recs.links.LocalTrackerAutoQueue
import exh.recs.matching.ConfirmedGroupJoinSynchronizer
import exh.recs.matching.ConfirmedGroupLocalTrackingPropagator
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.GroupTrackingMembershipCoordinator
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import tachiyomi.source.local.LocalSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.UUID

/**
 * One explicit tracking operation, retained with its retry checkpoint. Sharing may attach an
 * edition before the caller reaches its own save, so remember which mappings were missing first.
 */
internal class NewLocalTrackerLinks {
    private val checked = mutableSetOf<Long>()
    private var skipped = emptySet<Long>()

    fun exclude(ids: Set<Long>) {
        skipped = ids
        missing.removeAll { it.id in ids }
    }
    private val missing = mutableListOf<Manga>()

    suspend fun watch(manga: Manga, repository: LocalTrackerRepository, preferences: SourcePreferences) {
        if (manga.id <= 0 || manga.id in skipped || !checked.add(manga.id)) return
        try {
            if (!preferences.evaluationMode().get() && repository.getWorkIdBySourceUrl(manga.source, manga.url) == null) {
                missing += manga
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // An unknown previous mapping is never treated as a new one.
        }
    }

    suspend fun publish(
        repository: LocalTrackerRepository,
        preferences: SourcePreferences,
        enqueue: suspend (Long, String) -> Unit,
    ) {
        val remaining = missing.iterator()
        while (remaining.hasNext()) {
            val manga = remaining.next()
            try {
                val workId = repository.getWorkIdBySourceUrl(manga.source, manga.url) ?: continue
                if (workId.isNotBlank() && !repository.isLocalTrackingExcluded(manga.source, manga.url) &&
                    !preferences.evaluationMode().get()
                ) {
                    remaining.remove()
                    enqueue(manga.id, workId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Queue availability must not change the result of a committed local save.
                logcat(LogPriority.WARN) { "Automatic tracker linking unavailable" }
            }
        }
        missing.clear()
    }
}

// KMK v0.9.0 -->
/**
 * Starting local tracking for a manga, moved unchanged out of the Trackers sheet so the group picker and Track locally for
 * several manga create records exactly the way the sheet always has: the status worked out from what was read, one shared
 * record across the versions tracked together, seeded from the furthest read chapter, then the group's rating, chapter and
 * tracker entry shared.
 */
class StartLocalTracking(
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val confirmedMangaGroupTargets: ConfirmedMangaGroupTargets = Injekt.get(),
    private val confirmedGroupLocalTrackingPropagator: ConfirmedGroupLocalTrackingPropagator =
        ConfirmedGroupLocalTrackingPropagator(Injekt.get<LocalTrackerRepository>()),
    private val getHistory: GetHistory = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
    private val getTracks: GetTracks = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val syncLocalTrackingFromExternal: SyncLocalTrackingFromExternal = Injekt.get(),
    private val batchProgressReplay: suspend (Manga, suspend () -> Boolean) -> Boolean = { manga, current ->
        Injekt.get<RecordLocalTrackedChapterProgress>().synchronizeForCurrentMembership(
            listOf(manga),
            allowCrossSource = sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get(),
            isCurrentLocked = current,
        )
    },
    private val links: Lazy<GetCrossSourceMangaLinks> = lazy { Injekt.get<GetCrossSourceMangaLinks>() },
    private val groupSync: Lazy<ConfirmedGroupJoinSynchronizer> = lazy { ConfirmedGroupJoinSynchronizer() },
    // The queue owns account, incognito and link-mode checks, including verified group reuse.
    private val autoLinkExternalEnabled: () -> Boolean = { true },
    private val enqueue: suspend (Long, String) -> Unit = { id, workId -> LocalTrackerAutoQueue.enqueue(id, workId) },
) {
    private suspend fun NewLocalTrackerLinks.capture(targets: List<Manga>) {
        if (autoLinkExternalEnabled()) targets.forEach { watch(it, localTrackerRepository, sourcePreferences) }
    }

    internal suspend fun publishNewLinks(setup: BatchSetup) {
        if (autoLinkExternalEnabled()) setup.newLinks.publish(localTrackerRepository, sourcePreferences, enqueue)
    }

    /** The status a new record starts with, from reading history and the source's status. */
    suspend fun inferStatus(manga: Manga): LocalTrackedWorkStatus {
        val targets = if (localTrackerRepository.isLocalTrackingExcluded(manga.source, manga.url)) {
            listOf(manga)
        } else {
            trackingTargets(manga)
        }
        val chapterSets = targets.associateWith { getChaptersByMangaId.await(it.id) }
        val hasGenuineProgress = chapterSets.values.flatten().any { it.read || it.lastPageRead > 0L } ||
            targets.any { LocalTrackingHistoryProgressPolicy.resolve(getHistory.await(it.id)) != null }
        val hasReadFinalChapter = chapterSets.any { (target, chapters) ->
            val finalChapter = chapters.filter { it.isRecognizedNumber }.maxByOrNull { it.chapterNumber }
            target.status == SManga.COMPLETED.toLong() &&
                finalChapter != null && finalChapter.read
        }
        val inferredStatus = AutomaticLocalTrackingStatusPolicy.resolve(
            enabled = true,
            existingStatus = null,
            hasGenuineProgress = hasGenuineProgress,
            hasReadFinalChapter = hasReadFinalChapter,
            metadataStatusCompleted = targets.any { it.status == SManga.COMPLETED.toLong() },
        )
        return inferredStatus
    }

    /** Creates or joins the record for [manga] (and the versions tracked with it); returns those versions. */
    suspend fun create(manga: Manga, status: LocalTrackedWorkStatus): List<Manga> {
        val targets = trackingTargets(manga)
        return saveAndNotify(manga, status, targets, finishSetup = false) ?: listOf(manga)
    }

    /** A null result means a restart was saved and needs no group or tracker follow-up. */
    private suspend fun create(
        manga: Manga,
        status: LocalTrackedWorkStatus,
        targets: List<Manga>,
        pending: PendingStart?,
    ): List<Manga>? {
        val now = System.currentTimeMillis()
        val restarted = GroupTrackingMembershipCoordinator.withMembershipLock {
            restartIfExcludedLocked(manga, status, pending, now)
        }
        if (restarted) return null
        if (manga.source == LocalSource.ID) {
            if (pending?.localSourceSaved != true) {
                val work = newWork(manga, pending?.newWorkId ?: UUID.randomUUID().toString(), status, seed(targets, now), now)
                GroupTrackingMembershipCoordinator.withMembershipLock {
                    localTrackerRepository.saveStandaloneLocalTracking(work, sourceFor(manga, work.id, now, now))
                }
                pending?.localSourceSaved = true
            }
            if (pending != null) {
                pending.savedSources[manga.source to manga.url] =
                    checkNotNull(localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url))
            }
            return targets
        }
        // Reuse an already tracked sibling before creating the current source's work.
        // Without this pre-attachment, iterating origin-first can create a second work
        // and leave the confirmed group split instead of sharing one local tracker row.
        if (targets.size > 1 && pending?.preparedSiblings != true) {
            confirmedGroupLocalTrackingPropagator.propagateIfAnyTracked(
                targets,
                enabled = sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get(),
            )
            pending?.preparedSiblings = true
        }
        return GroupTrackingMembershipCoordinator.withMembershipLock {
            if (restartIfExcludedLocked(manga, status, pending, now)) return@withMembershipLock null
            val currentTargets = targets.filter { target ->
                target.id == manga.id || !localTrackerRepository.isLocalTrackingExcluded(target.source, target.url)
            }
            saveTrackingSources(manga, status, currentTargets, pending, now)
            currentTargets
        }
    }

    private suspend fun saveTrackingSources(
        manga: Manga,
        status: LocalTrackedWorkStatus,
        targets: List<Manga>,
        pending: PendingStart?,
        now: Long,
    ) {
        // Seed a newly created shared work from the latest read across the confirmed
        // versions. Reading one version must not lose progress when tracking another.
        // KMK v0.8.24: chapters marked read further than anything with reading history (marked by hand, restored
        // or synced) count too; see LocalTrackingHistoryProgressPolicy.seed.
        val seed = seed(targets, now)
        var sharedWorkId = localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url)
        var sharedWorkInitialized = pending?.savedSources?.isNotEmpty() == true
        for (target in targets) {
            val key = target.source to target.url
            if (pending?.savedSources?.containsKey(key) == true) continue
            val existingId = localTrackerRepository.getWorkIdBySourceUrl(target.source, target.url)
            val workId = existingId ?: sharedWorkId ?: (pending?.newWorkId ?: UUID.randomUUID().toString()).also { sharedWorkId = it }
            val existingWork = existingId?.let { localTrackerRepository.getWork(it) }
            if (existingWork != null) {
                sharedWorkInitialized = true
                if (sharedWorkId == null) sharedWorkId = existingId
                if (pending?.savedWorks?.contains(workId) != true) {
                    localTrackerRepository.upsertWork(
                        existingWork.copy(
                            status = status,
                            startDate = LocalTrackingActionPolicy.startDateForStatus(status, now, existingWork),
                            finishDate = LocalTrackingActionPolicy.finishDateForStatus(status, now, existingWork),
                            updatedAt = now,
                        ),
                    )
                    pending?.savedWorks?.add(workId)
                }
            } else if (!sharedWorkInitialized) {
                val work = newWork(target, workId, status, seed, now)
                if (pending != null) {
                    localTrackerRepository.migrateSourceRelationship(sourceFor(target, workId, now, now), null, work)
                    pending.savedWorks += workId
                    pending.savedSources[key] = workId
                    sharedWorkInitialized = true
                    continue
                }
                localTrackerRepository.upsertWork(work)
                sharedWorkInitialized = true
            }
            localTrackerRepository.upsertSource(sourceFor(target, workId, existingWork?.createdAt ?: now, now))
            pending?.savedSources?.put(key, workId)
        }
    }

    private suspend fun restartIfExcludedLocked(
        manga: Manga,
        status: LocalTrackedWorkStatus,
        pending: PendingStart?,
        now: Long,
    ): Boolean {
        if (!localTrackerRepository.isLocalTrackingExcluded(manga.source, manga.url)) return false
        val shared = restartWorkLocked(manga)
        val workId = saveRestartLocked(manga, status, shared, pending?.newWorkId, now)
        pending?.restartedWorkId = workId
        return true
    }

    private suspend fun restartWorkLocked(manga: Manga): LocalTrackedWork? {
        if (manga.source == LocalSource.ID || !sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()) {
            return null
        }
        return confirmedGroupLocalTrackingPropagator.singleConfirmedWorkForRestartLocked(manga)
    }

    private suspend fun saveRestartLocked(
        manga: Manga,
        status: LocalTrackedWorkStatus?,
        shared: LocalTrackedWork?,
        newWorkId: String?,
        now: Long,
    ): String {
        if (shared != null) {
            // A status chosen while restarting this edition must not change the sibling's work.
            localTrackerRepository.upsertSource(sourceFor(manga, shared.id, shared.createdAt, now))
            return shared.id
        }
        val work = newWork(manga, newWorkId ?: UUID.randomUUID().toString(), checkNotNull(status), seed(listOf(manga), now), now, fromTrackers = false)
        localTrackerRepository.migrateSourceRelationship(sourceFor(manga, work.id, now, now), null, work)
        return work.id
    }

    /** After creating: replays progress for this manga and shares the group with the versions tracked together. */
    suspend fun finish(manga: Manga, targets: List<Manga>) {
        syncLocalTrackingFromExternal.synchronizeFor(manga)
        if (targets.size > 1) syncTrackedVersions(manga, targets)
    }

    suspend fun start(manga: Manga, status: LocalTrackedWorkStatus) {
        saveAndNotify(manga, status, trackingTargets(manga), finishSetup = true)
    }

    private suspend fun saveAndNotify(
        manga: Manga,
        status: LocalTrackedWorkStatus,
        targets: List<Manga>,
        finishSetup: Boolean,
    ): List<Manga>? {
        val newLinks = NewLocalTrackerLinks()
        newLinks.capture(targets)
        val saved = create(manga, status, targets, null)
        // A restart changes this edition only. Do not replay or import into siblings.
        if (finishSetup && saved != null) {
            importCachedTracks(manga)
            finish(manga, saved)
        }
        newLinks.publish(localTrackerRepository, sourcePreferences, enqueue)
        return saved
    }

    class PendingStart(val status: LocalTrackedWorkStatus) {
        internal val newLinks = NewLocalTrackerLinks()
        internal var restartedWorkId: String? = null
        internal val newWorkId = UUID.randomUUID().toString()
        internal var targets: Set<Pair<Long, String>>? = null
        internal val savedSources = mutableMapOf<Pair<Long, String>, String>()
        internal val savedWorks = mutableSetOf<String>()
        internal var localSourceSaved = false
        internal var preparedSiblings = false
        internal val importedTrackers = mutableSetOf<Long>()
        internal var importsComplete = false
        internal var replayComplete = false
        internal var sharingGroupId: String? = null
        internal val sharingProgress = ConfirmedGroupJoinSynchronizer.JoinProgress()
        internal var sharingComplete = false
    }

    /** A source mapping can exist before importing cached trackers and replaying progress finish. */
    suspend fun resumeStart(manga: Manga, pending: PendingStart): Boolean {
        pending.restartedWorkId?.let { workId ->
            val unchanged = localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url) == workId
            if (unchanged) pending.newLinks.publish(localTrackerRepository, sourcePreferences, enqueue)
            return unchanged
        }
        val targets = trackingTargets(manga)
        val keys = targets.map { it.source to it.url }.toSet()
        if (pending.targets != null && pending.targets != keys) return false
        pending.targets = keys
        suspend fun sameSources() = pending.savedSources.all { (source, workId) ->
            localTrackerRepository.getWorkIdBySourceUrl(source.first, source.second) == workId
        }
        if (!sameSources()) return false
        pending.newLinks.capture(targets)
        if (pending.savedSources.keys != keys && create(manga, pending.status, targets, pending) == null) {
            pending.newLinks.publish(localTrackerRepository, sourcePreferences, enqueue)
            return true
        }
        if (!pending.importsComplete) {
            val workId = pending.savedSources.getValue(manga.source to manga.url)
            for (item in cachedTrackItems(manga)) {
                val track = item.track ?: continue
                if (track.trackerId in pending.importedTrackers) continue
                if (!syncLocalTrackingFromExternal.importForBatch(track, workId, item.tracker) { sameSources() }) return false
                pending.importedTrackers += track.trackerId
            }
            pending.importsComplete = true
        }
        suspend fun currentTargets() = trackingTargets(manga).map { it.source to it.url }.toSet() == keys && sameSources()
        if (!pending.replayComplete) {
            if (targets.size > 1) {
                if (!syncLocalTrackingFromExternal.synchronizeForCapturedVersions(targets) { currentTargets() }) return false
            } else {
                syncLocalTrackingFromExternal.synchronizeFor(manga)
            }
            pending.replayComplete = true
        }
        if (targets.size > 1 && !pending.sharingComplete) {
            val groupId = links.value.awaitBySourceUrl(manga.source, manga.url)?.groupId ?: return false
            if (pending.sharingGroupId != null && pending.sharingGroupId != groupId) return false
            pending.sharingGroupId = groupId
            val outcome = groupSync.value.resumeTrackedVersions(groupId, keys, pending.sharingProgress) {
                links.value.awaitBySourceUrl(manga.source, manga.url)?.groupId == groupId &&
                    currentTargets()
            }
            if (outcome.membershipChanged || outcome.rejected.isNotEmpty()) return false
            // false from resumeStart means a stale selection. An incomplete write keeps the same retry checkpoint.
            check(outcome.sharingComplete) { "Tracked versions sharing is incomplete" }
            pending.sharingComplete = true
        }
        pending.newLinks.publish(localTrackerRepository, sourcePreferences, enqueue)
        return true
    }

    class BatchSetup(
        internal val workId: String = UUID.randomUUID().toString(),
        internal val originOnly: Boolean = false,
        internal val existingWorkId: String? = null,
    ) {
        internal val importedTrackers = mutableSetOf<Long>()
        internal val newLinks = NewLocalTrackerLinks()
        internal var restartedWorkId: String? = null
    }

    enum class BatchSetupResult { NEEDS_STATUS, MEMBERSHIP_CHANGED, COMPLETE }

    /** Start only the reviewed editions in this group. Existing local works and their progress stay intact. */
    suspend fun startNewGroupMembers(
        groupId: String,
        editions: List<Manga>,
        status: LocalTrackedWorkStatus,
    ): Set<tachiyomi.domain.taste.model.CrossSourceRecordKey> =
        GroupTrackingMembershipCoordinator.withMembershipLock {
            val members = links.value.awaitByGroupId(groupId)
            val memberKeys = members.map { it.source to it.url }.toSet()
            val candidates = editions.distinctBy { it.source to it.url }
                .filter { (it.source to it.url) in memberKeys }
                .filter {
                    localTrackerRepository.getWorkIdBySourceUrl(it.source, it.url) == null &&
                        !localTrackerRepository.isLocalTrackingExcluded(it.source, it.url)
                }
            val existingWorkIds = members.mapNotNull { localTrackerRepository.getWorkIdBySourceUrl(it.source, it.url) }.toSet()
            val shareNewWork = existingWorkIds.isEmpty() &&
                sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()
            val now = System.currentTimeMillis()
            var sharedWork: LocalTrackedWork? = null
            buildSet {
                for (manga in candidates) {
                    try {
                        val newLinks = NewLocalTrackerLinks()
                        newLinks.capture(listOf(manga))
                        val work = sharedWork ?: newWork(manga, UUID.randomUUID().toString(), status, seed(listOf(manga), now), now)
                        localTrackerRepository.migrateSourceRelationship(
                            sourceFor(manga, work.id, work.createdAt, now),
                            progress = null,
                            work = work.takeIf { sharedWork == null },
                        )
                        if (shareNewWork) sharedWork = work
                        add(tachiyomi.domain.taste.model.CrossSourceRecordKey(manga.source, manga.url))
                        newLinks.publish(localTrackerRepository, sourcePreferences, enqueue)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        logcat(LogPriority.WARN) { "Could not start tracking a selected group member" }
                    }
                }
            }
        }

    /** Retry missing local writes while preserving work and source rows that already exist. */
    suspend fun completeBatchSetup(
        manga: Manga,
        status: LocalTrackedWorkStatus?,
        setup: BatchSetup,
        isCurrentLocked: suspend () -> Boolean,
    ): BatchSetupResult {
        var ownsWork = false
        val saved = GroupTrackingMembershipCoordinator.withMembershipLock {
            if (!isCurrentLocked()) return@withMembershipLock BatchSetupResult.MEMBERSHIP_CHANGED
            setup.restartedWorkId?.let { workId ->
                return@withMembershipLock if (localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url) == workId) {
                    BatchSetupResult.COMPLETE
                } else {
                    BatchSetupResult.MEMBERSHIP_CHANGED
                }
            }
            setup.newLinks.capture(listOf(manga))
            if (localTrackerRepository.isLocalTrackingExcluded(manga.source, manga.url)) {
                val shared = if (!setup.originOnly || setup.existingWorkId != null) restartWorkLocked(manga) else null
                if (setup.existingWorkId != null && shared?.id != setup.existingWorkId) {
                    return@withMembershipLock BatchSetupResult.MEMBERSHIP_CHANGED
                }
                if (shared == null && status == null) return@withMembershipLock BatchSetupResult.NEEDS_STATUS
                setup.restartedWorkId = saveRestartLocked(manga, status, shared, setup.workId, System.currentTimeMillis())
                return@withMembershipLock BatchSetupResult.COMPLETE
            }
            val targets = if (setup.originOnly) listOf(manga) else trackingTargets(manga)
            setup.newLinks.capture(targets)
            val current = targets.associateWith { localTrackerRepository.getWorkIdBySourceUrl(it.source, it.url) }
            val existing = (current.values + setup.existingWorkId).filterNotNull().distinct().mapNotNull { localTrackerRepository.getWork(it) }
            if (setup.existingWorkId != null && existing.none { it.id == setup.existingWorkId }) {
                return@withMembershipLock BatchSetupResult.MEMBERSHIP_CHANGED
            }
            val created = existing.isEmpty()
            val work = existing.firstOrNull { it.id == current[manga] }
                ?: existing.minWithOrNull(compareBy<LocalTrackedWork> { it.createdAt }.thenBy { it.id })
                ?: run {
                    if (status == null) return@withMembershipLock BatchSetupResult.NEEDS_STATUS
                    val now = System.currentTimeMillis()
                    val newWork = newWork(manga, setup.workId, status, seed(targets, now), now)
                    // Save the work and its first source together so retry cannot strand a new work.
                    localTrackerRepository.migrateSourceRelationship(
                        sourceFor(manga, newWork.id, now, now),
                        progress = null,
                        work = newWork,
                    )
                    newWork
                }
            ownsWork = work.id == setup.workId
            val now = System.currentTimeMillis()
            for ((target, workId) in current) {
                if (workId != null || (target == manga && created)) continue
                localTrackerRepository.upsertSource(sourceFor(target, work.id, work.createdAt, now))
            }
            BatchSetupResult.COMPLETE
        }
        if (saved != BatchSetupResult.COMPLETE) return saved
        if (setup.restartedWorkId != null) {
            publishNewLinks(setup)
            return saved
        }
        if (ownsWork) {
            for (item in cachedTrackItems(manga)) {
                val track = item.track ?: continue
                if (track.trackerId in setup.importedTrackers) continue
                if (!syncLocalTrackingFromExternal.syncForBatch(track, setup.workId, isCurrentLocked)) {
                    return BatchSetupResult.MEMBERSHIP_CHANGED
                }
                setup.importedTrackers += track.trackerId
            }
        }
        // Cross-source replay may attach existing versions. Fold setup only owns the incoming title.
        if (!setup.originOnly && !batchProgressReplay(manga, isCurrentLocked)) {
            return BatchSetupResult.MEMBERSHIP_CHANGED
        }
        publishNewLinks(setup)
        return BatchSetupResult.COMPLETE
    }

    private suspend fun trackingTargets(manga: Manga): List<Manga> {
        if (manga.source == LocalSource.ID || !sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()) {
            return listOf(manga)
        }
        return confirmedMangaGroupTargets.await(manga).filter { target ->
            target.source != LocalSource.ID &&
                (target.id == manga.id || !localTrackerRepository.isLocalTrackingExcluded(target.source, target.url))
        }
    }

    private suspend fun seed(targets: List<Manga>, now: Long): LocalTrackingHistoryProgressPolicy.Seed<Manga>? {
        return LocalTrackingHistoryProgressPolicy.seed(
            targets.map { target ->
                LocalTrackingHistoryProgressPolicy.VersionProgress(
                    version = target,
                    history = getHistory.await(target.id),
                    chapters = getChaptersByMangaId.await(target.id),
                )
            },
            now = now,
        )
    }

    private suspend fun newWork(
        manga: Manga,
        workId: String,
        status: LocalTrackedWorkStatus,
        seed: LocalTrackingHistoryProgressPolicy.Seed<Manga>?,
        now: Long,
        fromTrackers: Boolean = true,
    ) = LocalTrackedWork(
        id = workId,
        title = manga.title,
        normalizedTitle = manga.title.trim().lowercase(),
        status = status,
        lastChapterSource = seed?.let { it.version.source },
        lastChapterNumber = seed?.chapter?.takeIf { it.isRecognizedNumber }?.chapterNumber,
        lastChapterUrl = seed?.chapter?.url,
        lastChapterLabel = seed?.chapter?.name,
        lastProgressAt = seed?.progressAt,
        startDate = newStartDate(manga, status, seed, now, fromTrackers),
        finishDate = LocalTrackingActionPolicy.finishDateWhenAdded(status, now, seed?.firstReadAt),
        createdAt = now,
        updatedAt = now,
    )

    /**
     * The oldest day known from the reading history and the linked trackers. Today only if nothing was read anywhere yet.
     * When the trackers can't be looked up, tracking still starts, without guessing a date.
     */
    private suspend fun newStartDate(
        manga: Manga,
        status: LocalTrackedWorkStatus,
        seed: LocalTrackingHistoryProgressPolicy.Seed<Manga>?,
        now: Long,
        fromTrackers: Boolean,
    ): Long? {
        val firstRead = seed?.firstReadAt
        var readElsewhere = false
        val fromLinks = try {
            val linked = if (fromTrackers) cachedTrackItems(manga).mapNotNull { it.track } else emptyList()
            readElsewhere = linked.any { it.lastChapterRead > 0 }
            linked.mapNotNull { it.knownStartDate() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "KMK tracking: could not look up the linked trackers' start dates" }
            return firstRead
        }
        val known = listOfNotNull(firstRead?.let { KnownStartDate(it.toLocalTrackingDate()) }) + fromLinks
        val oldest = known.oldestUsable()
        return when {
            oldest != null -> firstRead?.takeIf { it.toLocalTrackingDate() == oldest } ?: oldest.toTrackingPickerMillis()
            known.isNotEmpty() || seed != null || readElsewhere -> null
            else -> now.takeIf { status != LocalTrackedWorkStatus.PLANNED }
        }
    }

    private fun sourceFor(manga: Manga, workId: String, createdAt: Long, now: Long) = LocalTrackedWorkSource(
        workId = workId,
        source = manga.source,
        url = manga.url,
        title = manga.title,
        confidence = 100,
        confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
        createdAt = createdAt,
        updatedAt = now,
    )

    private suspend fun cachedTrackItems(manga: Manga) =
        getTracks.await(manga.id).toLocalTrackItems(manga.id, manga.source, trackerManager, sourceManager)

    private suspend fun importCachedTracks(manga: Manga) {
        for (item in cachedTrackItems(manga)) {
            item.track?.let { syncLocalTrackingFromExternal.sync(it, item.tracker) }
        }
    }

    private suspend fun syncTrackedVersions(manga: Manga, targets: List<Manga>) {
        try {
            val groupId = links.value.awaitBySourceUrl(manga.source, manga.url)?.groupId ?: return
            groupSync.value.onLocalTrackingStarted(groupId, targets.map { it.source to it.url })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "KMK tracking: could not share the group with the tracked versions" }
        }
    }
}
// KMK <--

internal suspend fun List<Track>.toLocalTrackItems(
    mangaId: Long,
    sourceId: Long,
    trackerManager: TrackerManager,
    sourceManager: SourceManager,
): List<TrackItem> {
    return trackerManager.loggedInTrackers().eligibleLocalTrackers(mangaId, sourceId, sourceManager)
        .map { service -> TrackItem(find { it.trackerId == service.id }, service) }
}

internal suspend fun List<Tracker>.eligibleLocalTrackers(
    mangaId: Long,
    sourceId: Long,
    sourceManager: SourceManager,
): List<Tracker> {
    val source = sourceManager.getOrStub(sourceId)
    val sources = if (source is MergedSource) sourceManager.getMergedSources(mangaId) else listOf(source)
    return filter { (it as? EnhancedTracker)?.accept(sources) ?: true }
}
