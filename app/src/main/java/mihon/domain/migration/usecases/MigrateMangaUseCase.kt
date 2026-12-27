package mihon.domain.migration.usecases

import eu.kanade.domain.chapter.interactor.PageBookmarks
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.rethrowIfFatal
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import logcat.LogPriority
import mihon.domain.migration.models.MigrationFlag
import mihon.domain.source.interactor.UpdateMangaFromRemote
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.model.toChapterUpdate
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.interactor.UpsertHistory
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.model.hasSameRemoteEntry
import tachiyomi.domain.tracker.model.LocalTrackedSourceProgressPolicy
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceProgress
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import java.time.Instant

// KMK Confirmed Blocker Remediation Phase 4 2026-07-29 -->
/**
 * Not a transaction: this performs a remote target refresh, chapter/history copy, category
 * replacement, optional enhanced-tracker migration, optional download deletion, cover copy, and a
 * final manga-row update in sequence. There is no local database transaction wrapping the whole
 * operation, and several steps are irreversible external side effects (`REMOVE_DOWNLOAD` deletes
 * real files; enhanced-tracker migration calls a remote service) that this use case never attempts
 * to undo.
 *
 * See [MigrationOutcome] for the confirmed defect this class was changed to fix: [invoke] previously
 * returned `Unit`, and a non-fatal exception partway through was silently caught and discarded
 * (rethrown only if [rethrowIfFatal] classified it as fatal), so a caller had no way to distinguish
 * a genuine success from a silent partial failure. It now returns [MigrationOutcome], which reports
 * exactly which flag-gated steps completed before any failure -- but this is a truthful *report*,
 * not an undo: none of the side effects those completed steps produced are reversed by this class.
 *
 * Deliberately out of scope for this fix (see the implementation plan's Phase 4 §8, items 2 and 4):
 * staged local-state retention for a supported partial reversal, and an explicit `reverseMigration`
 * use case for "migrate back." Both would require a new bounded snapshot/staging store for chapter/
 * history/category pre-state, which is a materially larger, separate feature with its own conflict-
 * check and retention-bound design -- not implemented here. A caller that needs to send a user back
 * to their original source must perform a fresh, ordinary migration in the other direction with its
 * own preflight; that is not something this class needs to special-case.
 */
class MigrateMangaUseCase(
    private val sourcePreferences: SourcePreferences,
    private val trackerManager: TrackerManager,
    private val sourceManager: SourceManager,
    private val downloadManager: DownloadManager,
    private val updateManga: UpdateManga,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val updateChapter: UpdateChapter,
    private val getCategories: GetCategories,
    private val setMangaCategories: SetMangaCategories,
    private val getTracks: GetTracks,
    private val insertTrack: InsertTrack,
    private val coverCache: CoverCache,
    private val updateMangaFromRemote: UpdateMangaFromRemote,
    // KMK -->
    private val getHistory: GetHistory,
    private val upsertHistory: UpsertHistory,
    // KMK v0.8.21-fix2: explicit manga migration must carry local tracking's source relationship.
    private val localTrackerRepository: LocalTrackerRepository,
    private val pageBookmarks: PageBookmarks,
    // KMK <--
) {
    private val enhancedServices by lazy { trackerManager.trackers.filterIsInstance<EnhancedTracker>() }

    suspend operator fun invoke(
        current: Manga,
        target: Manga,
        replace: Boolean,
        // KMK -->
        presetFlags: Set<MigrationFlag>? = null,
        // KMK <--
        // SY -->
        throttleFunc: suspend () -> Unit = {},
        // SY <--
        // KMK Confirmed Blocker Remediation Phase 4 -->
    ): MigrationOutcome {
        val targetSource = sourceManager.get(target.source) ?: return MigrationOutcome.NotStarted(null)
        val currentSource = sourceManager.get(current.source)
        val flags = MigrationFlag.forOperation(presetFlags ?: sourcePreferences.migrationFlags.get(), replace)
        val completedFlags = mutableSetOf<MigrationFlag>()
        // KMK Confirmed Blocker Remediation follow-up Phase 1 2026-07-29: a requested flag whose
        // step was determined not applicable (e.g. CUSTOM_COVER requested but the manga has none) is
        // truthfully reported as skipped, distinct from either completed or failed.
        val skippedFlags = mutableSetOf<MigrationFlag>()
        var currentStep: MigrationFlag? = null
        var finalUpdateStarted = false
        // KMK -->
        // Each requested step is tried on its own. A step that fails is reported in failedFlags and the rest still
        // run, so a migration always moves everything it can instead of stopping at the first problem.
        val failedFlags = mutableSetOf<MigrationFlag>()
        suspend fun attempt(flag: MigrationFlag, step: suspend () -> Unit) {
            currentStep = flag
            try {
                step()
                completedFlags += flag
            } catch (e: Throwable) {
                rethrowIfFatal(e)
                logcat(LogPriority.WARN, e) { "Migration step $flag failed; continuing with the rest" }
                failedFlags += flag
            }
            currentStep = null
        }
        // KMK <--

        try {
            // KMK -->
            // A failed refresh no longer stops the migration. The target keeps whatever chapters are already saved,
            // and the chapter step reports a failure only when there are none to copy progress onto.
            val targetRefreshed = try {
                // KMK <--
                updateMangaFromRemote(
                    manga = target,
                    fetchChapters = true,
                    // SY -->
                    throttleFunc = throttleFunc,
                    // SY <--
                ).getOrThrow()
                // KMK -->
                true
            } catch (e: Throwable) {
                rethrowIfFatal(e)
                logcat(LogPriority.WARN, e) { "Migration target refresh failed; continuing with saved chapters" }
                false
            }
            // KMK <--

            // Update chapters read, bookmark and dateFetch
            if (MigrationFlag.CHAPTER in flags) {
                attempt(MigrationFlag.CHAPTER) {
                    val prevMangaChapters = getChaptersByMangaId.await(current.id)
                    val mangaChapters = getChaptersByMangaId.await(target.id)
                    // KMK -->
                    check(targetRefreshed || mangaChapters.isNotEmpty()) { "Target chapters could not be loaded" }
                    // KMK <--

                    val maxChapterRead = prevMangaChapters
                        .filter { it.read }
                        .maxOfOrNull { it.chapterNumber }

                    // SY -->
                    val historyUpdates = mutableListOf<HistoryUpdate>()
                    val prevHistoryList = getHistory.await(current.id)
                        // SY <--
                        // KMK -->
                        .associateBy { it.chapterId }
                    // KMK <--

                    val updatedMangaChapters = mangaChapters.map { mangaChapter ->
                        var updatedChapter = mangaChapter
                        if (updatedChapter.isRecognizedNumber) {
                            val prevChapter = prevMangaChapters
                                .find { it.isRecognizedNumber && it.chapterNumber == updatedChapter.chapterNumber }

                            if (prevChapter != null) {
                                updatedChapter = updatedChapter.copy(
                                    // SY -->
                                    // If chapters match then mark new manga's chapters read/unread as old one
                                    read = prevChapter.read,
                                    // SY <--
                                    dateFetch = prevChapter.dateFetch,
                                    bookmark = prevChapter.bookmark,
                                    lastPageRead = prevChapter.lastPageRead,
                                )
                                // SY -->
                                // KMK -->
                                prevHistoryList[prevChapter.id]?.let { prevHistory ->
                                    // KMK <--
                                    historyUpdates += HistoryUpdate(
                                        mangaChapter.id,
                                        prevHistory.readAt ?: return@let,
                                        prevHistory.readDuration,
                                    )
                                }
                                // SY <--
                            }
                            // KMK -->
                            // If chapters which only present on new manga then mark read up to latest read chapter number
                            else /* KMK <-- */ if (maxChapterRead != null && updatedChapter.chapterNumber <= maxChapterRead) {
                                updatedChapter = updatedChapter.copy(read = true)
                            }
                        }

                        updatedChapter
                    }

                    val chapterUpdates = updatedMangaChapters.map { it.toChapterUpdate() }
                    check(updateChapter.awaitAll(chapterUpdates)) { "Chapter update failed" }
                    // SY -->
                    upsertHistory.awaitAll(historyUpdates)
                    // SY <--
                    pageBookmarks.carryOver(pageBookmarks.of(prevMangaChapters), mangaChapters) // KMK
                }
            }

            // Update categories
            if (MigrationFlag.CATEGORY in flags) {
                attempt(MigrationFlag.CATEGORY) {
                    val categoryIds = getCategories.await(current.id).map { it.id }
                    check(setMangaCategories.await(target.id, categoryIds)) { "Category update failed" }
                }
            }

            // Update track
            // SY -->
            if (MigrationFlag.TRACK in flags) {
                attempt(MigrationFlag.TRACK) {
                    // SY <--
                    // Local tracking is keyed by concrete source identity rather than manga id. An
                    // explicit migration authorizes adding the target source to the same local work,
                    // while a different existing owner is a real conflict and must not be merged.
                    // Keep the old source relationship and its progress so local history is never lost.
                    val localWorkId = localTrackerRepository.getWorkIdBySourceUrl(current.source, current.url)
                    if (localWorkId != null && (current.source == 0L || target.source == 0L)) {
                        check(current.source == target.source && current.url == target.url) {
                            "Local folder tracking cannot be shared with a different title"
                        }
                    } else if (localWorkId != null) {
                        val targetLocalWorkId = localTrackerRepository.getWorkIdBySourceUrl(target.source, target.url)
                        if (targetLocalWorkId != null && targetLocalWorkId != localWorkId) {
                            error("Local tracker target source is already owned by another work")
                        }
                        val localWork = localTrackerRepository.getWork(localWorkId)
                            ?: error("Local tracker work is missing for the current source")
                        val currentLocalSource = localTrackerRepository.getSources(localWorkId)
                            .firstOrNull { it.source == current.source && it.url == current.url }
                            ?: error("Local tracker source relationship is missing for the current source")
                        val now = System.currentTimeMillis()
                        val targetSource = if (targetLocalWorkId == null) {
                            LocalTrackedWorkSource(
                                workId = localWork.id,
                                source = target.source,
                                url = target.url,
                                title = target.title,
                                confidence = 100,
                                confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                                inheritanceOptedOut = currentLocalSource.inheritanceOptedOut,
                                createdAt = now,
                                updatedAt = now,
                            )
                        } else {
                            localTrackerRepository.getSources(localWorkId)
                                .firstOrNull { it.source == target.source && it.url == target.url }
                                ?: error("Local tracker target source relationship is missing")
                        }

                        // Carry the source-specific progress as well as the relationship. The shared
                        // work row alone is not enough: the local tracker screen resolves chapter
                        // context per concrete source, and a migrated target would otherwise appear
                        // tracked while still showing no progress. Only copy an exact recognized
                        // chapter number; source-specific labels and offsets are not safe to infer in
                        // the migration path.
                        val currentProgress = localTrackerRepository.getSourceProgress(
                            workId = localWorkId,
                            source = current.source,
                            url = current.url,
                        )
                        val targetChapter = LocalTrackerMigrationProgressPolicy.exactTargetChapter(
                            progress = currentProgress,
                            targetChapters = getChaptersByMangaId.await(target.id),
                        )
                        var updatedWork: LocalTrackedWork? = null
                        val targetProgress = if (currentProgress != null && targetChapter != null) {
                            val targetProgress = LocalTrackedWorkSourceProgress(
                                workId = localWorkId,
                                source = target.source,
                                url = target.url,
                                chapterNumber = targetChapter.chapterNumber,
                                chapterUrl = targetChapter.url,
                                chapterLabel = targetChapter.name,
                                progressAt = currentProgress.progressAt,
                                inheritedFromSource = current.source,
                                inheritedFromUrl = current.url,
                                updatedAt = currentProgress.updatedAt,
                            )
                            val existingTargetProgress = localTrackerRepository.getSourceProgress(
                                workId = localWorkId,
                                source = target.source,
                                url = target.url,
                            )
                            if (LocalTrackedSourceProgressPolicy.accepts(existingTargetProgress, targetProgress)) {
                                updatedWork = localWork.copy(
                                    title = target.title,
                                    normalizedTitle = target.title.trim().lowercase(),
                                    lastChapterSource = target.source,
                                    lastChapterNumber = targetChapter.chapterNumber,
                                    lastChapterUrl = targetChapter.url,
                                    lastChapterLabel = targetChapter.name,
                                    lastProgressAt = currentProgress.progressAt,
                                    updatedAt = maxOf(localWork.updatedAt, currentProgress.updatedAt),
                                )
                                targetProgress
                            } else {
                                null
                            }
                        } else {
                            null
                        }
                        localTrackerRepository.migrateSourceRelationship(targetSource, targetProgress, updatedWork)
                    }
                    val currentTracks = getTracks.getByMangaId(current.id)
                    if (currentTracks.isNotEmpty()) {
                        val existing = getTracks.getByMangaId(target.id).associateBy { it.trackerId }
                        var conflict = false
                        for (track in currentTracks) {
                            val copy = track.copy(id = 0, mangaId = target.id)
                            val service = enhancedServices.firstOrNull { it.isTrackFrom(track, current, currentSource) }
                            val candidate = if (service == null) copy else service.migrateTrack(copy, target, targetSource)
                            if (candidate == null) continue
                            val saved = existing[candidate.trackerId]
                            if (saved != null) {
                                if (!saved.hasSameRemoteEntry(candidate)) conflict = true
                            } else if (!insertTrack.insertIfAbsent(candidate)) {
                                // A manual link added while migration was in progress wins.
                                conflict = true
                            }
                        }
                        check(!conflict) { "A destination tracker link changed or points to another entry" }
                    }
                }
            }

            // Delete downloaded
            if (MigrationFlag.REMOVE_DOWNLOAD in flags) {
                // KMK -->
                if (MigrationFlag.CHAPTER in failedFlags) {
                    // Reading progress did not carry over, so the old downloads are kept rather than deleted.
                    skippedFlags += MigrationFlag.REMOVE_DOWNLOAD
                } else /* KMK <-- */ if (currentSource != null) {
                    attempt(MigrationFlag.REMOVE_DOWNLOAD) { downloadManager.deleteManga(current, currentSource) }
                } else {
                    // KMK Confirmed Blocker Remediation follow-up Phase 1: requested but the
                    // current source could not be resolved -- there is nothing to delete from,
                    // truthfully a skip rather than a silent no-op folded into "completed".
                    skippedFlags += MigrationFlag.REMOVE_DOWNLOAD
                }
            }

            // Update custom cover (recheck if custom cover exists)
            if (MigrationFlag.CUSTOM_COVER in flags) {
                if (current.hasCustomCover()) {
                    attempt(MigrationFlag.CUSTOM_COVER) {
                        coverCache.setCustomCoverToCache(target, coverCache.getCustomCoverFile(current.id).inputStream())
                    }
                } else {
                    // KMK Confirmed Blocker Remediation follow-up Phase 1: requested but the
                    // source manga has no custom cover to copy -- truthfully a skip.
                    skippedFlags += MigrationFlag.CUSTOM_COVER
                }
            }

            val currentMangaUpdate = MangaUpdate(
                id = current.id,
                favorite = false,
                dateAdded = 0,
            )
                .takeIf { replace }
            val notesToTransfer = current.notes.takeIf { MigrationFlag.NOTES in flags && it.isNotBlank() }
            if (MigrationFlag.NOTES in flags && notesToTransfer == null) {
                skippedFlags += MigrationFlag.NOTES
            }
            val targetMangaUpdate = MangaUpdate(
                id = target.id,
                favorite = true,
                chapterFlags = current.chapterFlags
                    // KMK -->
                    .takeIf { MigrationFlag.EXTRA in flags },
                // KMK <--
                viewerFlags = current.viewerFlags
                    // KMK -->
                    .takeIf { MigrationFlag.EXTRA in flags },
                // KMK <--
                dateAdded = if (replace) current.dateAdded else Instant.now().toEpochMilli(),
                notes = notesToTransfer,
            )

            currentStep = null
            // KMK Confirmed Blocker Remediation follow-up Phase 1: this is the step that actually
            // commits favorite/category-visible state (and NOTES/EXTRA, which have no earlier
            // flag-gated block of their own) -- a failure here must be distinguishable from a
            // failure in one of the earlier per-flag steps, see MigrationOutcome.PartialFailure.
            finalUpdateStarted = true
            val updated = updateManga.awaitAll(listOfNotNull(currentMangaUpdate, targetMangaUpdate))
            currentCoroutineContext().ensureActive()
            check(updated) { "Final manga update failed" }
            if (notesToTransfer != null) completedFlags += MigrationFlag.NOTES
            if (MigrationFlag.EXTRA in flags) completedFlags += MigrationFlag.EXTRA
            return MigrationOutcome.Success(
                requestedFlags = flags,
                completedFlags = completedFlags,
                skippedFlags = skippedFlags,
                // KMK -->
                failedFlags = failedFlags,
                // KMK <--
            )
        } catch (e: Throwable) {
            // KMK v0.8.10-fix9: also rethrow fatal VM/system errors, not just cancellation -- this
            // catch previously swallowed OutOfMemoryError/StackOverflowError/etc. along with ordinary
            // per-migration failures.
            rethrowIfFatal(e)
            // KMK Confirmed Blocker Remediation Phase 4 (extended by the follow-up pass): a
            // non-fatal exception here previously vanished with no signal to the caller. Now
            // reported truthfully -- completedFlags/skippedFlags list exactly which flag-gated
            // steps already ran or were determined not applicable (and therefore, for completed
            // steps, already produced real side effects this class does not undo) before the
            // failure. See MigrationOutcomeTest for the pure decision this delegates to.
            return MigrationOutcome.fromFailure(
                requestedFlags = flags,
                completedFlags = completedFlags,
                skippedFlags = skippedFlags,
                currentStep = currentStep,
                finalUpdateStarted = finalUpdateStarted,
                cause = e,
            )
        }
    }
}
