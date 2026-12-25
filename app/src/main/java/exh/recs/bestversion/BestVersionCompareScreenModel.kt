package exh.recs.bestversion

// KMK --> v0.7.8
import android.app.Application
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.chapter.model.toSChapter
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.system.DeviceUtil
import exh.recs.RecommendationErrorClassifier
import exh.recs.RecommendationErrorKind
import exh.recs.bestversion.fixture.BestVersionPairedFixtureRouteResolverContract
import exh.recs.matching.CrossExtensionGroupSelection
import exh.recs.matching.GroupJoinConfirmations
import exh.recs.matching.GroupTrackingMembershipCoordinator
import exh.recs.matching.MangaIdentityKey
import exh.recs.matching.MatchGroupWrite
import exh.recs.matching.SameMangaCandidateResult
import exh.recs.matching.SameMangaMatchSettings
import exh.recs.matching.SameMangaPreselectionMode
import exh.recs.matching.SameMangaPreselectionPolicy
import exh.recs.matching.SameMangaSearchScope
import exh.recs.matching.isCurrentRecord
import exh.source.isEhBasedSource
import exh.util.DispatcherHandle
import exh.util.ownedFixedThreadPoolDispatcherHandle
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.migration.models.MigrationFlag
import mihon.domain.migration.usecases.MigrateMangaUseCase
import mihon.domain.migration.usecases.MigrationOutcome
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import tachiyomi.domain.taste.interactor.UpsertMangaSourceQualitySignal
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.MangaSourceQualitySignal
import tachiyomi.domain.taste.repository.TasteRepository
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

sealed interface BestVersionStep {
    data object LoadingOrigin : BestVersionStep
    data object SearchingCandidates : BestVersionStep
    data object ConfirmCandidates : BestVersionStep
    data object LoadingChapters : BestVersionStep
    data object SelectChapter : BestVersionStep
    data object LoadingPreview : BestVersionStep
    data object ComparePreview : BestVersionStep
    data object PreparingMigration : BestVersionStep
    data class Error(val reason: BestVersionErrorReason) : BestVersionStep
    data object Done : BestVersionStep
}

sealed interface BestVersionErrorReason {
    data object Interrupted : BestVersionErrorReason
    data object OriginMissing : BestVersionErrorReason
    data object GroupConflict : BestVersionErrorReason
    data object GroupReviewRequired : BestVersionErrorReason
    data object SourceUnavailable : BestVersionErrorReason
    data class Recommendation(val kind: RecommendationErrorKind) : BestVersionErrorReason
}

// KMK R2-AUG-05-ACTUAL-BEST-VERSION-FAILURE-PATH: discloses whether an Available candidate
// chapter is the real (+/-0.01) match, a disclosed non-exact nearest-readable-chapter fallback (see
// BestVersionChapterMatcher.ChapterMatchResult.Nearest), or a chapter the user picked by hand via
// the bounded manual chapter picker. A Nearest match must never be presented to the user as if it
// were the same chapter as the origin -- the UI renders each case with different wording.
sealed interface ChapterMatchDisclosure {
    data object Exact : ChapterMatchDisclosure
    data class Nearest(val originChapterNumber: Double, val candidateChapterNumber: Double) : ChapterMatchDisclosure
    data object Manual : ChapterMatchDisclosure
}

sealed interface CandidateChapterState {
    data object Loading : CandidateChapterState
    data class Available(
        val chapter: SChapter,
        val totalChapters: Int,
        val matchDisclosure: ChapterMatchDisclosure = ChapterMatchDisclosure.Exact,
    ) : CandidateChapterState
    data object Unavailable : CandidateChapterState
    data class ChapterError(val reason: BestVersionErrorReason) : CandidateChapterState
}

sealed interface CandidatePreviewState {
    data object Loading : CandidatePreviewState
    data class Loaded(
        val pages: List<SampledPage>,
        // A page can be sampled successfully while its source-specific image URL lookup fails.
        // Keep those indexes so the row remains recoverable through candidate retry instead of
        // silently shrinking the preview and losing the failure context.
        val failedPageIndexes: Set<Int> = emptySet(),
    ) : CandidatePreviewState
    data class PreviewError(val reason: BestVersionErrorReason) : CandidatePreviewState
    // KMK v0.8.18: a candidate whose chapter was already CandidateChapterState.Unavailable before
    // startPreview() ran must never be sent into page-list/image-url fetching at all -- it is not a
    // "failure" (nothing was attempted), it is a deliberately skipped row. Kept distinct from
    // PreviewError so the UI can render "Chapter unavailable, preview skipped" instead of a
    // network/source failure message, and so it is never eligible for Retry (there is nothing to
    // retry -- the chapter itself is unavailable, not the preview fetch).
    data object Skipped : CandidatePreviewState
}

// Carries a source-aware eu.kanade.domain.manga.model.PagePreview instead of a raw URL string. A raw
// AsyncImage path can report sampled pages while every thumbnail fails, because sources that require
// source-specific preview fetching, headers, or cache behavior need PagePreviewFetcher's
// source-runtime boundary (SourceRuntime.run(..., SourceRuntimeOperation.PreviewImage)), which raw URL
// loading bypasses entirely. `preview.index`/`preview.imageUrl` are still available directly off
// [PagePreview] for any code that only needs the primitives.
data class SampledPage(val index: Int, val preview: eu.kanade.domain.manga.model.PagePreview)

/**
 * State for the reader-quality fullscreen candidate preview (the swipe/zoom pager opened via
 * "Open fullscreen compare"), kept deliberately separate from [CandidatePreviewState]'s bounded
 * [BestVersionPageSampler] thumbnail strip. That strip remains an intentional at-a-glance summary
 * (a handful of sampled thumbnails inline in the candidate row) and is unaffected by this type --
 * the confirmed gap this closes is specific to the fullscreen dialog, which previously rendered
 * only that same bounded sample instead of a genuine chapter-quality preview.
 *
 * [Loaded.pages] is the FULL raw page list for the candidate's matched chapter (fetched once via
 * `SourceRuntime.run(..., PageList)`), never truncated or sampled. Each page's image is resolved
 * lazily on demand (see [BestVersionCompareScreenModel.requestFullscreenPageImage]) as the pager
 * actually needs it, tracked per-index in [Loaded.pageImages] -- never eagerly for the whole
 * chapter, matching the real reader's own lazy-URL-resolution contract.
 */
sealed interface FullscreenPreviewState {
    data object Loading : FullscreenPreviewState
    data class Loaded(
        val key: MangaIdentityKey,
        val pages: List<Page>,
        val pageImages: PersistentMap<Int, PreviewPageImageState> = persistentMapOf(),
    ) : FullscreenPreviewState
    data class Error(val reason: BestVersionErrorReason) : FullscreenPreviewState
}

/** Per-page lazy image-resolution state within a [FullscreenPreviewState.Loaded] preview. */
sealed interface PreviewPageImageState {
    data object Loading : PreviewPageImageState
    data class Resolved(val preview: SampledPage) : PreviewPageImageState
    data class ImageLoadFailed(val preview: SampledPage) : PreviewPageImageState
    data class Failed(val reason: BestVersionErrorReason) : PreviewPageImageState
}
// KMK <--

// KMK Confirmed Blocker Remediation Corrective Completion Plan V3 2026-07-29 Phase B: pairs a
// dispatcher with an explicit close action, so [BestVersionCompareScreenModel.onDispose] never has to
// guess ownership from the dispatcher's runtime type. `close` defaults to a no-op: any dispatcher a
// caller (test or otherwise) supplies from outside is never closed unless that caller explicitly opts
// in by passing its own `close` action along with it.
// KMK V3 Phase B: the only handle in this file that legitimately owns its executor -- production
// default for [BestVersionCompareScreenModel]'s `dispatcherHandle` parameter. Identical concurrency
// limit to the pre-V3 hardcoded dispatcher; the only behavioral change is that closing it is now driven
// by this handle's own `close` action rather than by `is ExecutorCoroutineDispatcher` type-checking.
class BestVersionCompareScreenModel(
    val originMangaId: Long,
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val getMangaInteractor: GetManga = Injekt.get(),
    private val getChaptersByMangaId: GetChaptersByMangaId = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val migrateMangaUseCase: MigrateMangaUseCase = Injekt.get(),
    private val upsertQualitySignal: UpsertMangaSourceQualitySignal = Injekt.get(),
    // KMK Confirmed Blocker Remediation Corrective Completion Plan V2 2026-07-29: this used to be a
    // hardcoded property initializer, which eagerly spun up 5 real OS threads the moment this class
    // was constructed -- before init{} even ran -- with no way for a test to substitute a deterministic
    // dispatcher and, worse, no lifecycle hook ever closed the pool, leaking 5 threads every time this
    // screen was opened and disposed. Now injectable, defaulting to the exact same fixed-thread-pool
    // dispatcher in production (identical concurrency limit, identical SourceRuntime call sites).
    // KMK Confirmed Blocker Remediation Corrective Completion Plan V3 2026-07-29 Phase B: ownership of
    // the dispatcher's lifecycle is now an explicit contract (DispatcherHandle) instead of being
    // inferred from `dispatcher is ExecutorCoroutineDispatcher`. Inferring ownership from runtime type
    // was wrong: any externally-supplied executor-backed dispatcher (e.g. a caller's own pool passed in
    // deliberately without transferring ownership) was being closed out from under its real owner
    // purely because of its type, not because this instance actually created it. The default here is
    // the only case that legitimately owns its executor and wires a real close action; every other
    // handle (a TestDispatcher, or an externally-supplied dispatcher) must default `close` to a no-op.
    private val isLowRamDevice: Boolean = DeviceUtil.isLowRamDevice(Injekt.get<Application>()),
    private val dispatcherHandle: DispatcherHandle = ownedFixedThreadPoolDispatcherHandle(),
    private val candidateSearchGateway: BestVersionCandidateSearchGateway =
        SameMangaBestVersionCandidateSearchGateway(
            sourcePreferences = sourcePreferences,
            sourceManager = sourceManager,
            networkToLocalManga = networkToLocalManga,
            coroutineDispatcher = dispatcherHandle.dispatcher.limitedParallelism(
                exh.recs.RecommendationEffectiveResourcePolicy.sourceConcurrency(isLowRamDevice),
            ),
        ),
    private val fixtureOperationId: String? = null,
    private val fixtureRouteResolver: BestVersionPairedFixtureRouteResolverContract? = null,
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val getCrossSourceGroupPrimary: GetCrossSourceGroupPrimary = Injekt.get(),
    private val restoreCrossSourceGroupState: RestoreCrossSourceGroupState = Injekt.get(),
    private val identityController: exh.recs.matching.CrossSourceIdentityDecisionController =
        exh.recs.matching.CrossSourceIdentityDecisionController(),
    private val confirmedGroupTasteRatingActions: exh.recs.matching.ConfirmedGroupTasteRatingActions =
        exh.recs.matching.ConfirmedGroupTasteRatingManager(),
    private val migrationOperations: BestVersionMigrationOperations = BestVersionMigrationOperations.shared,
    private val restoreMigration: Boolean = true,
    private val hasCustomCover: (Manga) -> Boolean = { it.hasCustomCover() },
    private val groupTransaction: suspend (suspend () -> Boolean) -> Boolean = { operation ->
        Injekt.get<DatabaseHandler>().await(inTransaction = true) { operation() }
    },
    private val existingSearchHits: List<Long> = emptyList(),
    private val openComparisonDirectly: Boolean = false,
    private val useSavedGroups: Boolean = false,
    private val localTrackerRepository: () -> LocalTrackerRepository = { Injekt.get() },
    private var requestedChapterNumber: Double? = null,
    private var requestedOriginChapterId: Long? = null,
    private val groupRepository: () -> TasteRepository = { Injekt.get() },
    private val recordGroupConfirmations: (List<CrossSourceIdentityDecision>, String) -> Unit = { decisions, id ->
        if (decisions.isNotEmpty()) GroupJoinConfirmations().recordWritten(decisions, id)
    },
) : StateScreenModel<BestVersionCompareScreenModel.State>(State()) {

    // KMK V3 Phase B: kept as a plain val (not a computed property) so every existing SourceRuntime.run
    // call site below is unchanged -- only construction and disposal of the underlying dispatcher
    // changed, not how it's consumed mid-flight.
    private val coroutineDispatcher: CoroutineDispatcher = dispatcherHandle.dispatcher.limitedParallelism(
        exh.recs.RecommendationEffectiveResourcePolicy.sourceConcurrency(isLowRamDevice),
    )

    private var searchJob: Job? = null
    private var chapterLoadJob: Job? = null
    private var chapterRetryJob: Job? = null
    private var previewJob: Job? = null
    private var fullscreenPageListJob: Job? = null
    private var originLookupJob: Job? = null
    private var migrationObserver: Job? = null
    private var migrationSelectionJob: Job? = null
    private var observedMigration: BestVersionMigrationOperations.Operation? = null
    private var chapterLoadGeneration = 0L
    private val directComparisonStarted = java.util.concurrent.atomic.AtomicBoolean()
    private var previewRunGeneration = 0L
    private var originManga: Manga? = null
    private var disposed = false
    private var activeCandidateSearchGateway = candidateSearchGateway
    private var migrationPresetFlags: Set<MigrationFlag>? = null
    private var isCurrentMigrationTarget: suspend (Manga) -> Boolean = { getMangaInteractor.isCurrentRecord(it) }
    private val previewLoadCoordinator = BestVersionPreviewLoadCoordinator(
        exh.recs.RecommendationEffectiveResourcePolicy.previewConcurrency(isLowRamDevice),
    )

    // KMK Confirmed Blocker Remediation Corrective Completion Plan V3 2026-07-29 Phase A: exposed
    // (package-private, not just testable via side effects) so a test can await the coroutine
    // confirmMigration() launches and assert directly on its own terminal Job state -- the only way to
    // actually prove a CancellationException propagates out of that coroutine instead of being silently
    // turned into a BestVersionStep.Error, rather than merely inferring propagation from the absence of
    // a receipt.
    internal var migrationJob: Job? = null
        private set

    data class State(
        val step: BestVersionStep = BestVersionStep.LoadingOrigin,
        val originManga: Manga? = null,
        val candidates: PersistentMap<Source, SameMangaCandidateResult> = persistentMapOf(),
        val selectedKeys: Set<MangaIdentityKey> = emptySet(),
        val manuallyDeselectedKeys: Set<MangaIdentityKey> = emptySet(),
        val needsGroupSetup: Boolean = false,
        val groupMainKey: MangaIdentityKey? = null,
        val unresolvedGroupMembers: List<CrossSourceMangaLink> = emptyList(),
        val localTrackingStatus: LocalTrackedWorkStatus = LocalTrackedWorkStatus.PLANNED,
        val selectedChapterNumber: Double? = null,
        val originChapters: List<Chapter> = emptyList(),
        val candidateChapters: PersistentMap<MangaIdentityKey, CandidateChapterState> = persistentMapOf(),
        // KMK R2-AUG-05: raw fetched chapter list per non-origin candidate, kept so the UI can
        // offer a bounded manual chapter picker scoped to that candidate's own chapters instead of
        // being stuck with the auto-matched (possibly Nearest, non-exact) chapter. Never populated
        // for the origin (its chapter is resolved locally, not via a fetched SChapter list).
        val candidateChapterLists: PersistentMap<MangaIdentityKey, List<SChapter>> = persistentMapOf(),
        val candidatePreviews: PersistentMap<MangaIdentityKey, CandidatePreviewState> = persistentMapOf(),
        // Per-candidate retry generations prevent an older preview request from overwriting a
        // newer retry result after both requests overlap.
        val candidatePreviewGenerations: PersistentMap<MangaIdentityKey, Int> = persistentMapOf(),
        // Run generation prevents a completed preview request from publishing after a newer
        // startPreview() call has replaced the preview set.
        val previewRunGeneration: Long = 0L,
        // The reader-quality fullscreen preview has its own
        // state -- only one candidate's fullscreen preview can be open at a time (matches the
        // existing UI, which tracks a single fullscreenCandidateKey). Null when the dialog is
        // closed. See [FullscreenPreviewState]'s doc comment for why this is separate from
        // [candidatePreviews].
        val fullscreenPreview: FullscreenPreviewState? = null,
        // Retains the candidate identity while its full page list is loading or has failed, so the
        // fullscreen error state can retry the same chapter without guessing from UI state.
        val fullscreenCandidateKey: MangaIdentityKey? = null,
        // Per-page retry generation counters for the fullscreen preview, keyed by page index within
        // whichever candidate is currently open. Reset whenever a different candidate's fullscreen
        // preview opens. Same capture-before-async-op / compare-and-set-on-write shape as
        // SourceRuntimeFailureRegistry.clearIfUnchanged (R2 fix6) -- see
        // resolveFullscreenPageImage's doc comment for the exact contract this enforces.
        val fullscreenPageGenerations: PersistentMap<Int, Int> = persistentMapOf(),
        // KMK C2 (HR-2026-08-26-RATED-COLLECTIONS-AND-BEST-VERSION-CORRECTIONS, E4.2): monotonic
        // generation bumped on every openFullscreenCandidate/closeFullscreenCandidate call.
        // FullscreenPreviewState.Loading carries no candidate identity by itself, so two overlapping
        // opens for different candidates previously had no way to tell which in-flight fetch was
        // still "current" -- an older candidate's response could win the race and populate a newer
        // candidate's dialog. See openFullscreenCandidate's doc comment for the exact guard this
        // enables.
        val fullscreenOpenGeneration: Int = 0,
        val sampleSize: Int = 5,
        val avoidFirstPages: Boolean = true,
        val selectedBestKey: MangaIdentityKey? = null,
        val migrationConfirmation: BestVersionMigrationConfirmation? = null,
        val isMigrating: Boolean = false,
        val migrationComplete: Boolean = false,
        // KMK v0.8.16: local manga id of the migration/copy target, resolved once confirmMigration()
        // succeeds. Candidates are already localized (real local ids) by SameMangaCandidateSearcher
        // before this screen ever sees them, so target.id is already the correct id to store here --
        // no second networkToLocalManga call is needed. Null means Done must fall back to pop().
        val completedTargetMangaId: Long? = null,
        // KMK v0.8.18: true when Done was reached via keepCurrentVersion() (selecting the origin as
        // best) rather than an actual migrateMangaUseCase migrate/copy -- lets the Done screen show
        // truthful "kept current version" wording instead of "migration complete".
        val keptCurrentVersion: Boolean = false,
        val copiedVersion: Boolean = false,
        val migrationFailure: BestVersionMigrationResult.Failure? = null,
    ) {
        val searchProgress: Int get() = candidates.count { it.value !is SameMangaCandidateResult.Loading }
        val searchTotal: Int get() = candidates.size
        val canConfirmCandidates: Boolean
            get() = originManga != null &&
                (
                    searchProgress == searchTotal || candidates.values.any {
                        it is SameMangaCandidateResult.Success && it.results.isNotEmpty()
                    }
                    )

        // KMK v0.8.18: identity key for the origin/current manga, used to recognize origin rows
        // across selection, chapter-loading, and preview without repeating the source+url comparison.
        internal fun comparisonChapter(key: MangaIdentityKey?): SChapter? =
            key?.let { (candidateChapters[it] as? CandidateChapterState.Available)?.chapter }

        val originKey: MangaIdentityKey?
            get() = originManga?.let { MangaIdentityKey(it.source, it.url) }

        // KMK v0.8.18: real migration-eligible candidates only (never includes origin) -- this is
        // deliberately unchanged from before v0.8.18 so the existing migrate/copy confirmation dialog
        // logic in BestVersionCompareScreen.kt (which looks a selected key up in this list) can never
        // resolve the origin as a migration target. Selecting origin routes through
        // BestVersionCompareScreenModel.keepCurrentVersion() instead, never through this list.
        val selectedCandidates: List<Manga>
            get() = candidates.values
                .filterIsInstance<SameMangaCandidateResult.Success>()
                .flatMap { it.results }
                .filter { MangaIdentityKey(it.source, it.url) in selectedKeys }

        internal val allowsMigrationConfirmation: Boolean
            get() = step == BestVersionStep.ComparePreview || step == BestVersionStep.SelectChapter

        internal val activeMigrationConfirmation: BestVersionMigrationConfirmation?
            get() {
                val key = selectedBestKey ?: return null
                val target = selectedCandidates.find { it.source == key.source && it.url == key.url } ?: return null
                return migrationConfirmation?.takeIf { it.matches(target) }
            }

        // KMK v0.8.18: the full comparison set shown in chapter selection/preview/compare -- origin
        // always first (fixed baseline, not subject to toggleSelection()), followed by every selected
        // real candidate. Chapter-loading and preview both iterate this list instead of
        // [selectedCandidates] so origin is visible and previewable alongside real candidates.
        val compareCandidates: List<Manga>
            get() = listOfNotNull(originManga) + selectedCandidates
    }

    init {
        val operation = if (restoreMigration) migrationOperations.current(originMangaId) else null
        if (operation != null) {
            observeMigration(operation)
        } else {
            loadOrigin()
        }
    }

    private fun loadOrigin() {
        originLookupJob = screenModelScope.launch {
            val initial = getMangaInteractor.await(originMangaId)
            val manga = if (useSavedGroups && existingSearchHits.isNotEmpty() && initial != null) {
                chooseSearchOrigin(initial)
            } else {
                initial
            }
            if (!currentCoroutineContext().isActive) return@launch
            if (manga == null) {
                mutableState.update {
                    it.copy(step = BestVersionStep.Error(BestVersionErrorReason.OriginMissing))
                }
                return@launch
            }
            originManga = manga
            mutableState.update { it.copy(originManga = manga) }
            if (fixtureOperationId != null) {
                val binding = fixtureRouteResolver?.resolve(fixtureOperationId, manga)
                if (binding == null) {
                    mutableState.update {
                        it.copy(step = BestVersionStep.Error(BestVersionErrorReason.SourceUnavailable))
                    }
                    return@launch
                }
                activeCandidateSearchGateway = binding.candidateSearchGateway
                migrationPresetFlags = binding.migrationPresetFlags
                isCurrentMigrationTarget = binding.isCurrentTarget
            }
            if (useSavedGroups) {
                openSavedGroup(manga)
            } else if (existingSearchHits.isEmpty()) {
                startSearch(manga)
            } else {
                val hits = existingSearchHits.distinct().mapNotNull { getMangaInteractor.await(it) }
                currentCoroutineContext().ensureActive()
                val grouped = hits.groupBy { it.source }.mapNotNull { (id, matches) ->
                    sourceManager.get(id)?.let { it to SameMangaCandidateResult.Success(matches) }
                }.toMap()
                mutableState.update {
                    it.copy(
                        candidates = grouped.toPersistentMap(),
                        selectedKeys = hits.filterNot { it.id == manga.id }
                            .map { MangaIdentityKey(it.source, it.url) }.toSet(),
                    )
                }
                loadChapters(state.value.compareCandidates)
            }
        }
    }

    // KMK Confirmed Blocker Remediation Corrective Completion Plan V2 2026-07-29: closes the
    // fixed-thread-pool dispatcher this instance created for itself, so it no longer leaks 5 real OS
    // threads every time this screen is disposed.
    // KMK V3 Phase B: closing now runs `dispatcherHandle.close`, the explicit action supplied at
    // construction time, instead of inferring ownership from the dispatcher's runtime type. The
    // production default wires a real close action for the executor it created; any handle built from
    // an externally-supplied dispatcher (test or otherwise) defaults `close` to a no-op, so this call
    // can never reach into and shut down a dispatcher this instance doesn't own. Guarded by `disposed`
    // so a second onDispose() call (defensive; Voyager should only call this once) can never invoke the
    // close action twice.
    override fun onDispose() {
        super.onDispose()
        originLookupJob?.cancel()
        searchJob?.cancel()
        chapterLoadJob?.cancel()
        chapterRetryJob?.cancel()
        previewJob?.cancel()
        fullscreenPageListJob?.cancel()
        migrationObserver?.cancel()
        previewRunGeneration++
        mutableState.update { it.copy(previewRunGeneration = previewRunGeneration) }
        if (!disposed) {
            disposed = true
            dispatcherHandle.close()
        }
    }

    private suspend fun chooseSearchOrigin(initial: Manga): Manga {
        if (getCrossSourceMangaLinks.awaitBySourceUrl(initial.source, initial.url) != null) return initial
        val known = existingSearchHits.distinct().filterNot { it == initial.id }.mapNotNull { id ->
            val manga = getMangaInteractor.await(id) ?: return@mapNotNull null
            val link = getCrossSourceMangaLinks.awaitBySourceUrl(manga.source, manga.url) ?: return@mapNotNull null
            link.groupId to manga
        }
        if (known.map { it.first }.distinct().size != 1) return initial
        return known.firstOrNull { it.second.favorite }?.second ?: known.first().second
    }

    fun reloadSavedGroup() {
        val manga = originManga ?: return
        originLookupJob?.cancel()
        originLookupJob = screenModelScope.launch { openSavedGroup(manga) }
    }

    private suspend fun openSavedGroup(manga: Manga) {
        try {
            val links = GroupTrackingMembershipCoordinator.withMembershipLock {
                val link = getCrossSourceMangaLinks.awaitBySourceUrl(manga.source, manga.url)
                val groupId = link?.groupId ?: return@withMembershipLock null
                val main = getCrossSourceGroupPrimary.awaitByGroupId(groupId)
                getCrossSourceMangaLinks.awaitByGroupId(groupId) to main
            }
            val tracker = localTrackerRepository()
            val trackedStatus = tracker.getWorkIdBySourceUrl(manga.source, manga.url)
                ?.let { tracker.getWork(it)?.status } ?: LocalTrackedWorkStatus.PLANNED
            if (links == null) {
                mutableState.update { it.copy(needsGroupSetup = true, localTrackingStatus = trackedStatus) }
                return
            }

            val (members, main) = links
            val alternatives = members.filterNot { it.source == manga.source && it.url == manga.url }
            val membersByManga = alternatives.associateWith { getMangaInteractor.await(it.url, it.source) }
            val versions = membersByManga.values.filterNotNull()
            val bySource = versions.groupBy { sourceManager.getOrStub(it.source) }
            mutableState.update {
                it.copy(
                    needsGroupSetup = false,
                    groupMainKey = main?.let { MangaIdentityKey(it.source, it.url) },
                    unresolvedGroupMembers = membersByManga.filterValues { member -> member == null }.keys.toList(),
                    localTrackingStatus = trackedStatus,
                    candidates = bySource.mapValues { (_, editions) -> SameMangaCandidateResult.Success(editions) }.toPersistentMap(),
                    selectedKeys = versions.map { MangaIdentityKey(it.source, it.url) }.toSet(),
                )
            }
            loadChapters(state.value.compareCandidates)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mutableState.update {
                it.copy(
                    needsGroupSetup = false,
                    step = BestVersionStep.Error(BestVersionErrorReason.Recommendation(RecommendationErrorClassifier.classify(e))),
                )
            }
        }
    }

    private fun startSearch(manga: Manga) {
        val settings = resolveSettings()
        val sources = activeCandidateSearchGateway.getGlobalSearchSources()
        mutableState.update {
            it.copy(
                step = BestVersionStep.SearchingCandidates,
                candidates = sources.associateWith<Source, SameMangaCandidateResult> {
                    SameMangaCandidateResult.Loading
                }.toPersistentMap(),
                candidatePreviews = persistentMapOf(),
                candidatePreviewGenerations = persistentMapOf(),
                sampleSize = settings.previewSampleSize,
                avoidFirstPages = settings.avoidFirstPages,
            )
        }
        val queries = exh.recs.matching.CrossExtensionMatchQueryPlanner.buildQueries(manga)
        searchJob = screenModelScope.launch(coroutineDispatcher) {
            try {
                activeCandidateSearchGateway.search(
                    queries = queries,
                    settings = settings,
                    originManga = manga,
                    sources = sources,
                    scope = SameMangaSearchScope.GLOBAL_BOUNDED,
                ) { result ->
                    if (isActive && !disposed) {
                        updateCandidate(result.source, result.result, settings.preselectionMode)
                        if (openComparisonDirectly && state.value.selectedCandidates.isNotEmpty() &&
                            directComparisonStarted.compareAndSet(false, true)
                        ) {
                            loadChapters(state.value.compareCandidates)
                        }
                    }
                }
                if (isActive) {
                    if (openComparisonDirectly) {
                        if (directComparisonStarted.compareAndSet(false, true)) loadChapters(state.value.compareCandidates)
                    } else {
                        mutableState.update { it.copy(step = BestVersionStep.ConfirmCandidates) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isActive && !disposed && !directComparisonStarted.get()) {
                    mutableState.update {
                        it.copy(
                            step = BestVersionStep.Error(
                                BestVersionErrorReason.Recommendation(
                                    RecommendationErrorClassifier.classify(e),
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun updateCandidate(source: Source, result: SameMangaCandidateResult, preselectionMode: SameMangaPreselectionMode) {
        val origin = originManga
        mutableState.update { current ->
            val newCandidates = current.candidates.mutate { it[source] = result }
            // Later results remain in Review matches. Keep the open chapter and ready rows stable.
            val newSelected = if (result is SameMangaCandidateResult.Success && !directComparisonStarted.get()) {
                val newKeys = result.results.mapNotNull { manga ->
                    val key = MangaIdentityKey(manga.source, manga.url)
                    if (origin != null && manga.source == origin.source && manga.url == origin.url) return@mapNotNull null
                    if (key in current.manuallyDeselectedKeys) return@mapNotNull null
                    if (key in result.confirmedKeys ||
                        (origin != null && SameMangaPreselectionPolicy.shouldSelect(preselectionMode, origin, manga))
                    ) {
                        key
                    } else {
                        null
                    }
                }.toSet()
                current.selectedKeys + newKeys
            } else {
                current.selectedKeys
            }
            current.copy(
                step = if (current.step == BestVersionStep.SearchingCandidates) {
                    BestVersionStep.ConfirmCandidates
                } else {
                    current.step
                },
                candidates = newCandidates,
                selectedKeys = newSelected,
            )
        }
    }

    fun toggleSelection(key: MangaIdentityKey) {
        val origin = originManga
        if (origin != null && key.source == origin.source && key.url == origin.url) return
        mutableState.update { current ->
            if (key in current.selectedKeys) {
                current.copy(
                    selectedKeys = current.selectedKeys - key,
                    manuallyDeselectedKeys = current.manuallyDeselectedKeys + key,
                )
            } else {
                current.copy(
                    selectedKeys = current.selectedKeys + key,
                    manuallyDeselectedKeys = current.manuallyDeselectedKeys - key,
                )
            }
        }
    }

    // KMK v0.8.18: proceeds using the full comparison set (origin + selected real candidates)
    // instead of just the real candidates -- origin must always reach chapter/preview even when zero
    // real candidates are selected (e.g. no matches found, or the user deselected every real
    // candidate and just wants to confirm they're already on the best version).
    fun confirmCandidates() {
        if (!state.value.canConfirmCandidates) return
        // A staged candidate list can be visible while slower sources are still finishing. Once
        // the user confirms, stop that search so late results cannot change the chapter workload.
        searchJob?.cancel()
        val compare = state.value.compareCandidates
        if (compare.isEmpty()) return
        loadChapters(compare)
    }

    /**
     * Re-fetches only candidates whose chapter request currently failed. Successful, unavailable,
     * and manually selected rows remain untouched so a single Retry cannot discard usable work.
     */
    fun retryFailedChapterLoads() {
        val current = state.value
        val retryableKeys = current.candidateChapters
            .filterValues { it is CandidateChapterState.ChapterError && it.reason != BestVersionErrorReason.SourceUnavailable }
            .keys
        if (retryableKeys.isEmpty()) return
        val candidates = current.compareCandidates.filter { MangaIdentityKey(it.source, it.url) in retryableKeys }
        val targetChapterNumber = current.selectedChapterNumber
        chapterRetryJob?.cancel()
        val retryGeneration = chapterLoadGeneration
        mutableState.update {
            it.copy(
                candidateChapters = it.candidateChapters.mutate { chapters ->
                    retryableKeys.forEach { key -> chapters[key] = CandidateChapterState.Loading }
                },
            )
        }
        // Keep retries under the same owner as the initial chapter load. Without this, a retry
        // could outlive a newer confirm/retry operation and write stale chapter state after the
        // newer generation had already published its result.
        chapterRetryJob = screenModelScope.launch(coroutineDispatcher) {
            val results = candidates.map { manga ->
                async { loadCandidateChapter(manga, targetChapterNumber, bypassSuppression = true) }
            }.awaitAll()
            if (isActive && !disposed && retryGeneration == chapterLoadGeneration) {
                mutableState.update { currentState ->
                    currentState.copy(
                        candidateChapters = currentState.candidateChapters.mutate { chapters ->
                            results.forEach { (key, chapterState, _) -> chapters[key] = chapterState }
                        },
                        candidateChapterLists = currentState.candidateChapterLists.mutate { chapterLists ->
                            results.forEach { (key, _, chapters) ->
                                if (chapters != null) chapterLists[key] = chapters
                            }
                        },
                    )
                }
            }
        }
    }

    fun chooseComparisonChapter(chapter: SChapter) {
        val current = state.value
        val fromLibrary = current.originChapters.firstOrNull { it.url == chapter.url }
        requestedOriginChapterId = fromLibrary?.id
        requestedChapterNumber = fromLibrary?.chapterNumber
            ?: BestVersionChapterMatcher.normalizeChapter(chapter, current.originManga?.title.orEmpty()).chapter_number.toDouble()
        loadChapters(current.compareCandidates, chapter.url)
    }

    private fun loadChapters(candidates: List<Manga>, requestedOriginUrl: String? = null) {
        val origin = originManga ?: return
        chapterLoadJob?.cancel()
        chapterRetryJob?.cancel()
        val loadGeneration = ++chapterLoadGeneration
        mutableState.update { it.copy(step = BestVersionStep.LoadingChapters) }
        chapterLoadJob = screenModelScope.launch(coroutineDispatcher) {
            // Load origin chapters to determine default chapter
            val originChapters = try {
                getChaptersByMangaId.await(origin.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val originKey = MangaIdentityKey(origin.source, origin.url)
            val requestedNumber = requestedChapterNumber
            val targetOriginId = requestedOriginChapterId
            // Search hits may never have been opened. Reuse the same chapter lookup used for other versions.
            val (_, remoteOriginState, remoteOriginChapters) = if (originChapters.isEmpty() && openComparisonDirectly) {
                loadCandidateChapter(origin, requestedNumber)
            } else {
                Triple(originKey, CandidateChapterState.Unavailable, null)
            }
            val localChapter = originChapters.firstOrNull { chapter ->
                chapter.id == targetOriginId || (requestedOriginUrl != null && chapter.url == requestedOriginUrl)
            } ?: if (requestedNumber == null) {
                BestVersionChapterMatcher.selectDefaultChapter(originChapters)
            } else {
                originChapters.firstOrNull { chapter -> chapter.chapterNumber == requestedNumber }
            }
            val remoteChapter = remoteOriginChapters?.firstOrNull { it.url == requestedOriginUrl }
                ?: (remoteOriginState as? CandidateChapterState.Available)
                    ?.takeIf { it.matchDisclosure == ChapterMatchDisclosure.Exact }?.chapter
            val targetChapterNumber = requestedNumber ?: localChapter?.chapterNumber
                ?: remoteChapter?.chapter_number?.toDouble()
            val originChapter = localChapter?.toSChapter() ?: remoteChapter
            val originChapterState = if (originChapter != null) {
                CandidateChapterState.Available(
                    originChapter,
                    remoteOriginChapters?.size ?: originChapters.size,
                    if (originChapter.url == requestedOriginUrl || (targetOriginId != null && localChapter?.id == targetOriginId)) {
                        ChapterMatchDisclosure.Manual
                    } else {
                        ChapterMatchDisclosure.Exact
                    },
                )
            } else {
                remoteOriginState.takeUnless { it is CandidateChapterState.Available } ?: CandidateChapterState.Unavailable
            }

            val nonOriginCandidates = candidates.filterNot { it.source == origin.source && it.url == origin.url }

            // Publish the origin and loading candidates immediately. Previously the screen stayed on
            // LoadingChapters until every candidate's request completed because the whole set was
            // awaited before the first state update. One slow source could therefore hide usable
            // matches and make Best Version appear stuck even when other candidates were ready.
            // Each child remains independently bounded by loadCandidateChapter's SourceRuntime and
            // timeout contract; the generation check prevents a superseded load from publishing.
            val initialChapterStates = nonOriginCandidates.associate {
                MangaIdentityKey(it.source, it.url) to CandidateChapterState.Loading
            } + (originKey to originChapterState)
            if (!isActive || disposed || loadGeneration != chapterLoadGeneration) return@launch
            mutableState.update {
                it.copy(
                    originChapters = originChapters,
                    selectedChapterNumber = targetChapterNumber,
                    candidateChapters = initialChapterStates.toPersistentMap(),
                    candidateChapterLists = if (remoteOriginChapters == null) {
                        persistentMapOf()
                    } else {
                        persistentMapOf(originKey to remoteOriginChapters)
                    },
                    step = BestVersionStep.SelectChapter,
                )
            }

            // Each candidate publishes independently. Do not await a source in list order: one
            // slow or stalled source must not prevent later candidates from becoming usable.
            nonOriginCandidates.forEach { manga ->
                launch {
                    val (key, chapterState, chapters) = loadCandidateChapter(manga, targetChapterNumber)
                    if (!isActive || disposed || loadGeneration != chapterLoadGeneration) return@launch
                    mutableState.update {
                        it.copy(
                            candidateChapters = it.candidateChapters.mutate { states ->
                                states[key] = chapterState
                            },
                            candidateChapterLists = it.candidateChapterLists.mutate { lists ->
                                if (chapters != null) lists[key] = chapters
                            },
                        )
                    }
                }
            }
        }
    }

    private suspend fun loadCandidateChapter(
        manga: Manga,
        targetChapterNumber: Double?,
        bypassSuppression: Boolean = false,
    ): Triple<MangaIdentityKey, CandidateChapterState, List<SChapter>?> {
        val key = MangaIdentityKey(manga.source, manga.url)
        val source = sourceManager.get(manga.source)
        if (source == null) {
            return Triple(key, CandidateChapterState.ChapterError(BestVersionErrorReason.SourceUnavailable), null)
        }
        if (useSavedGroups && targetChapterNumber != null && !bypassSuppression) {
            val localChapters = try {
                getChaptersByMangaId.await(manga.id).map { it.toSChapter() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val match = BestVersionChapterMatcher.findMatch(targetChapterNumber, localChapters, manga.title)
            if (match is BestVersionChapterMatcher.ChapterMatchResult.Exact) {
                return Triple(key, CandidateChapterState.Available(match.chapter, localChapters.size), localChapters)
            }
        }
        // KMK v0.8.10-fix4: use the shared SourceRuntime boundary for source exceptions.
        val sManga = manga.toSManga()
        return try {
            withTimeout(CHAPTER_LIST_TIMEOUT_MS) {
                SourceRuntime.run(
                    source,
                    SourceRuntimeOperation.MangaUpdate,
                    coroutineDispatcher,
                    bypassSuppression = bypassSuppression,
                ) {
                    getMangaUpdate(
                        manga = sManga,
                        chapters = emptyList(),
                        fetchDetails = false,
                        fetchChapters = true,
                    ).chapters
                }.fold(
                    onSuccess = { chapters ->
                        val matchResult = if (targetChapterNumber != null) {
                            BestVersionChapterMatcher.findMatch(targetChapterNumber, chapters, manga.title)
                        } else {
                            BestVersionChapterMatcher.selectLatestCandidate(chapters, manga.title)
                                ?.let { BestVersionChapterMatcher.ChapterMatchResult.Exact(it) }
                        }
                        val state: CandidateChapterState = if (matchResult != null) {
                            CandidateChapterState.Available(
                                chapter = matchResult.chapter,
                                totalChapters = chapters.size,
                                matchDisclosure = when (matchResult) {
                                    is BestVersionChapterMatcher.ChapterMatchResult.Exact -> ChapterMatchDisclosure.Exact
                                    is BestVersionChapterMatcher.ChapterMatchResult.Nearest -> ChapterMatchDisclosure.Nearest(
                                        originChapterNumber = matchResult.originChapterNumber,
                                        candidateChapterNumber = matchResult.candidateChapterNumber,
                                    )
                                },
                            )
                        } else {
                            CandidateChapterState.Unavailable
                        }
                        Triple(key, state, chapters)
                    },
                    onFailure = { throwable ->
                        Triple(
                            key,
                            CandidateChapterState.ChapterError(
                                BestVersionErrorReason.Recommendation(RecommendationErrorClassifier.classify(throwable)),
                            ),
                            null,
                        )
                    },
                )
            }
        } catch (e: TimeoutCancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            Triple(
                key,
                CandidateChapterState.ChapterError(
                    BestVersionErrorReason.Recommendation(RecommendationErrorKind.Timeout),
                ),
                null,
            )
        }
    }

    // KMK R2-AUG-05-ACTUAL-BEST-VERSION-FAILURE-PATH: bounded manual chapter override -- lets the
    // user pick a different chapter from THIS candidate's own already-fetched chapter list instead of
    // being stuck with the auto-matched (possibly disclosed-as-Nearest) chapter. [chapter] must come
    // from `state.value.candidateChapterLists[key]` (the candidate's own fetched list) -- this never
    // substitutes another source's/candidate's pages, it only changes which of THIS candidate's own
    // chapters is used for chapter-loading/preview. A no-op for the origin (which has no fetched
    // chapter list here) or a key with no fetched chapter list at all.
    fun selectManualChapter(key: MangaIdentityKey, chapter: SChapter) {
        val chapters = state.value.candidateChapterLists[key] ?: return
        if (chapter !in chapters) return
        val mangaTitle = state.value.compareCandidates
            .firstOrNull { it.source == key.source && it.url == key.url }
            ?.title
            .orEmpty()
        val normalizedChapter = BestVersionChapterMatcher.normalizeChapter(chapter, mangaTitle)
        mutableState.update { current ->
            val previous = current.candidateChapters[key] as? CandidateChapterState.Available
            if (previous?.chapter?.url == normalizedChapter.url) {
                return@update current.copy(
                    candidateChapters = current.candidateChapters.put(
                        key,
                        previous.copy(matchDisclosure = ChapterMatchDisclosure.Manual),
                    ),
                )
            }
            current.copy(
                candidatePreviews = current.candidatePreviews.mutate { it.remove(key) },
                candidatePreviewGenerations = current.candidatePreviewGenerations.mutate {
                    it[key] = (it[key] ?: 0) + 1
                },
                candidateChapters = current.candidateChapters.mutate {
                    it[key] = CandidateChapterState.Available(
                        chapter = normalizedChapter,
                        totalChapters = chapters.size,
                        matchDisclosure = ChapterMatchDisclosure.Manual,
                    )
                },
            )
        }
    }

    // Opens the reader-quality fullscreen preview for
    // [key] -- fetches that candidate's FULL page list (no BestVersionPageSampler truncation) via
    // the same SourceRuntime.run(..., PageList) boundary every other Best Version page-list fetch
    // uses. Image URLs are resolved lazily per-page afterward (see requestFullscreenPageImage), not
    // here -- this only needs the page count/identity, not every image.
    // KMK C2 (E4.2): bumps State.fullscreenOpenGeneration before launching and captures it in
    // [nextGeneration]. The completion handler only writes if that generation is still current --
    // this is request/candidate ownership, not the previous (and insufficient) check of "is the
    // state still exactly Loading," which could not distinguish an older overlapping open (for a
    // different key) from the newer one the user actually wants to see. Without this, tapping a
    // second candidate's fullscreen preview before the first one's page-list fetch resolved could
    // let the FIRST (now stale) response populate the dialog the user opened SECOND.
    fun openFullscreenCandidate(key: MangaIdentityKey) {
        fullscreenPageListJob?.cancel()
        fullscreenPageListJob = null
        val chapterState = state.value.candidateChapters[key] as? CandidateChapterState.Available ?: return
        val manga = state.value.compareCandidates.find { it.source == key.source && it.url == key.url } ?: return
        val source = sourceManager.get(manga.source) as? HttpSource
        val nextGeneration = state.value.fullscreenOpenGeneration + 1
        if (source == null) {
            mutableState.update {
                it.copy(
                    fullscreenPreview = FullscreenPreviewState.Error(BestVersionErrorReason.SourceUnavailable),
                    fullscreenCandidateKey = key,
                    fullscreenPageGenerations = persistentMapOf(),
                    fullscreenOpenGeneration = nextGeneration,
                )
            }
            return
        }
        mutableState.update {
            it.copy(
                fullscreenPreview = FullscreenPreviewState.Loading,
                fullscreenCandidateKey = key,
                fullscreenPageGenerations = persistentMapOf(),
                fullscreenOpenGeneration = nextGeneration,
            )
        }
        fullscreenPageListJob = screenModelScope.launch(coroutineDispatcher) {
            val result = withTimeoutOrNull(FULLSCREEN_PAGE_LIST_TIMEOUT_MS) {
                SourceRuntime.run(source, SourceRuntimeOperation.PageList, coroutineDispatcher) {
                    getPageList(chapterState.chapter)
                }
            }
            if (!isActive || disposed) return@launch
            mutableState.update { current ->
                // A newer openFullscreenCandidate/closeFullscreenCandidate call may have already
                // superseded this one while the fetch was in flight -- never clobber a newer request
                // with a stale result. Keyed on the generation captured before this coroutine ever
                // started, not on the current preview's runtime type.
                if (current.fullscreenOpenGeneration != nextGeneration) return@update current
                if (result == null) {
                    current.copy(
                        fullscreenPreview = FullscreenPreviewState.Error(
                            BestVersionErrorReason.Recommendation(RecommendationErrorKind.Timeout),
                        ),
                    )
                } else {
                    result.fold(
                        onSuccess = { pages ->
                            current.copy(
                                fullscreenPreview = if (pages.isEmpty()) {
                                    FullscreenPreviewState.Error(
                                        BestVersionErrorReason.Recommendation(RecommendationErrorKind.Internal),
                                    )
                                } else {
                                    FullscreenPreviewState.Loaded(key = key, pages = pages)
                                },
                            )
                        },
                        onFailure = { throwable ->
                            current.copy(
                                fullscreenPreview = FullscreenPreviewState.Error(
                                    BestVersionErrorReason.Recommendation(RecommendationErrorClassifier.classify(throwable)),
                                ),
                            )
                        },
                    )
                }
            }
        }
    }

    fun closeFullscreenCandidate() {
        fullscreenPageListJob?.cancel()
        fullscreenPageListJob = null
        mutableState.update {
            it.copy(
                fullscreenPreview = null,
                fullscreenCandidateKey = null,
                fullscreenPageGenerations = persistentMapOf(),
                // KMK C2 (E4.2): a still-in-flight open must never repopulate the dialog after it has
                // been explicitly closed.
                fullscreenOpenGeneration = it.fullscreenOpenGeneration + 1,
            )
        }
    }

    /** Retries the full page-list request for the candidate currently showing a fullscreen error. */
    fun retryFullscreenCandidate() {
        val current = state.value
        if (current.fullscreenPreview !is FullscreenPreviewState.Error) return
        current.fullscreenCandidateKey?.let(::openFullscreenCandidate)
    }

    // Lazily resolves one page's image only if it has
    // never been requested before -- a Failed page waits for an explicit retryFullscreenPageImage
    // call rather than silently re-attempting on every recomposition. This is what the fullscreen
    // pager calls as the user swipes to a page it hasn't shown yet.
    fun requestFullscreenPageImage(pageIndex: Int) {
        val loaded = state.value.fullscreenPreview as? FullscreenPreviewState.Loaded ?: return
        if (loaded.pageImages.containsKey(pageIndex)) return
        resolveFullscreenPageImage(pageIndex, forceRetry = false)
    }

    // A fullscreen Retry affordance is visible on an individual failed page, but its action is a
    // same-screen recovery action: retry every page currently exposing Retry, while preserving
    // Coil can fail after source URL resolution succeeds; preserve that failure in fullscreen
    // state so the existing retry scope can include the page.
    fun reportFullscreenPageImageLoadFailed(
        candidateKey: MangaIdentityKey,
        pageIndex: Int,
        expectedOpenGeneration: Int,
        expectedPageGeneration: Int,
    ) {
        if (disposed) return
        mutableState.update { current ->
            if (disposed || current.fullscreenOpenGeneration != expectedOpenGeneration) return@update current
            val loaded = current.fullscreenPreview as? FullscreenPreviewState.Loaded ?: return@update current
            if (loaded.key != candidateKey) return@update current
            if (!BestVersionPreviewRetryPolicy.isCurrent(
                    current.fullscreenPageGenerations,
                    pageIndex,
                    expectedPageGeneration,
                )
            ) {
                return@update current
            }
            val resolved = loaded.pageImages[pageIndex] as? PreviewPageImageState.Resolved ?: return@update current
            current.copy(
                fullscreenPreview = loaded.copy(
                    pageImages = loaded.pageImages.put(
                        pageIndex,
                        PreviewPageImageState.ImageLoadFailed(resolved.preview),
                    ),
                ),
            )
        }
    }

    // Retry all currently failed fullscreen pages (typed source failures and Coil byte failures),
    // while preserving resolved pages and requests that are still loading.
    fun retryFullscreenPageImage(pageIndex: Int) {
        var retryIndexes = emptyList<Int>()
        var retryKey: MangaIdentityKey? = null
        mutableState.update { current ->
            val currentLoaded = current.fullscreenPreview as? FullscreenPreviewState.Loaded
                ?: return@update current
            retryIndexes = BestVersionRetryScopePolicy.fullscreenPageIndexes(currentLoaded.pageImages)
            retryKey = currentLoaded.key
            if (retryIndexes.isEmpty()) return@update current
            current.copy(
                fullscreenPreview = currentLoaded.copy(
                    pageImages = currentLoaded.pageImages.mutate { images ->
                        retryIndexes.forEach { index -> images[index] = PreviewPageImageState.Loading }
                    },
                ),
            )
        }
        if (retryIndexes.isEmpty()) return
        val activeRetryKey = retryKey ?: return
        state.value.compareCandidates.find { it.source == activeRetryKey.source && it.url == activeRetryKey.url }
            ?.let { manga -> SourceRuntimeFailureRegistry.clear(manga.source) }
        retryIndexes.forEach { index -> resolveFullscreenPageImage(index, forceRetry = true) }
    }

    // Shared by requestFullscreenPageImage and
    // retryFullscreenPageImage. Bumps [State.fullscreenPageGenerations] for [pageIndex] before
    // launching so a stale in-flight resolution can never overwrite a newer retry's result -- the
    // async block re-checks its own captured generation is still current before writing (the exact
    // capture-before-async-op / compare-and-set-on-write shape SourceRuntimeFailureRegistry
    // .clearIfUnchanged uses for the R2 concurrent-bypass race fix, reused here at the per-page
    // level instead of the per-source registry level).
    //
    // Deliberately never mutates the shared Page objects held in State.fullscreenPreview.pages
    // (Page.imageUrl is a mutable var, but writing through it here would mean this "immutable"
    // State secretly carries mutable shared references) -- every resolved image URL lives only in
    // pageImages, keyed by page index, never written back onto the Page instance itself.
    private fun resolveFullscreenPageImage(pageIndex: Int, forceRetry: Boolean) {
        val loaded = state.value.fullscreenPreview as? FullscreenPreviewState.Loaded ?: return
        val page = loaded.pages.getOrNull(pageIndex) ?: return
        val key = loaded.key
        val manga = state.value.compareCandidates.find { it.source == key.source && it.url == key.url } ?: return
        val source = sourceManager.get(manga.source) as? HttpSource ?: return
        // KMK C2 (E4.1): needed only for a forced non-EH retry's page-list refetch below.
        val chapter = (state.value.candidateChapters[key] as? CandidateChapterState.Available)?.chapter

        // KMK: reuses BestVersionPreviewRetryPolicy's existing generation-bump/isCurrent contract
        // (previously only consulted by the Compose layer's own local retry map) as the screen
        // model's own stale-result guard, instead of a second hand-rolled counter.
        val nextGeneration = BestVersionPreviewRetryPolicy.requestRetry(state.value.fullscreenPageGenerations, pageIndex)[pageIndex]!!
        mutableState.update { current ->
            val currentLoaded = current.fullscreenPreview as? FullscreenPreviewState.Loaded ?: return@update current
            if (currentLoaded.key != key) return@update current
            current.copy(
                fullscreenPreview = currentLoaded.copy(
                    pageImages = currentLoaded.pageImages.put(pageIndex, PreviewPageImageState.Loading),
                ),
                fullscreenPageGenerations = BestVersionPreviewRetryPolicy
                    .requestRetry(current.fullscreenPageGenerations, pageIndex)
                    .toPersistentMap(),
            )
        }

        screenModelScope.launch(coroutineDispatcher) {
            // A forced retry on a
            // non-EH source previously fell straight through to the "already provided" branch below
            // and reused the exact same (possibly expired) direct URL forever -- only EH sources ever
            // got a genuinely fresh URL, via getImageUrl(). But HttpSource.getImageUrl's own contract
            // is "only called if Page.imageUrl is null" (see its KDoc); calling it against an
            // already-populated URL is undefined for the many sources that never override it because
            // their page-list response already is the final image URL. Re-fetching the chapter's page
            // list -- something every source already supports -- is the source-agnostic way to obtain
            // a genuinely fresh candidate URL for THIS retry without violating that contract: the
            // resulting page may carry a new URL (if the source regenerates one per fetch) or the
            // same one (if it's stable), and either way this never substitutes another candidate's or
            // another source's page.
            val result = withTimeoutOrNull(FULLSCREEN_PAGE_IMAGE_TIMEOUT_MS) {
                val retryPage = if (forceRetry && !source.isEhBasedSource() && chapter != null) {
                    SourceRuntime.run(source, SourceRuntimeOperation.PageList, coroutineDispatcher) {
                        getPageList(chapter)
                    }.getOrNull()?.getOrNull(pageIndex) ?: page
                } else {
                    page
                }
                // KMK: mirrors HttpPageLoader.internalLoadPage's own "skip resolution if the source
                // already provided imageUrl in the page-list response" check -- many sources never
                // implement getImageUrl() at all because they don't need a second call, and calling it
                // anyway can throw. A forced EH-source retry is the one documented exception
                // (HttpPageLoader.retryPage nulls the cached URL first for EH sources specifically,
                // since theirs can expire/rotate) -- mirrored here via isEhBasedSource() instead of
                // mutating page.imageUrl. For a forced non-EH retry, [retryPage] above already carries
                // whatever URL the fresh page-list fetch just returned, so this check naturally uses
                // that fresh value instead of falling back to getImageUrl (which would violate its own
                // null-only contract).
                val alreadyProvided = retryPage.imageUrl
                val skipResolve = !alreadyProvided.isNullOrEmpty() && !(forceRetry && source.isEhBasedSource())
                val resolution = if (skipResolve) {
                    Result.success(alreadyProvided)
                } else {
                    SourceRuntime.run(source, SourceRuntimeOperation.ImageUrl, coroutineDispatcher) {
                        (this as HttpSource).getImageUrl(retryPage)
                    }
                }
                resolution.fold(
                    onSuccess = { imageUrl ->
                        val outcome = BestVersionImageOutcomePolicy.classifyResolvedUrl(imageUrl)
                        if (outcome == BestVersionImageOutcome.Usable) {
                            PreviewPageImageState.Resolved(
                                SampledPage(
                                    pageIndex,
                                    eu.kanade.domain.manga.model.PagePreview(pageIndex, imageUrl, manga.source),
                                ),
                            )
                        } else {
                            PreviewPageImageState.Failed(BestVersionImageOutcomePolicy.toErrorReason(outcome))
                        }
                    },
                    onFailure = { throwable ->
                        PreviewPageImageState.Failed(
                            BestVersionErrorReason.Recommendation(RecommendationErrorClassifier.classify(throwable)),
                        )
                    },
                )
            } ?: PreviewPageImageState.Failed(
                BestVersionErrorReason.Recommendation(RecommendationErrorKind.Timeout),
            )

            if (!isActive || disposed) return@launch
            mutableState.update { current ->
                val currentLoaded = current.fullscreenPreview as? FullscreenPreviewState.Loaded ?: return@update current
                if (currentLoaded.key != key) return@update current
                if (!BestVersionPreviewRetryPolicy.isCurrent(current.fullscreenPageGenerations, pageIndex, nextGeneration)) {
                    return@update current
                }
                current.copy(
                    fullscreenPreview = currentLoaded.copy(
                        pageImages = currentLoaded.pageImages.put(pageIndex, result),
                    ),
                )
            }
        }
    }

    // KMK v0.8.18: iterates the full comparison set (origin + selected real candidates), not just
    // real candidates -- origin must reach preview too. A candidate whose chapter is already
    // CandidateChapterState.Unavailable is never sent into page-list fetching at all: it is marked
    // CandidatePreviewState.Skipped immediately, so it can never show up as a null/`Loading` row in
    // ComparePreviewContent (that was the exact bug -- an unavailable-chapter candidate simply had no
    // entry in candidatePreviews, and the UI's `CandidatePreviewState.Loading, null -> spinner` branch
    // rendered it as an indefinite spinner instead of a terminal unavailable state). If every
    // candidate is unavailable (zero previewable), preview is not started at all -- the screen still
    // moves straight to ComparePreview so the all-Skipped state can render its own clear message,
    // without ever touching the network.
    fun startPreview() {
        previewJob?.cancel()
        previewRunGeneration++
        val runGeneration = previewRunGeneration
        val compare = state.value.compareCandidates
        val chapterMap = state.value.candidateChapters
        val sampleSize = state.value.sampleSize
        val avoidFirstPages = state.value.avoidFirstPages

        val (previewable, unavailable) = BestVersionPreviewFetchPolicy.partition(compare, chapterMap)
        if (compare.isEmpty()) return

        val skippedPreviews = unavailable.associate { manga ->
            MangaIdentityKey(manga.source, manga.url) to (CandidatePreviewState.Skipped as CandidatePreviewState)
        }

        if (previewable.isEmpty()) {
            // KMK v0.8.18: nothing to fetch -- go straight to ComparePreview with every candidate
            // already marked Skipped, instead of starting a network round-trip for zero candidates.
            mutableState.update {
                it.copy(step = BestVersionStep.ComparePreview, candidatePreviews = skippedPreviews.toPersistentMap())
            }
            return
        }

        mutableState.update {
            val previews = (
                previewable.associate { manga ->
                    MangaIdentityKey(manga.source, manga.url) to (CandidatePreviewState.Loading as CandidatePreviewState)
                } + skippedPreviews
                ).toPersistentMap()
            val generations = previewable.associate { manga ->
                MangaIdentityKey(manga.source, manga.url) to 0
            }.toPersistentMap()
            it.copy(
                step = BestVersionStep.LoadingPreview,
                candidatePreviews = previews,
                candidatePreviewGenerations = generations,
                previewRunGeneration = runGeneration,
            )
        }

        val previewGenerationSnapshot = state.value.candidatePreviewGenerations
        previewJob = screenModelScope.launch(coroutineDispatcher) {
            previewable.map { manga ->
                val key = MangaIdentityKey(manga.source, manga.url)
                val generation = previewGenerationSnapshot[key] ?: 0
                async {
                    val result = previewLoadCoordinator.runBounded {
                        BestVersionPreviewTerminalStatePolicy.resolve(
                            previewOneCandidate(manga, chapterMap, sampleSize, avoidFirstPages),
                        )
                    }
                    if (isActive && !disposed) {
                        mutableState.update { current ->
                            if (
                                current.previewRunGeneration != runGeneration ||
                                current.candidatePreviewGenerations[key] != generation
                            ) {
                                return@update current
                            }
                            current.copy(candidatePreviews = current.candidatePreviews.mutate { it[key] = result })
                        }
                    }
                }
                // KMK v0.8.17-fix1: even though each result already lands in `candidatePreviews`
                // independently as it finishes (updated inside the async block above, not after
                // `awaitAll()`), `awaitAll()` itself previously had no bound -- one candidate that
                // hung on page-list/image-url resolution (no network timeout, no cancellation) meant
                // `step` never flipped to ComparePreview, leaving the *whole screen* stuck showing a
                // spinner even for candidates that had already finished. `previewOneCandidate` now
                // wraps its own work in a per-candidate timeout, so `awaitAll()` is bounded by that
                // timeout regardless of how many candidates are running concurrently.
            }.awaitAll()
            if (isActive && !disposed) {
                mutableState.update { current ->
                    if (current.previewRunGeneration != runGeneration) current else current.copy(step = BestVersionStep.ComparePreview)
                }
            }
        }
    }

    // A candidate Retry affordance is rendered on each failed row, but the action retries the
    // complete current retryable candidate set. Loaded and Skipped rows remain untouched.
    @Suppress("UNUSED_PARAMETER")
    fun retryCandidate(key: MangaIdentityKey) {
        var retryKeys = emptyList<MangaIdentityKey>()
        var snapshot: State? = null
        mutableState.update { current ->
            retryKeys = BestVersionRetryScopePolicy.candidateKeys(current.candidatePreviews, current.candidateChapters)
            snapshot = current
            if (retryKeys.isEmpty()) return@update current
            current.copy(
                candidatePreviews = current.candidatePreviews.mutate { previews ->
                    retryKeys.forEach { retryKey -> previews[retryKey] = CandidatePreviewState.Loading }
                },
                candidatePreviewGenerations = current.candidatePreviewGenerations.mutate { generations ->
                    retryKeys.forEach { retryKey -> generations[retryKey] = (generations[retryKey] ?: 0) + 1 }
                },
            )
        }
        if (retryKeys.isEmpty()) return
        val currentSnapshot = snapshot ?: return
        val sampleSize = currentSnapshot.sampleSize
        val avoidFirstPages = currentSnapshot.avoidFirstPages
        retryKeys.forEach { retryKey ->
            val manga = currentSnapshot.compareCandidates.find { MangaIdentityKey(it.source, it.url) == retryKey } ?: return@forEach
            val generation = state.value.candidatePreviewGenerations[retryKey] ?: return@forEach
            screenModelScope.launch(coroutineDispatcher) {
                val result = previewLoadCoordinator.runBounded {
                    BestVersionPreviewTerminalStatePolicy.resolve(
                        previewOneCandidate(
                            manga,
                            currentSnapshot.candidateChapters,
                            sampleSize,
                            avoidFirstPages,
                            bypassSuppression = true,
                        ),
                    )
                }
                if (isActive && !disposed) {
                    mutableState.update { current ->
                        if (current.candidatePreviewGenerations[retryKey] != generation) return@update current
                        current.copy(candidatePreviews = current.candidatePreviews.mutate { it[retryKey] = result })
                    }
                }
            }
        }
    }

    // KMK v0.8.17-fix1: shared by startPreview() and retryCandidate() -- returns null only when this
    // candidate has no available chapter or resolvable source at all (a state that should never occur
    // for an already-previewable candidate, kept only as a defensive no-op rather than a crash).
    private suspend fun previewOneCandidate(
        manga: Manga,
        chapterMap: PersistentMap<MangaIdentityKey, CandidateChapterState>,
        sampleSize: Int,
        avoidFirstPages: Boolean,
        bypassSuppression: Boolean = false,
    ): CandidatePreviewState? {
        val key = MangaIdentityKey(manga.source, manga.url)
        val candidateChapter = (chapterMap[key] as? CandidateChapterState.Available)?.chapter ?: return null
        val source = sourceManager.get(manga.source) as? HttpSource ?: return null
        // KMK v0.8.17-fix1: bounded per-candidate timeout -- a slow/hanging source can no longer keep
        // this candidate's row stuck in Loading indefinitely or block the whole screen from reaching
        // ComparePreview (see startPreview()'s doc comment on the awaitAll() gating this replaces the
        // risk of). Times out to the same RecommendationErrorKind.Timeout classification other KMK
        // recommendation flows already use for a slow network operation.
        return withTimeoutOrNull(PREVIEW_CANDIDATE_TIMEOUT_MS) {
            // KMK v0.8.10-fix4: routed through SourceRuntime instead of a local
            // catch(Exception)/catch(Error) pair -- one shared boundary classifies both
            // and records a recoverable extension LinkageError in
            // SourceRuntimeFailureRegistry; still always rethrows CancellationException
            // and any genuinely fatal Error.
            SourceRuntime.run(
                source,
                SourceRuntimeOperation.PageList,
                coroutineDispatcher,
                bypassSuppression = bypassSuppression,
            ) {
                getPageList(candidateChapter)
            }.fold(
                onSuccess = { pages ->
                    val indexes = BestVersionPageSampler.sample(pages.size, sampleSize, avoidFirstPages)
                    var firstImageFailure: BestVersionImageOutcome? = null
                    val failedPageIndexes = mutableSetOf<Int>()
                    val sampledPages = indexes.mapNotNull { idx ->
                        val page = pages.getOrNull(idx) ?: run {
                            failedPageIndexes += idx
                            return@mapNotNull null
                        }
                        val fallbackImageUrl = if (
                            BestVersionImageOutcomePolicy.classifyResolvedUrl(page.imageUrl) == BestVersionImageOutcome.Usable
                        ) {
                            null
                        } else {
                            SourceRuntime.run(
                                source,
                                SourceRuntimeOperation.ImageUrl,
                                coroutineDispatcher,
                                bypassSuppression = bypassSuppression,
                            ) {
                                (this as HttpSource).getImageUrl(page)
                            }.getOrNull()
                        }
                        val imageUrl = BestVersionImageOutcomePolicy.selectUsableUrl(page.imageUrl, fallbackImageUrl)
                            ?: run {
                                firstImageFailure = firstImageFailure ?: BestVersionImageOutcomePolicy
                                    .classifyResolvedUrl(fallbackImageUrl ?: page.imageUrl)
                                failedPageIndexes += idx
                                return@mapNotNull null
                            }
                        val imageOutcome = BestVersionImageOutcomePolicy.classifyResolvedUrl(imageUrl)
                        if (imageOutcome != BestVersionImageOutcome.Usable) {
                            firstImageFailure = firstImageFailure ?: imageOutcome
                            failedPageIndexes += idx
                            return@mapNotNull null
                        }
                        // KMK v0.8.16-fix1: source-aware display model -- see SampledPage's doc
                        // comment. manga.source (not source.id) matches PagePreviewFetcher
                        // .Factory's sourceManager.get(data.source) lookup contract.
                        SampledPage(idx, eu.kanade.domain.manga.model.PagePreview(idx, imageUrl, manga.source))
                    }
                    // KMK v0.8.16-fix1: a candidate whose pages could not resolve into a single
                    // usable sampled page must not report a misleading "loaded" success row
                    // with an empty thumbnail strip -- show the same PreviewError state a real
                    // failure would (see BestVersionPreviewOutcomePolicy's doc comment).
                    if (BestVersionPreviewOutcomePolicy.hasUsablePreview(sampledPages.size)) {
                        CandidatePreviewState.Loaded(sampledPages, failedPageIndexes)
                    } else {
                        CandidatePreviewState.PreviewError(
                            BestVersionImageOutcomePolicy.toErrorReason(
                                firstImageFailure ?: BestVersionImageOutcome.SourceAbsent,
                            ),
                        )
                    }
                },
                onFailure = { throwable ->
                    // KMK v0.8.20-fix5: typed classification, never raw exception text.
                    val errorKind = RecommendationErrorClassifier.classify(throwable)
                    CandidatePreviewState.PreviewError(
                        BestVersionErrorReason.Recommendation(errorKind),
                    )
                },
            )
        } ?: CandidatePreviewState.PreviewError(
            BestVersionErrorReason.Recommendation(RecommendationErrorKind.Timeout),
        )
    }

    companion object {
        // A source extension must not keep the comparison route loading indefinitely while
        // paginating a chapter list. The candidate remains retryable and other candidates can
        // still reach the selection step.
        private const val CHAPTER_LIST_TIMEOUT_MS = 20_000L
        private const val FULLSCREEN_PAGE_LIST_TIMEOUT_MS = 20_000L
        private const val FULLSCREEN_PAGE_IMAGE_TIMEOUT_MS = 20_000L
        // KMK v0.8.17-fix1: bounded per-candidate preview timeout (page-list fetch + per-page image-
        // URL resolution). 25s balances slow-but-real sources against not leaving the screen stuck on
        // a single hung candidate; matches the ballpark of other KMK source-operation timeouts.
        private const val PREVIEW_CANDIDATE_TIMEOUT_MS = 25_000L
    }

    // KMK v0.8.16: candidate rows previously only showed title, making it unclear which extension
    // each row/preview actually belongs to during comparison. Resolved from the model since
    // sourceManager is already injected here (avoids a second injection in the composable).
    // KMK --> v0.8.19: evaluation mode source-name obfuscation. Not a @Composable context, so it
    // reads the preference directly instead of via rememberEvaluationModeEnabled().
    fun sourceName(sourceId: Long): String =
        BestVersionSourceLabelPolicy.resolve(
            evaluationModeEnabled = sourcePreferences.evaluationMode().get(),
            sourceId = sourceId,
            rawName = { sourceManager.getOrStub(sourceId).name },
        )
    // KMK <--

    // KMK v0.8.18: routes to keepCurrentVersion() when the selected key is the origin/current manga
    // -- selecting origin as "best" is a safe no-op finalize, never a self-migration. Only a real,
    // non-origin candidate ever sets selectedBestKey and opens the migrate/copy confirmation dialog.
    fun selectBestVersion(key: MangaIdentityKey) {
        if (key == state.value.originKey) {
            keepCurrentVersion()
            return
        }
        val origin = originManga ?: return
        // The search gateway resolves candidates to persisted manga rows before selection.
        val target = state.value.selectedCandidates.find { it.source == key.source && it.url == key.url } ?: return
        val flags = (migrationPresetFlags ?: sourcePreferences.migrationFlags.get()).toPersistentSet()
        val selectionStep = state.value.step
        migrationSelectionJob?.cancel()
        mutableState.update { it.copy(selectedBestKey = null, migrationConfirmation = null) }
        migrationSelectionJob = screenModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val groups = try {
                GroupTrackingMembershipCoordinator.withMembershipLock { readPairGroups(origin, target) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update {
                    it.copy(step = BestVersionStep.Error(BestVersionErrorReason.Recommendation(RecommendationErrorClassifier.classify(e))))
                }
                return@launch
            }
            val confirmation = BestVersionMigrationConfirmation(
                target = target,
                originDateAdded = origin.dateAdded,
                flags = flags,
                originHasNotes = origin.notes.isNotBlank(),
                originHasCustomCover = MigrationFlag.CUSTOM_COVER in flags && hasCustomCover(origin),
                groups = groups,
            )
            mutableState.update { current ->
                if (current.step != selectionStep || current.selectedCandidates.none(confirmation::matches)) {
                    current
                } else {
                    current.copy(selectedBestKey = key, migrationConfirmation = confirmation)
                }
            }
        }
    }

    // KMK v0.8.18: selecting the origin as best finalizes immediately -- there is nothing to migrate
    // or copy, so this never calls migrateMangaUseCase and never opens MigrationConfirmDialog. Done's
    // "Open" target resolves to the origin manga itself (already the correct id), and
    // `keptCurrentVersion` lets the Done screen show honest "kept current version" wording instead of
    // "migration complete".
    fun keepCurrentVersion() {
        migrationSelectionJob?.cancel()
        val origin = originManga ?: return
        mutableState.update {
            it.copy(
                step = BestVersionStep.Done,
                selectedBestKey = null,
                migrationConfirmation = null,
                migrationComplete = true,
                keptCurrentVersion = true,
                completedTargetMangaId = origin.id,
            )
        }
    }

    // KMK --> v0.7.9: dedicated dismiss — clears fake sentinel, preserves all preview state
    fun dismissMigrationDialog() {
        migrationSelectionJob?.cancel()
        mutableState.update { it.copy(selectedBestKey = null, migrationConfirmation = null, isMigrating = false) }
    }
    // KMK <--

    internal fun dismissStaleMigrationConfirmation(expected: BestVersionMigrationConfirmation?) {
        val current = state.value
        if (!current.isMigrating && current.selectedBestKey != null &&
            current.migrationConfirmation === expected && current.activeMigrationConfirmation == null
        ) {
            dismissMigrationDialog()
        }
    }

    fun confirmMigration(
        replace: Boolean,
        confirmation: BestVersionMigrationConfirmation? = state.value.migrationConfirmation,
    ) {
        if (state.value.isMigrating || migrationJob?.isActive == true) return
        // KMK --> v0.7.9: defensive guard — clear selected key if origin or target cannot be resolved
        val origin = originManga ?: run {
            mutableState.update {
                it.copy(
                    step = BestVersionStep.Error(BestVersionErrorReason.OriginMissing),
                    selectedBestKey = null,
                    migrationConfirmation = null,
                )
            }
            return
        }
        val current = state.value
        if (confirmation !== current.migrationConfirmation) return
        if (confirmation == null || confirmation !== current.activeMigrationConfirmation) {
            dismissStaleMigrationConfirmation(confirmation)
            return
        }
        // KMK <--

        val validateTarget = isCurrentMigrationTarget
        val groups = confirmation.groups ?: return
        val flags = confirmation.flagsFor(replace)
        val operation = migrationOperations.start(originMangaId, replace) { publish ->
            performMigration(origin, confirmation.target, replace, flags, groups, validateTarget, publish)
        }
        observeMigration(operation)
    }

    private fun observeMigration(operation: BestVersionMigrationOperations.Operation) {
        if (observedMigration === operation) return
        observedMigration = operation
        migrationJob = operation.job
        showMigrationResult(operation.result.value)
        migrationObserver?.cancel()
        migrationObserver = screenModelScope.launch {
            operation.result.collect(::showMigrationResult)
        }
    }

    private fun showMigrationResult(result: BestVersionMigrationResult) {
        mutableState.update { current ->
            when (result) {
                is BestVersionMigrationResult.Running -> current.copy(
                    step = BestVersionStep.PreparingMigration,
                    isMigrating = true,
                    copiedVersion = !result.replace,
                )
                is BestVersionMigrationResult.Success -> current.copy(
                    step = BestVersionStep.Done,
                    selectedBestKey = null,
                    migrationConfirmation = null,
                    isMigrating = false,
                    migrationComplete = true,
                    completedTargetMangaId = result.targetId,
                    copiedVersion = !result.replace,
                )
                is BestVersionMigrationResult.Failure -> current.copy(
                    step = BestVersionStep.Error(result.reason),
                    selectedBestKey = null,
                    migrationConfirmation = null,
                    isMigrating = false,
                    migrationFailure = result,
                )
            }
        }
    }

    fun acknowledgeMigration() {
        observedMigration?.let { migrationOperations.acknowledge(originMangaId, it) }
    }

    private suspend fun performMigration(
        origin: Manga,
        target: Manga,
        replace: Boolean,
        flags: Set<MigrationFlag>,
        groups: BestVersionGroupSnapshot,
        validateTarget: suspend (Manga) -> Boolean,
        publish: (BestVersionMigrationResult) -> Unit,
    ) {
        var linkSaved = false
        var writesMayHaveStarted = false
        var completed = false
        try {
            suspend fun currentPair(): Boolean =
                origin.id == originMangaId && origin.id != target.id &&
                    getMangaInteractor.isCurrentRecord(origin) && validateTarget(target)

            if (!currentPair()) {
                publish(BestVersionMigrationResult.Failure(BestVersionErrorReason.SourceUnavailable))
                return
            }
            val groupError = ensureConfirmedPairGroup(origin, target, groups, ::currentPair) { writesMayHaveStarted = true }
            if (groupError != null) {
                publish(BestVersionMigrationResult.Failure(groupError))
                return
            }
            linkSaved = true
            if (!currentPair()) {
                publish(BestVersionMigrationResult.Failure(BestVersionErrorReason.SourceUnavailable, linkSaved = true))
                return
            }
            confirmedGroupTasteRatingActions.propagateToConfirmedMember(origin, target)
            if (!currentPair()) {
                publish(BestVersionMigrationResult.Failure(BestVersionErrorReason.SourceUnavailable, linkSaved = true))
                return
            }
            when (val outcome = migrateMangaUseCase(origin, target, replace, presetFlags = flags)) {
                is MigrationOutcome.Success -> {
                    val sharedId = exh.util.NonUndoableEvent.newId()
                    val timestamp = System.currentTimeMillis()
                    exh.util.NonUndoableEventJournal.record(
                        exh.util.NonUndoableEvent(sharedId, timestamp, exh.util.NonUndoableEventType.MIGRATION_COMPLETED),
                    )
                    exh.util.MigrationReceiptJournal.record(
                        exh.util.MigrationReceipt(
                            id = sharedId,
                            timestamp = timestamp,
                            originMangaId = origin.id,
                            originSourceId = origin.source,
                            targetMangaId = target.id,
                            targetSourceId = target.source,
                            replace = replace,
                        ),
                    )
                    completed = true
                    publish(BestVersionMigrationResult.Success(target.id, replace))
                    try {
                        confirmedGroupTasteRatingActions.propagateToConfirmedMember(origin, target)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // The confirmed operation has already completed.
                    }
                    saveQualitySignal(origin, target)
                }
                is MigrationOutcome.PartialFailure -> publish(
                    BestVersionMigrationResult.Failure(
                        BestVersionErrorReason.Recommendation(RecommendationErrorClassifier.classify(outcome.cause)),
                        linkSaved = true,
                        mayHavePartialChanges = true,
                    ),
                )
                is MigrationOutcome.NotStarted -> publish(
                    BestVersionMigrationResult.Failure(
                        BestVersionErrorReason.Recommendation(
                            outcome.cause?.let(RecommendationErrorClassifier::classify) ?: RecommendationErrorKind.Internal,
                        ),
                        linkSaved = true,
                    ),
                )
            }
        } catch (e: CancellationException) {
            if (!completed) publish(BestVersionMigrationResult.Failure(BestVersionErrorReason.Interrupted, linkSaved, writesMayHaveStarted))
            throw e
        } catch (e: Exception) {
            if (!completed) {
                publish(
                    BestVersionMigrationResult.Failure(
                        BestVersionErrorReason.Recommendation(RecommendationErrorClassifier.classify(e)),
                        linkSaved,
                        writesMayHaveStarted,
                    ),
                )
            }
        }
    }

    /** The dialog and commit each take this snapshot under the membership lock. */
    private suspend fun readPairGroups(origin: Manga, target: Manga): BestVersionGroupSnapshot {
        val originLink = getCrossSourceMangaLinks.awaitBySourceUrl(origin.source, origin.url)
        val targetLink = getCrossSourceMangaLinks.awaitBySourceUrl(target.source, target.url)
        val ids = listOfNotNull(originLink?.groupId, targetLink?.groupId).distinct()
        return BestVersionGroupSnapshot(
            origin = originLink,
            target = targetLink,
            members = ids.associateWith { getCrossSourceMangaLinks.awaitByGroupId(it).toSet() },
            primaries = if (ids.size == 2) ids.associateWith { getCrossSourceGroupPrimary.awaitByGroupId(it) } else emptyMap(),
        )
    }

    private suspend fun ensureConfirmedPairGroup(
        origin: Manga,
        target: Manga,
        groups: BestVersionGroupSnapshot,
        currentPair: suspend () -> Boolean,
        onWrite: () -> Unit,
    ): BestVersionErrorReason? {
        var staleManga = false
        val selection = CrossExtensionGroupSelection(
            getCrossSourceMangaLinks,
            identityController,
            save = { restoreCrossSourceGroupState.await(it, emptyList(), emptyList(), emptyList()) },
            transaction = groupTransaction,
            isCurrentSelection = {
                staleManga = !currentPair()
                !staleManga
            },
        )
        var stale = false
        val result = selection.applyConfirmedGrouping(
            origin = origin,
            targets = listOf(target),
            preferences = sourcePreferences,
            repo = groupRepository(),
            inTransaction = { write ->
                // The selection holds the non-reentrant membership lock here, before either write.
                stale = readPairGroups(origin, target) != groups
                if (stale) {
                    false
                } else {
                    onWrite()
                    groupTransaction(write)
                }
            },
            recordConfirmations = recordGroupConfirmations,
            onSaved = { _, _ -> },
        )
        if (staleManga) return BestVersionErrorReason.SourceUnavailable
        if (stale) return BestVersionErrorReason.GroupReviewRequired
        return when (result) {
            MatchGroupWrite.SAVED, MatchGroupWrite.ALREADY_JOINED -> null
            MatchGroupWrite.REJECTED -> BestVersionErrorReason.GroupConflict
            MatchGroupWrite.FAILED -> BestVersionErrorReason.Recommendation(RecommendationErrorKind.Internal)
            MatchGroupWrite.MERGE_REQUIRED, MatchGroupWrite.REVIEW_REQUIRED, MatchGroupWrite.KEPT_APART,
            MatchGroupWrite.STALE,
            -> BestVersionErrorReason.GroupReviewRequired
        }
    }

    private suspend fun saveQualitySignal(origin: Manga, target: Manga) {
        val source = sourceManager.get(target.source)
        val signal = MangaSourceQualitySignal(
            id = 0,
            originSourceId = origin.source,
            originUrl = origin.url,
            originTitle = origin.title,
            selectedSourceId = target.source,
            selectedUrl = target.url,
            selectedTitle = target.title,
            selectedSourceName = source?.name ?: "",
            comparedCandidatesJson = "[]",
            chapterNumber = state.value.selectedChapterNumber,
            chapterName = "",
            sampleSize = state.value.sampleSize,
            sampledPagesJson = "[]",
            selectedAt = System.currentTimeMillis(),
            qualitySignalVersion = 1,
        )
        try {
            upsertQualitySignal.insert(signal)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        }
    }

    private fun resolveSettings(): SameMangaMatchSettings {
        val preselectionMode = SameMangaPreselectionMode.resolve(
            sourcePreferences.sameMangaMatchPreselectionMode().get(),
            sourcePreferences.sameMangaMatchPreselectResults().get(),
        )
        return SameMangaMatchSettings(
            resultsPerSource = SameMangaMatchSettings.clampResultCap(
                sourcePreferences.sameMangaMatchResultsPerSource().get(),
            ),
            preselectResults = preselectionMode != SameMangaPreselectionMode.NONE,
            previewSampleSize = SameMangaMatchSettings.clampSampleSize(
                sourcePreferences.bestVersionPreviewSampleSize().get(),
            ),
            avoidFirstPages = sourcePreferences.bestVersionAvoidFirstPages().get(),
            preselectionMode = preselectionMode,
        )
    }
}
// KMK <--
