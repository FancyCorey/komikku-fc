package eu.kanade.domain.track.interactor

import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.source.model.SManga
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.recs.matching.GroupTrackingMembershipCoordinator
import kotlinx.coroutines.flow.first
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.AlternateSourceBridge
import tachiyomi.domain.taste.repository.AlternateSourceBridgeRepository
import tachiyomi.domain.tracker.model.LocalTrackedProgressInheritancePolicy
import tachiyomi.domain.tracker.model.LocalTrackedProgressSourceMappingPolicy
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.model.TrackerChapterProgressMappingPolicy
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.UUID

class RecordLocalTrackedChapterProgress(
    private val localTrackerRepository: LocalTrackerRepository,
    private val trackPreferences: TrackPreferences = Injekt.get(),
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val identityAuthorizationResolver: CrossSourceIdentityAuthorizationResolver =
        CrossSourceIdentityAuthorizationResolver(),
    private val alternateSourceBridgeRepository: AlternateSourceBridgeRepository = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val chapterRepository: ChapterRepository = Injekt.get(),
) {

    suspend fun await(manga: Manga, chapter: Chapter, progressAt: Long = System.currentTimeMillis()) =
        withNonCancellableContext {
            GroupTrackingMembershipCoordinator.withMembershipLock {
                val exactWorkId = localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url)
                // A confirmed sibling may own the local work before the source being read has been
                // attached to it. Resolve that work before recording progress so reading the sibling
                // does not silently become untracked.
                if (exactWorkId == null && (manga.source == 0L || !trackPreferences.autoInheritLocalProgress().get())) {
                    return@withMembershipLock
                }
                val workId = exactWorkId ?: resolveConfirmedWorkId(manga) ?: return@withMembershipLock
                val existingWork = localTrackerRepository.getWork(workId)
                if (exactWorkId == null && existingWork != null) {
                    localTrackerRepository.upsertSource(
                        LocalTrackedWorkSource(
                            workId = existingWork.id,
                            source = manga.source,
                            url = manga.url,
                            title = manga.title,
                            confidence = 100,
                            confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                            createdAt = existingWork.createdAt,
                            updatedAt = progressAt,
                        ),
                    )
                }
                val chapterNumber = chapter.chapterNumber.takeIf { chapter.isRecognizedNumber }
                existingWork?.takeIf {
                    LocalTrackedProgressInheritancePolicy.acceptsAggregateProgress(
                        target = it,
                        chapterNumber = chapterNumber,
                        progressAt = progressAt,
                    )
                }?.let { work ->
                    val completedAtFinalChapter = manga.status == SManga.COMPLETED.toLong() &&
                        chapter.isRecognizedNumber &&
                        chapterRepository.getChapterByMangaId(manga.id)
                            .filter { it.isRecognizedNumber }
                            .maxOfOrNull { it.chapterNumber }
                            ?.let { finalChapter -> chapter.chapterNumber >= finalChapter } == true
                    val status = when {
                        work.status == LocalTrackedWorkStatus.ON_HOLD || work.status == LocalTrackedWorkStatus.DROPPED -> work.status
                        completedAtFinalChapter -> LocalTrackedWorkStatus.COMPLETED
                        else -> LocalTrackedProgressInheritancePolicy.statusAfterProgress(work.status)
                    }
                    val startDate = LocalTrackedProgressInheritancePolicy.startDateAfterProgress(work, progressAt)
                    if (status != work.status || work.startDate != startDate ||
                        (status != LocalTrackedWorkStatus.COMPLETED && work.finishDate != null)
                    ) {
                        localTrackerRepository.upsertWork(
                            work.copy(
                                status = status,
                                startDate = startDate,
                                finishDate = work.finishDate.takeIf { status == LocalTrackedWorkStatus.COMPLETED }
                                    ?: progressAt.takeIf { status == LocalTrackedWorkStatus.COMPLETED },
                                updatedAt = maxOf(work.updatedAt, progressAt),
                            ),
                        )
                    }
                }
                // Metadata uses the pre-progress snapshot; save it before recording the new chapter.
                localTrackerRepository.recordProgress(
                    workId = workId,
                    source = manga.source,
                    chapterNumber = chapterNumber,
                    chapterUrl = chapter.url,
                    chapterLabel = chapter.name,
                    progressAt = progressAt,
                )
                localTrackerRepository.recordSourceProgress(
                    LocalTrackedWorkSourceProgress(
                        workId = workId,
                        source = manga.source,
                        url = manga.url,
                        chapterNumber = chapterNumber,
                        chapterUrl = chapter.url,
                        chapterLabel = chapter.name,
                        progressAt = progressAt,
                        updatedAt = progressAt,
                    ),
                )
                if (!trackPreferences.autoInheritLocalProgress().get()) return@withMembershipLock
                propagate(
                    origin = manga,
                    originWork = localTrackerRepository.getWork(workId),
                    originChapterUrl = chapter.url,
                    originChapterNumber = chapterNumber,
                    progressAt = progressAt,
                )
            }
        }

    /** On hold and Dropped are choices; only the user changes them, and reading on this device already respects that. */
    private fun keepsChosenStatus(status: LocalTrackedWorkStatus): LocalTrackedWorkStatus? =
        status.takeIf { it == LocalTrackedWorkStatus.ON_HOLD || it == LocalTrackedWorkStatus.DROPPED }

    /** Finds the existing local work for a confirmed sibling when the current source is new. */
    private suspend fun resolveConfirmedWorkId(manga: Manga): String? {
        if (localTrackerRepository.isLocalTrackingExcluded(manga.source, manga.url)) return null
        if (manga.source == 0L) return null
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
     * Replays the saved progress of the work(s) these manga belong to, not of every tracked work. Opening one manga or tracking
     * its other versions only ever changes its own record, so replaying the whole library there only made each of them slow.
     */
    suspend fun synchronizeFor(manga: Collection<Manga>) {
        synchronizeForCurrentMembership(manga) { true }
    }

    internal suspend fun synchronizeForCurrentMembership(
        manga: Collection<Manga>,
        allowCrossSource: Boolean = true,
        attachUntrackedVersions: Boolean = true,
        restrictToProvidedManga: Boolean = false,
        isCurrentLocked: suspend () -> Boolean,
    ): Boolean = GroupTrackingMembershipCoordinator.withMembershipLock {
        if (!isCurrentLocked()) return@withMembershipLock false
        val ids = manga.flatMap { m ->
            listOfNotNull(
                localTrackerRepository.getWorkIdBySourceUrl(m.source, m.url),
                if (allowCrossSource && !restrictToProvidedManga) resolveConfirmedWorkId(m) else null,
            )
        }.toSet()
        val recipients = if (restrictToProvidedManga) manga.mapTo(mutableSetOf()) { it.source to it.url } else null
        synchronizeLocked(ids, allowCrossSource, attachUntrackedVersions, recipients)
        true
    }

    suspend fun synchronizeFor(manga: Manga) = synchronizeFor(listOf(manga))

    /** A new group may inherit progress without updating any already-tracked edition. */
    internal suspend fun shareWithNewGroupMembers(
        donors: List<Manga>,
        recipients: List<Manga>,
        isCurrentLocked: suspend () -> Boolean,
    ): Boolean = GroupTrackingMembershipCoordinator.withMembershipLock {
        if (!isCurrentLocked()) return@withMembershipLock false
        val donorsByWork = donors.mapNotNull { manga ->
            localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url)?.let { it to manga }
        }.groupBy({ it.first }, { it.second })
        for ((workId, editions) in donorsByWork) {
            val work = localTrackerRepository.getWork(workId) ?: continue
            val targets = recipients.filter {
                localTrackerRepository.getWorkIdBySourceUrl(it.source, it.url) == workId
            }.mapTo(mutableSetOf()) { it.source to it.url }
            if (targets.isEmpty()) continue
            val saved = localTrackerRepository.getSourceProgressForWork(workId).associateBy { it.source to it.url }
            for (edition in editions) {
                val progress = saved[edition.source to edition.url]
                if (progress != null) {
                    propagate(edition, work, progress.chapterUrl, progress.chapterNumber, progress.progressAt, recipients = targets)
                } else if (work.lastChapterSource == edition.source) {
                    val progressAt = work.lastProgressAt ?: continue
                    propagate(edition, work, work.lastChapterUrl, work.lastChapterNumber, progressAt, recipients = targets)
                }
            }
        }
        true
    }

    /**
     * Replays persisted local progress after refresh or after a new confirmed mapping is added: for every tracked work, or only
     * for [onlyWorkIds] (see [synchronizeFor]). The whole library is replayed once per library update and after a restore.
     */
    suspend fun synchronize(onlyWorkIds: Set<String>? = null) = GroupTrackingMembershipCoordinator.withMembershipLock {
        synchronizeLocked(onlyWorkIds)
    }

    // All work/source snapshots and writes stay in the same membership section as a split.
    // These repositories are local; no join or network operation runs here.
    private suspend fun synchronizeLocked(
        onlyWorkIds: Set<String>?,
        allowCrossSource: Boolean = true,
        attachUntrackedVersions: Boolean = true,
        recipients: Set<Pair<Long, String>>? = null,
    ) {
        if (onlyWorkIds != null && onlyWorkIds.isEmpty()) return
        val startedAt = System.nanoTime()
        val works = localTrackerRepository.getAllWorksAsFlow().first()
            .let { all -> if (onlyWorkIds == null) all else all.filter { it.id in onlyWorkIds } }
        if (works.isEmpty()) return
        val bridges = alternateSourceBridgeRepository.getAllBridges()
        val mappings = alternateSourceBridgeRepository.getAllMappings()
        try {
            replayWorks(works, bridges, mappings, allowCrossSource, attachUntrackedVersions, recipients)
        } finally {
            logcat(LogPriority.DEBUG) {
                "KMK local tracking replay: ${works.size} work(s) in ${(System.nanoTime() - startedAt) / 1_000_000} ms"
            }
        }
    }

    private suspend fun replayWorks(
        works: List<tachiyomi.domain.tracker.model.LocalTrackedWork>,
        bridges: List<AlternateSourceBridge>,
        mappings: List<tachiyomi.domain.taste.model.AlternateSourceBridgeMapping>,
        allowCrossSource: Boolean,
        attachUntrackedVersions: Boolean,
        recipients: Set<Pair<Long, String>>?,
    ) {
        works.forEach { work ->
            var effectiveWork = work
            val workProgress = localTrackerRepository.getSourceProgressForWork(work.id)
            var progressRows = if (recipients == null) workProgress else workProgress.filter { (it.source to it.url) in recipients }
            val sourceRows = localTrackerRepository.getSources(work.id)
            val pendingSource = work.lastChapterSource?.let { source ->
                sourceRows.singleOrNull {
                    it.source == source && it.confirmation == LocalTrackedWorkSourceConfirmation.USER_CONFIRMED
                }?.takeIf { recipients == null || (it.source to it.url) in recipients }
            }
            val pendingTrackerProgress = work.lastChapterNumber
            if (work.lastChapterUrl == null && pendingTrackerProgress != null && pendingSource != null) {
                val pendingManga = mangaRepository.getMangaByUrlAndSourceId(pendingSource.url, pendingSource.source)
                val pendingChapter = pendingManga?.let { manga ->
                    TrackerChapterProgressMappingPolicy.resolve(
                        chapters = chapterRepository.getChapterByMangaId(manga.id),
                        trackerProgress = pendingTrackerProgress,
                        allowReadingOrderFallback = trackPreferences.matchTrackerProgressByReadingOrder().get(),
                    )
                }
                if (pendingManga != null && pendingChapter != null) {
                    val progressAt = work.lastProgressAt ?: System.currentTimeMillis()
                    if (pendingChapter.chapterNumber >= pendingTrackerProgress) {
                        localTrackerRepository.recordProgress(
                            workId = work.id,
                            source = pendingManga.source,
                            chapterNumber = pendingChapter.chapterNumber,
                            chapterUrl = pendingChapter.url,
                            chapterLabel = pendingChapter.name,
                            progressAt = progressAt,
                        )
                        effectiveWork = work.copy(
                            lastChapterNumber = pendingChapter.chapterNumber,
                            lastChapterUrl = pendingChapter.url,
                            lastChapterLabel = pendingChapter.name,
                        )
                    }
                    val resolvedProgress = LocalTrackedWorkSourceProgress(
                        workId = work.id,
                        source = pendingManga.source,
                        url = pendingManga.url,
                        chapterNumber = pendingChapter.chapterNumber,
                        chapterUrl = pendingChapter.url,
                        chapterLabel = pendingChapter.name,
                        progressAt = progressAt,
                        updatedAt = progressAt,
                    )
                    val existing = progressRows.singleOrNull { it.source == resolvedProgress.source && it.url == resolvedProgress.url }
                    if (!isAtLeast(existing, resolvedProgress)) {
                        localTrackerRepository.recordSourceProgress(resolvedProgress)
                        progressRows = progressRows.filterNot { it == existing } + resolvedProgress
                    }
                }
            }
            val excludedProgress = progressRows.filter { progress ->
                val inheritedSource = progress.inheritedFromSource
                val inheritedUrl = progress.inheritedFromUrl
                val optedOut = inheritedSource != null && sourceRows.any {
                    it.source == progress.source && it.url == progress.url && it.inheritanceOptedOut
                }
                // Retained inherited rows must not bypass a later rejection during refresh.
                // Filter only this replay; direct progress and already copied history remain untouched.
                val rejectedOrigin = inheritedSource != null && inheritedUrl != null &&
                    identityAuthorizationResolver.isRejected(inheritedSource, inheritedUrl, progress.source, progress.url)
                optedOut || rejectedOrigin
            }
            progressRows = progressRows - excludedProgress.toSet()
            progressRows.forEach { progress ->
                mangaRepository.getMangaByUrlAndSourceId(progress.url, progress.source)?.let { manga ->
                    markChaptersReadThrough(manga, progress)
                }
            }
            // Chapter read flags mirror persisted local progress even when the user has disabled
            // propagation to other confirmed versions. Keep these concerns independent so a
            // tracker refresh cannot leave the currently tracked source visually behind.
            if (!allowCrossSource || !trackPreferences.autoInheritLocalProgress().get()) return@forEach
            val aggregateSource = effectiveWork.lastChapterSource?.let { source ->
                sourceRows.singleOrNull {
                    it.source == source && it.confirmation == tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation.USER_CONFIRMED &&
                        excludedProgress.none { progress -> progress.source == it.source && progress.url == it.url }
                }?.takeIf { recipients == null || (it.source to it.url) in recipients }
            }
            val aggregateChapterUrl = effectiveWork.lastChapterUrl
            val aggregateProgressAt = effectiveWork.lastProgressAt
            val pendingBoundary = effectiveWork.lastChapterNumber
                ?.takeIf { aggregateChapterUrl == null && it.isFinite() && it > 0.0 }
            val aggregateProgress = aggregateSource?.let { source ->
                aggregateChapterUrl?.takeIf { it.isNotBlank() }?.let { chapterUrl ->
                    aggregateProgressAt?.let { progressAt ->
                        LocalTrackedWorkSourceProgress(
                            workId = effectiveWork.id,
                            source = source.source,
                            url = source.url,
                            chapterNumber = effectiveWork.lastChapterNumber,
                            chapterUrl = chapterUrl,
                            chapterLabel = effectiveWork.lastChapterLabel?.takeIf { it.isNotBlank() }
                                ?: "Chapter ${effectiveWork.lastChapterNumber ?: "unknown"}",
                            progressAt = progressAt,
                            updatedAt = progressAt,
                        )
                    }
                }
            }
            val aggregateRow = aggregateProgress?.let { aggregate ->
                progressRows.singleOrNull { it.source == aggregate.source && it.url == aggregate.url }
            }
            if (aggregateProgress != null) {
                if (!isAtLeast(aggregateRow, aggregateProgress)) {
                    // The work row is the authoritative fallback when an older profile or an
                    // earlier write left a source row stale.
                    localTrackerRepository.recordSourceProgress(aggregateProgress)
                }
                // The aggregate row remains an origin even when its source row is already current.
                // In particular, tracker refresh creates that row before this reconciliation pass.
                propagate(
                    origin = Manga.create().copy(source = aggregateProgress.source, url = aggregateProgress.url),
                    originWork = effectiveWork,
                    originChapterUrl = aggregateProgress.chapterUrl,
                    originChapterNumber = aggregateProgress.chapterNumber,
                    progressAt = aggregateProgress.progressAt,
                    attachUntrackedVersions = attachUntrackedVersions,
                    recipients = recipients,
                    bridges = bridges,
                    mappings = mappings,
                )
            } else if (aggregateSource != null && aggregateProgressAt != null && pendingBoundary != null) {
                propagate(
                    origin = Manga.create().copy(source = aggregateSource.source, url = aggregateSource.url),
                    originWork = effectiveWork,
                    // Only a concrete source row may supply a URL for an explicit chapter map.
                    originChapterUrl = null,
                    originChapterNumber = pendingBoundary,
                    progressAt = aggregateProgressAt,
                    attachUntrackedVersions = attachUntrackedVersions,
                    recipients = recipients,
                    bridges = bridges,
                    mappings = mappings,
                )
            }
            progressRows
                .filterNot { progress -> aggregateProgress?.let { it.source == progress.source && it.url == progress.url } == true }
                .forEach { progress ->
                    propagate(
                        origin = Manga.create().copy(source = progress.source, url = progress.url),
                        originWork = effectiveWork,
                        originChapterUrl = progress.chapterUrl,
                        originChapterNumber = progress.chapterNumber,
                        progressAt = progress.progressAt,
                        attachUntrackedVersions = attachUntrackedVersions,
                        recipients = recipients,
                        bridges = bridges,
                        mappings = mappings,
                    )
                }
        }
    }

    private fun isAtLeast(
        existing: LocalTrackedWorkSourceProgress?,
        update: LocalTrackedWorkSourceProgress,
    ): Boolean {
        if (existing == null) return false
        val existingNumber = existing.chapterNumber
        val updateNumber = update.chapterNumber
        return when {
            existingNumber == null && updateNumber == null -> existing.progressAt >= update.progressAt
            existingNumber == null -> false
            updateNumber == null -> true
            existingNumber > updateNumber -> true
            existingNumber < updateNumber -> false
            else -> existing.progressAt >= update.progressAt
        }
    }

    private suspend fun propagate(
        origin: Manga,
        originWork: tachiyomi.domain.tracker.model.LocalTrackedWork?,
        originChapterUrl: String?,
        originChapterNumber: Double?,
        progressAt: Long,
        bridges: List<AlternateSourceBridge>? = null,
        mappings: List<tachiyomi.domain.taste.model.AlternateSourceBridgeMapping>? = null,
        attachUntrackedVersions: Boolean = true,
        recipients: Set<Pair<Long, String>>? = null,
    ) {
        if (origin.source == 0L || !trackPreferences.autoInheritLocalProgress().get()) return
        val originLink = getCrossSourceMangaLinks.awaitBySourceUrl(origin.source, origin.url)
        val confirmedMembers = originLink?.let { link ->
            identityAuthorizationResolver.confirmedGroupMembers(
                originSource = origin.source,
                originUrl = origin.url,
                members = getCrossSourceMangaLinks.awaitByGroupId(link.groupId),
            )
        }.orEmpty()
        val sharedSources = originWork?.let { work ->
            localTrackerRepository.getSources(work.id)
                .filter { it.confirmation == LocalTrackedWorkSourceConfirmation.USER_CONFIRMED }
        }.orEmpty()
        // A shared local tracker is itself a confirmed link, even without a separate rating group.
        val targets = (confirmedMembers.map { it.source to it.url } + sharedSources.map { it.source to it.url })
            .distinct()
            .filter { recipients == null || it in recipients }
            .filterNot { (source, url) -> source == 0L || (source == origin.source && url == origin.url) }
            // Explicit identity rejection overrides shared-work membership, without detaching sources or deleting history.
            .filterNot { (source, url) -> identityAuthorizationResolver.isRejected(origin.source, origin.url, source, url) }
        if (targets.isEmpty()) return
        val resolvedBridges = bridges ?: alternateSourceBridgeRepository.getAllBridges()
        val resolvedMappings = mappings ?: alternateSourceBridgeRepository.getAllMappings()
        targets.forEach { (targetSource, targetUrl) ->
            inheritToTarget(
                origin = origin,
                originWork = originWork,
                originChapterUrl = originChapterUrl,
                originChapterNumber = originChapterNumber,
                targetSource = targetSource,
                targetUrl = targetUrl,
                progressAt = progressAt,
                bridges = resolvedBridges,
                mappings = resolvedMappings,
                attachUntrackedVersions = attachUntrackedVersions,
            )
        }
    }

    private suspend fun inheritToTarget(
        origin: Manga,
        originWork: tachiyomi.domain.tracker.model.LocalTrackedWork?,
        originChapterUrl: String?,
        originChapterNumber: Double?,
        targetSource: Long,
        targetUrl: String,
        progressAt: Long,
        bridges: List<AlternateSourceBridge>,
        mappings: List<tachiyomi.domain.taste.model.AlternateSourceBridgeMapping>,
        attachUntrackedVersions: Boolean,
    ) {
        val targetManga = mangaRepository.getMangaByUrlAndSourceId(targetUrl, targetSource)
        if (targetManga == null) return
        if (localTrackerRepository.isLocalTrackingExcluded(targetSource, targetUrl)) return
        val existingTargetWorkId = localTrackerRepository.getWorkIdBySourceUrl(targetSource, targetUrl)
        val existingTargetWork = existingTargetWorkId?.let { localTrackerRepository.getWork(it) }
            ?: if (existingTargetWorkId != null) return else null
        val targetSourceRow = existingTargetWork?.let { targetWork ->
            localTrackerRepository.getSources(targetWork.id)
                .singleOrNull { it.source == targetSource && it.url == targetUrl }
        }
        if (targetSourceRow?.inheritanceOptedOut == true) return
        val mapping = originChapterUrl?.let {
            LocalTrackedProgressSourceMappingPolicy.resolve(
                originSource = origin.source,
                originUrl = origin.url,
                originChapterUrl = it,
                targetSource = targetSource,
                targetUrl = targetUrl,
                bridges = bridges,
                mappings = mappings,
            )
        }
        // An available confirmed URL is authoritative. If refresh has not produced that target
        // chapter row yet, fall back to the greatest recognized number at or below the saved
        // progress; duplicate rows at that boundary use the mapping policy's stable representative.
        val targetChapter = mapping?.let {
            chapterRepository.getChapterByUrlAndMangaId(it.targetChapterUrl, targetManga.id)
        } ?: resolveRecognizedChapter(manga = targetManga, originChapterNumber = originChapterNumber)
        if (targetChapter == null) return
        if (!attachUntrackedVersions && existingTargetWork == null) {
            markChaptersReadThrough(
                manga = targetManga,
                chapterUrl = targetChapter.url,
                chapterNumber = targetChapter.chapterNumber.takeIf { targetChapter.isRecognizedNumber },
            )
            return
        }
        val targetChapterUrl = targetChapter.url
        // KMK v0.8.24: a linked version without its own record joins the origin's record. Creating a separate record here
        // split one manga's local tracking into several records that only caught up through the hub version.
        val targetWork = existingTargetWork ?: originWork ?: return
        val update = tachiyomi.domain.tracker.model.MappedLocalTrackedProgress(
            targetSource = targetSource,
            targetUrl = targetUrl,
            targetChapterUrl = targetChapterUrl,
            targetLabel = targetChapter.name,
            chapterNumber = targetChapter.chapterNumber.takeIf { targetChapter.isRecognizedNumber },
            progressAt = progressAt,
        )
        // Keep the shared work's aggregate at the greatest progress observed across sources even
        // when this source has fewer chapters. The source-specific row and read flags still use
        // the concrete target chapter (for example, 110) while the aggregate can remain 126.
        val aggregateUpdate = if (originChapterUrl == null) {
            // A separate work only gets the concrete target chapter. The pending boundary
            // stays on the originating work, where it can be replayed after another refresh.
            update
        } else {
            update.copy(chapterNumber = listOfNotNull(originChapterNumber, update.chapterNumber).maxOrNull())
        }
        val existingTargetProgress = localTrackerRepository.getSourceProgress(
            workId = targetWork.id,
            source = targetSource,
            url = targetUrl,
        )
        val sharesOriginWork = originWork?.id == targetWork.id
        val decision = if (sharesOriginWork) {
            // The aggregate already represents all linked sources. Do not reject a shorter
            // target's source row merely because its last available chapter is below the aggregate.
            tachiyomi.domain.tracker.model.LocalTrackedProgressInheritanceDecision.ALREADY_RECORDED
        } else {
            LocalTrackedProgressInheritancePolicy.decide(
                enabled = true,
                confirmedGroupMember = true,
                optedOut = targetSourceRow?.inheritanceOptedOut ?: false,
                target = targetWork,
                update = aggregateUpdate,
            )
        }
        if (decision != tachiyomi.domain.tracker.model.LocalTrackedProgressInheritanceDecision.ALREADY_RECORDED &&
            decision != tachiyomi.domain.tracker.model.LocalTrackedProgressInheritanceDecision.APPLY
        ) {
            return
        }
        if (existingTargetWork == null) {
            localTrackerRepository.upsertWork(targetWork)
        }
        if (targetSourceRow == null) {
            // Attach a confirmed version only after its chapter mapping and progress decision pass.
            localTrackerRepository.upsertSource(
                tachiyomi.domain.tracker.model.LocalTrackedWorkSource(
                    workId = targetWork.id,
                    source = targetSource,
                    url = targetUrl,
                    title = targetManga.title,
                    confidence = 100,
                    confirmation = tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                    createdAt = progressAt,
                    updatedAt = progressAt,
                ),
            )
        }
        if (decision == tachiyomi.domain.tracker.model.LocalTrackedProgressInheritanceDecision.ALREADY_RECORDED) {
            // The work-level chapter may already match while this source's row is stale. Keep
            // the aggregate conflict decision, but advance the source-specific row independently.
            // KMK v0.8.25: replaying saved progress is not new reading, so it never undoes On hold or Dropped
            val status = keepsChosenStatus(targetWork.status) ?: LocalTrackedProgressInheritancePolicy.statusAfterProgress(targetWork.status)
            val startDate = LocalTrackedProgressInheritancePolicy.startDateAfterProgress(targetWork, progressAt)
            if (status != targetWork.status || targetWork.startDate != startDate ||
                (status != LocalTrackedWorkStatus.COMPLETED && targetWork.finishDate != null)
            ) {
                localTrackerRepository.upsertInheritedWork(
                    targetWork.copy(
                        status = status,
                        startDate = startDate,
                        finishDate = targetWork.finishDate.takeIf { status == LocalTrackedWorkStatus.COMPLETED },
                        updatedAt = maxOf(targetWork.updatedAt, progressAt),
                    ),
                )
            }
            if (LocalTrackedProgressInheritancePolicy.acceptsSourceProgress(existingTargetProgress, update)) {
                localTrackerRepository.recordSourceProgress(
                    LocalTrackedWorkSourceProgress(
                        workId = targetWork.id,
                        source = targetSource,
                        url = targetUrl,
                        chapterNumber = update.chapterNumber,
                        chapterUrl = targetChapterUrl,
                        chapterLabel = update.targetLabel,
                        progressAt = progressAt,
                        inheritedFromSource = origin.source,
                        inheritedFromUrl = origin.url,
                        updatedAt = progressAt,
                    ),
                )
            }
            markChaptersReadThrough(
                manga = targetManga,
                chapterUrl = targetChapter.url,
                chapterNumber = targetChapter.chapterNumber.takeIf { targetChapter.isRecognizedNumber },
            )
            return
        }
        val applied = LocalTrackedProgressInheritancePolicy.apply(targetWork, aggregateUpdate) ?: return
        // KMK v0.8.25: a chapter copied from another version moves the chapter, not a status the user chose
        val updatedWork = keepsChosenStatus(targetWork.status)
            ?.let { applied.copy(status = it, finishDate = targetWork.finishDate) }
            ?: applied
        localTrackerRepository.upsertInheritedWork(updatedWork)
        localTrackerRepository.recordSourceProgress(
            LocalTrackedWorkSourceProgress(
                workId = targetWork.id,
                source = targetSource,
                url = targetUrl,
                chapterNumber = update.chapterNumber,
                chapterUrl = targetChapterUrl,
                chapterLabel = update.targetLabel,
                progressAt = progressAt,
                inheritedFromSource = origin.source,
                inheritedFromUrl = origin.url,
                updatedAt = progressAt,
            ),
        )
        markChaptersReadThrough(
            manga = targetManga,
            chapterUrl = targetChapter.url,
            chapterNumber = targetChapter.chapterNumber.takeIf { targetChapter.isRecognizedNumber },
        )
    }

    /**
     * A confirmed group can still lack a confirmed URL mapping when a source has just refreshed.
     * Reuse external tracking's numeric threshold, including multiple translations and sources
     * missing the exact last-read chapter. Explicit saved chapter mappings take precedence.
     */
    private suspend fun resolveRecognizedChapter(
        manga: Manga,
        originChapterNumber: Double?,
    ): Chapter? {
        if (originChapterNumber == null) return null
        return TrackerChapterProgressMappingPolicy.resolve(
            chapters = chapterRepository.getChapterByMangaId(manga.id),
            trackerProgress = originChapterNumber,
            allowReadingOrderFallback = false,
        )
    }

    /** Applies persisted local progress to the corresponding source chapter rows. */
    private suspend fun markChaptersReadThrough(
        manga: Manga,
        progress: LocalTrackedWorkSourceProgress,
    ) {
        markChaptersReadThrough(manga, progress.chapterUrl, progress.chapterNumber)
    }

    private suspend fun markChaptersReadThrough(
        manga: Manga,
        chapterUrl: String,
        chapterNumber: Double?,
    ) {
        val targetChapter = chapterRepository.getChapterByUrlAndMangaId(chapterUrl, manga.id)
            ?: chapterNumber?.let { number ->
                chapterRepository.getChapterByMangaId(manga.id)
                    .filter { it.isRecognizedNumber && it.chapterNumber == number }
                    .singleOrNull()
            }
            ?: return
        val chaptersToMark = chapterRepository.getChapterByMangaId(manga.id)
            .filter { chapter ->
                !chapter.read && if (chapterNumber != null && targetChapter.isRecognizedNumber) {
                    chapter.isRecognizedNumber && chapter.chapterNumber <= targetChapter.chapterNumber
                } else {
                    chapter.id == targetChapter.id
                }
            }
            .map { chapter -> ChapterUpdate(id = chapter.id, read = true) }
        if (chaptersToMark.isNotEmpty()) {
            chapterRepository.updateAll(chaptersToMark)
        }
    }
}
