package exh.recs.matching

// KMK -->
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.model.LocalTrackingActionPolicy
import eu.kanade.presentation.util.ioCoroutineScope
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.manga.track.LocalTrackingHistoryProgressPolicy
import eu.kanade.tachiyomi.ui.manga.track.NewLocalTrackerLinks
import eu.kanade.tachiyomi.util.system.toast
import exh.recs.links.LocalTrackerAutoQueue
import exh.util.DispatcherHandle
import exh.util.ownedFixedThreadPoolDispatcherHandle
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.toMangaUpdate
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.InsertMangaTasteIfAbsent
import tachiyomi.domain.taste.interactor.SetMangaTasteBatch
import tachiyomi.domain.taste.interactor.UpsertCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.repository.TasteRepository
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import java.util.UUID

enum class MatchGroupFeedback { MERGE_REQUIRED, REVIEW_REQUIRED, KEPT_APART, REJECTED, STALE, PARTIAL, SETUP_INCOMPLETE }

data class MangaIdentityKey(val source: Long, val url: String)

internal object CrossExtensionMatchRatingTargetPolicy {
    /** Other-version rating may only write selected candidates that are currently unrated. */
    fun unratedOnly(
        selected: Set<MangaIdentityKey>,
        rated: Set<MangaIdentityKey>,
    ): Set<MangaIdentityKey> = selected - rated
}

sealed interface CrossExtensionMatchMode {
    // KMK v0.8.21-fix3: R1 correction -- Not Interested is Rating(MangaRating.NOT_INTERESTED),
    // no longer a separate MarkSeen mode writing only the legacy seen-key preference.
    data class Rating(val rating: MangaRating) : CrossExtensionMatchMode
    data object Group : CrossExtensionMatchMode
    data class LocalTracking(val status: LocalTrackedWorkStatus) : CrossExtensionMatchMode
    // KMK --> v0.7.0: Phase 3 – add to library
    data object Favorite : CrossExtensionMatchMode
    // KMK <--
}

sealed interface MatchItemResult {
    data object Loading : MatchItemResult
    data class Error(val throwable: Throwable) : MatchItemResult
    data class Success(
        val result: List<Manga>,
        val evidence: Map<MangaIdentityKey, SameMangaIdentityAssessment> = emptyMap(),
    ) : MatchItemResult
}

class CrossExtensionMatchScreenModel(
    val originMangaId: Long,
    val mode: CrossExtensionMatchMode,
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val dispatcherHandle: DispatcherHandle = ownedFixedThreadPoolDispatcherHandle(),
    private val getMangaInteractor: GetManga = Injekt.get(),
    // Retain the named argument for existing matcher callers. Shared ratings must use insert-if-absent.
    @Suppress("UNUSED_PARAMETER") setMangaTasteBatch: SetMangaTasteBatch? = null,
    private val getMangaTaste: GetMangaTaste = Injekt.get(),
    // KMK --> v0.7.0: Phase 3 – Favorite other versions
    private val updateManga: UpdateManga = Injekt.get(),
    private val getCategories: GetCategories = Injekt.get(),
    private val setMangaCategories: SetMangaCategories = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    // KMK <--
    // KMK --> v0.7.0: Phase 4 – persistent cross-source link groups
    private val upsertCrossSourceMangaLinks: UpsertCrossSourceMangaLinks = Injekt.get(),
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val getCrossSourceIdentityDecisions: GetCrossSourceIdentityDecisions = Injekt.get(),
    private val identityController: CrossSourceIdentityDecisionController = CrossSourceIdentityDecisionController(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val confirmedGroupLocalTrackingPropagator: ConfirmedGroupLocalTrackingPropagator =
        ConfirmedGroupLocalTrackingPropagator(localTrackerRepository),
    private val confirmedGroupTasteRatingActions: ConfirmedGroupTasteRatingActions =
        ConfirmedGroupTasteRatingManager(),
    private val getHistory: GetHistory = Injekt.get(),
    private val getChapter: GetChapter = Injekt.get(),
    private val hasReadChapters: suspend (Long) -> Boolean = { id ->
        Injekt.get<tachiyomi.domain.chapter.interactor.GetChaptersByMangaId>().await(id).any { it.read }
    },
    private val shareMatcherGroup: suspend (
        String,
        List<Pair<Long, String>>,
        Set<CrossSourceRecordKey>,
        Set<CrossSourceRecordKey>,
    ) -> ConfirmedGroupJoinSynchronizer.JoinOutcome = { groupId, receivers, members, leftOut ->
        ConfirmedGroupJoinSynchronizer().shareConfirmedSelection(groupId, receivers, members, leftOut)
    },
    private val groupRepository: () -> TasteRepository = { Injekt.get() },
    private val inGroupTransaction: suspend (suspend () -> Boolean) -> Boolean = { write ->
        Injekt.get<DatabaseHandler>().await(inTransaction = true) { write() }
    },
    private val recordGroupConfirmations: (List<CrossSourceIdentityDecision>, String) -> Unit = { decisions, id ->
        if (decisions.isNotEmpty()) GroupJoinConfirmations().recordWritten(decisions, id)
    },
    // KMK v0.9.0: one message saying what Track it on other sources did
    private val notify: (AutomaticTrackSummary) -> Unit = { summary ->
        val app = Injekt.get<android.app.Application>()
        app.toast(
            AutomaticTrackSummaryText.format(app, summary),
            if (summary.needsReview) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT,
        )
    },
    // KMK <--
    private val showAutomaticSummary: Boolean = false,
    private val initialSearchHits: List<Long> = emptyList(),
    private val preserveTrackedStatus: Boolean = false,
    private val insertRating: Lazy<InsertMangaTasteIfAbsent> = lazy { Injekt.get() },
    private val enqueue: suspend (Long, String) -> Unit = { id, workId -> LocalTrackerAutoQueue.enqueue(id, workId) },
    private val enqueueGroupJoin: suspend (Long, String, CrossSourceMangaLink) -> Unit = { id, workId, link ->
        LocalTrackerAutoQueue.enqueue(id, workId, manualGroupJoin = link)
    },
) : StateScreenModel<CrossExtensionMatchScreenModel.State>(State()) {

    private data class PendingSharing(
        val groupId: String,
        val receivers: List<Pair<Long, String>>,
        val members: Set<CrossSourceRecordKey>,
        val suggestedGroupLabel: String? = null,
        val suggestedGroupId: String? = null,
        val leftOut: Set<CrossSourceRecordKey> = emptySet(),
        val trackingOrigin: Manga? = null,
        val trackerJoin: GroupTrackerOrigin? = null,
        val needsSharing: Boolean = true,
        val newLinks: NewLocalTrackerLinks = NewLocalTrackerLinks(),
    )

    private data class GroupTrackerOrigin(val mangaId: Long, val link: CrossSourceMangaLink)

    private var pendingSharing: PendingSharing? = null

    private fun newGroupWriter(origin: Manga, targets: List<Manga>) = CrossExtensionGroupSelection(
        getCrossSourceMangaLinks,
        identityController,
        save = { links -> upsertCrossSourceMangaLinks.await(links) },
        transaction = inGroupTransaction,
        isCurrentSelection = { currentRows(origin, targets) },
    )

    private val searcher = SameMangaCandidateSearcher(
        sourcePreferences,
        sourceManager,
        networkToLocalManga,
        dispatcherHandle.dispatcher,
        getCrossSourceIdentityDecisions,
    )
    private var searchJob: Job? = null
    private var originManga: Manga? = null
    private var disposed = false

    companion object {
        const val PER_SOURCE_RESULT_LIMIT = 2
    }

    // KMK -->
    private fun isOrigin(manga: Manga): Boolean {
        val origin = originManga ?: return false
        return manga.source == origin.source && manga.url == origin.url
    }
    // KMK <--

    init {
        screenModelScope.launch {
            val manga = getMangaInteractor.await(originMangaId) ?: return@launch
            originManga = manga
            mutableState.update { it.copy(searchQuery = manga.title, originLoaded = true) }
            if (mode is CrossExtensionMatchMode.LocalTracking) loadGroupRating(manga)
            // KMK v0.8.25: groups you already have for this title come first, so a version joins them instead of a new group
            launch { loadExistingGroups(manga) }
            // KMK --> v0.7.0: Phase 2 – multi-query alternate-title matching
            val hits = initialSearchHits.distinct().mapNotNull { getMangaInteractor.await(it) }.filterNot(::isOrigin)
            if (hits.isEmpty()) {
                search(CrossExtensionMatchQueryPlanner.buildQueries(manga))
            } else {
                val preselection = SameMangaPreselectionMode.resolve(
                    sourcePreferences.sameMangaMatchPreselectionMode().get(),
                    sourcePreferences.sameMangaMatchPreselectResults().get(),
                )
                hits.groupBy { it.source }.forEach { (id, matches) ->
                    sourceManager.get(id)?.let { source ->
                        updateItem(source, MatchItemResult.Success(matches), preselection)
                    }
                }
            }
            // KMK <--
        }
        screenModelScope.launch {
            sourcePreferences.sameMangaMatchPreselectionMode().changes()
                .drop(1)
                .map { storedMode ->
                    SameMangaPreselectionMode.resolve(
                        storedMode,
                        sourcePreferences.sameMangaMatchPreselectResults().get(),
                    )
                }
                .distinctUntilChanged()
                .collectLatest { preselectionMode ->
                    refreshSelectionForCurrentResults(preselectionMode)
                }
        }
    }

    @Composable
    fun getManga(initialManga: Manga): androidx.compose.runtime.State<Manga> {
        return produceState(initialValue = initialManga) {
            getMangaInteractor.subscribe(initialManga.url, initialManga.source)
                .filterNotNull()
                .collectLatest { manga -> value = manga }
        }
    }

    // KMK --> v0.7.0: Phase 2 – multi-query search; merges results by (source, url) before cap
    // KMK --> v0.7.8: cap is read from sameMangaMatchResultsPerSource preference
    private fun search(
        queries: List<String>,
        requestedSources: List<Source>? = null,
    ) {
        searchJob?.cancel()
        val origin = originManga ?: return
        // "Other Versions" is a user-facing global discovery surface. It must use the same
        // enabled-language/disabled-source scope and first-page result behavior as normal global
        // search; the exact-title preference is applied later by CrossSourceMatchSelectionPolicy.
        val searchScope = SameMangaSearchScope.GLOBAL
        val sources = requestedSources ?: searcher.getGlobalSearchSources()
        val preselectionMode = SameMangaPreselectionMode.resolve(
            sourcePreferences.sameMangaMatchPreselectionMode().get(),
            sourcePreferences.sameMangaMatchPreselectResults().get(),
        )
        val settings = SameMangaMatchSettings(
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
        mutableState.update { current ->
            current.copy(
                items = if (requestedSources == null) {
                    sources.associateWith { MatchItemResult.Loading }.toPersistentMap()
                } else {
                    current.items.mutate {
                        sources.forEach { source -> it[source] = MatchItemResult.Loading }
                    }
                },
                // A full search is a new comparison pass. Do not carry a prior
                // screen/search selection into it, or a newly configured NONE
                // mode can still display stale selected candidates.
                selectedKeys = if (requestedSources == null) emptySet() else current.selectedKeys,
                manuallyDeselectedKeys = if (requestedSources == null) emptySet() else current.manuallyDeselectedKeys,
            )
        }

        searchJob = ioCoroutineScope.launch {
            searcher.search(
                queries = queries,
                settings = settings,
                originManga = origin,
                sources = sources,
                onResult = { sourceResult ->
                    updateItem(
                        sourceResult.source,
                        sourceResult.result.toMatchItemResult(),
                        settings.preselectionMode,
                    )
                },
                scope = searchScope,
            )
        }
    }

    fun updateSearchQuery(query: String) {
        mutableState.update { it.copy(searchQuery = query) }
    }

    fun searchCurrentQuery() {
        // KMK: a search the user runs gives sources that kept failing another chance
        eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry.releaseHeld()
        val query = state.value.searchQuery.trim()
        if (query.isNotBlank()) search(listOf(query))
    }

    fun searchSource(source: Source) {
        // KMK: searching one source again is a direct request, so it is tried even if it was waiting for a refresh
        eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry.clear(source.id)
        val query = state.value.searchQuery.trim()
        if (query.isNotBlank()) search(listOf(query), requestedSources = listOf(source))
    }

    private suspend fun refreshSelectionForCurrentResults(preselectionMode: SameMangaPreselectionMode) {
        val origin = originManga ?: return
        val results = state.value.items.values.filterIsInstance<MatchItemResult.Success>()
        if (results.isEmpty()) return

        val selectedKeys = results.flatMap { result ->
            val decisions = result.result.associate { manga ->
                val pair = identityPair(origin, manga)
                MangaIdentityKey(manga.source, manga.url) to getCrossSourceIdentityDecisions.await(pair)
            }
            CrossSourceMatchSelectionPolicy.automaticSelections(
                candidates = result.result,
                origin = origin,
                preselectionMode = preselectionMode,
                decisions = decisions,
                manuallyDeselected = state.value.manuallyDeselectedKeys,
            )
        }.toSet()

        mutableState.update { current -> current.copy(selectedKeys = selectedKeys) }
    }
    // KMK <--
    // KMK <--

    private fun SameMangaCandidateResult.toMatchItemResult(): MatchItemResult = when (this) {
        SameMangaCandidateResult.Loading -> MatchItemResult.Loading
        is SameMangaCandidateResult.Error -> MatchItemResult.Error(throwable)
        is SameMangaCandidateResult.Success -> MatchItemResult.Success(results, evidence)
    }

    private suspend fun updateItem(
        source: Source,
        result: MatchItemResult,
        preselectionMode: SameMangaPreselectionMode,
    ) {
        val origin = originManga
        val decisions = if (origin != null && result is MatchItemResult.Success) {
            result.result.associate { manga ->
                val pair = identityPair(origin, manga)
                MangaIdentityKey(manga.source, manga.url) to getCrossSourceIdentityDecisions.await(pair)
            }
        } else {
            emptyMap()
        }
        val visibleResult = if (result is MatchItemResult.Success) {
            result.copy(
                result = result.result.filterNot { manga ->
                    CrossSourceIdentityDecisionPolicy.isCurrentRejection(
                        decisions[MangaIdentityKey(manga.source, manga.url)],
                    )
                },
            )
        } else {
            result
        }
        mutableState.update { current ->
            val newItems: PersistentMap<Source, MatchItemResult> = current.items.mutate { it[source] = visibleResult }
            val newSelected = if (visibleResult is MatchItemResult.Success) {
                val newKeys = CrossSourceMatchSelectionPolicy.automaticSelections(
                    candidates = visibleResult.result,
                    origin = origin,
                    preselectionMode = preselectionMode,
                    decisions = decisions,
                    manuallyDeselected = current.manuallyDeselectedKeys,
                )
                current.selectedKeys + newKeys
            } else {
                current.selectedKeys
            }
            current.copy(items = newItems, selectedKeys = newSelected)
        }
    }

    fun toggleSelection(key: MangaIdentityKey) {
        if (state.value.isApplying) return
        // KMK -->
        val origin = originManga
        if (origin != null && key.source == origin.source && key.url == origin.url) return
        // KMK <--
        mutableState.update { current ->
            if (key in current.selectedKeys) {
                current.copy(
                    selectedKeys = current.selectedKeys - key,
                    groupFeedback = current.groupFeedback.takeIf { current.canRetryGroupSetup },
                    manuallyDeselectedKeys = current.manuallyDeselectedKeys + key,
                )
            } else {
                current.copy(
                    selectedKeys = current.selectedKeys + key,
                    groupFeedback = current.groupFeedback.takeIf { current.canRetryGroupSetup },
                    manuallyDeselectedKeys = current.manuallyDeselectedKeys - key,
                )
            }
        }
    }

    fun setGroupRating(rating: MangaRating?) {
        if (mode !is CrossExtensionMatchMode.LocalTracking) return
        val origin = originManga ?: return
        if (state.value.isGroupRatingUpdating || !state.value.isGroupRatingLoaded) return
        mutableState.update { it.copy(isGroupRatingUpdating = true, groupRatingUpdateFailed = false) }
        screenModelScope.launch {
            try {
                confirmedGroupTasteRatingActions.setGroupRating(origin, rating)
                val currentRating = confirmedGroupTasteRatingActions.currentRating(origin)
                mutableState.update {
                    it.copy(
                        groupRating = currentRating,
                        isGroupRatingUpdating = false,
                        groupRatingUpdateFailed = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                val currentRating = try {
                    confirmedGroupTasteRatingActions.currentRating(origin)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    state.value.groupRating
                }
                mutableState.update {
                    it.copy(
                        groupRating = currentRating,
                        isGroupRatingLoaded = true,
                        isGroupRatingUpdating = false,
                        groupRatingUpdateFailed = true,
                    )
                }
            }
        }
    }

    private fun loadGroupRating(origin: Manga) {
        mutableState.update { it.copy(isGroupRatingLoaded = false, groupRatingUpdateFailed = false) }
        screenModelScope.launch {
            try {
                val rating = confirmedGroupTasteRatingActions.currentRating(origin)
                mutableState.update { it.copy(groupRating = rating, isGroupRatingLoaded = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.update { it.copy(isGroupRatingLoaded = true, groupRatingUpdateFailed = true) }
            }
        }
    }

    fun applyRating(onComplete: () -> Unit) = apply(onComplete)

    // KMK v0.9.0 -->
    /** What Track it on other sources did, shown once as it returns to the manga. */
    data class AutomaticTrackSummary(
        val alreadyTracked: Boolean,
        val added: Int,
        val otherGroup: Int,
        val notSame: Int,
        val sharingComplete: Boolean,
    ) {
        internal val needsReview: Boolean
            get() = otherGroup > 0 || notSame > 0 || !sharingComplete
    }
    // KMK <--

    fun dismissAutomaticSummary() {
        mutableState.update { it.copy(automaticSummary = null) }
    }

    private fun reportAutomaticSummary(summary: AutomaticTrackSummary) {
        if (showAutomaticSummary && summary.needsReview) {
            mutableState.update { it.copy(automaticSummary = summary) }
        } else {
            notify(summary)
        }
    }

    private suspend fun currentRows(origin: Manga, targets: List<Manga>): Boolean =
        origin.id == originMangaId && getMangaInteractor.isCurrentRecord(origin) &&
            targets.all { getMangaInteractor.isCurrentRecord(it) }

    private fun apply(onComplete: () -> Unit) {
        if (state.value.isApplying || pendingSharing != null || state.value.automaticSummary != null) return
        val selectedKeys = state.value.selectedKeys
        val selectedTargets = state.value.items.values
            .filterIsInstance<MatchItemResult.Success>()
            .flatMap { it.result }
            .filter { MangaIdentityKey(it.source, it.url) in selectedKeys }
        if (selectedTargets.isEmpty()) {
            onComplete()
            return
        }
        mutableState.update { it.copy(isApplying = true, groupFeedback = null, identityFeedback = null) }
        screenModelScope.launch {
            var completed = false
            try {
                val origin = originManga ?: return@launch
                if (!currentRows(origin, emptyList())) {
                    mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.STALE) }
                    return@launch
                }
                val groupWriter = newGroupWriter(origin, selectedTargets)
                val snapshot = if (mode != CrossExtensionMatchMode.Favorite) {
                    groupWriter.snapshot(listOf(origin) + selectedTargets)
                } else {
                    null
                }
                // A restored row at the same URL is a different selection. Never substitute it or a deleted row.
                val resolvedTargets = selectedTargets
                    .map { manga ->
                        val row = getMangaInteractor.await(manga.url, manga.source)
                        if (row == null || row.id <= 0L || row.id != manga.id || row.recordKey() != manga.recordKey()) {
                            mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.STALE) }
                            return@launch
                        }
                        row
                    }
                    .distinctBy { MangaIdentityKey(it.source, it.url) }
                val ratedKeys = if (mode is CrossExtensionMatchMode.Rating) {
                    resolvedTargets
                        .filter { manga ->
                            getMangaTaste.await(manga.source, manga.url)?.rating
                                ?.let(MangaRating::fromValue) != null
                        }
                        .map { MangaIdentityKey(it.source, it.url) }
                        .toSet()
                } else {
                    emptySet()
                }
                val allowedKeys = CrossExtensionMatchRatingTargetPolicy.unratedOnly(
                    selected = resolvedTargets.map { manga -> MangaIdentityKey(manga.source, manga.url) }.toSet(),
                    rated = ratedKeys,
                )
                // Existing ratings restrict the rating write, never which selected versions belong together.
                val targets = resolvedTargets.filter { MangaIdentityKey(it.source, it.url) in allowedKeys }
                var savedSharing: PendingSharing? = null
                var review: GroupConfirmationReview? = null
                val write = if (snapshot != null) {
                    groupWriter.applySelection(
                        origin,
                        resolvedTargets,
                        sourcePreferences,
                        groupRepository(),
                        inGroupTransaction,
                        recordGroupConfirmations,
                        onSaved = { groupId, members ->
                            val receivers = members.map { it.source to it.url }
                            savedSharing = PendingSharing(groupId, receivers, members)
                        },
                        expected = snapshot,
                    )
                } else {
                    // Favorite is a library action. Keep its existing membership admission rules.
                    val first = groupWriter.apply(origin, resolvedTargets, targets, onReview = { review = it })
                    val pending = review
                    if (first == MatchGroupWrite.REVIEW_REQUIRED && pending != null) {
                        groupWriter.apply(
                            origin,
                            resolvedTargets,
                            targets,
                            choice = GroupConfirmationChoice(
                                pending.expectedMembers,
                                pending.reviewed,
                                pending.unconfirmed.mapTo(mutableSetOf()) { it.recordKey() },
                            ),
                        )
                    } else {
                        first
                    }
                }
                when (write) {
                    MatchGroupWrite.SAVED -> Unit
                    MatchGroupWrite.MERGE_REQUIRED -> {
                        mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.MERGE_REQUIRED) }
                        return@launch
                    }
                    MatchGroupWrite.REVIEW_REQUIRED, MatchGroupWrite.KEPT_APART, MatchGroupWrite.STALE -> {
                        val feedback = when (write) {
                            MatchGroupWrite.KEPT_APART -> MatchGroupFeedback.KEPT_APART
                            MatchGroupWrite.STALE -> MatchGroupFeedback.STALE
                            else -> MatchGroupFeedback.REVIEW_REQUIRED
                        }
                        val reviewGroupId = if (feedback == MatchGroupFeedback.REVIEW_REQUIRED) {
                            review?.groupId ?: findGroupForReview(listOf(origin) + resolvedTargets)
                        } else {
                            null
                        }
                        mutableState.update { it.copy(groupFeedback = feedback, reviewGroupId = reviewGroupId) }
                        return@launch
                    }
                    MatchGroupWrite.REJECTED -> {
                        mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.REJECTED) }
                        return@launch
                    }
                    else -> {
                        mutableState.update { it.copy(identityFeedback = CrossSourceIdentityMutationResult.FAILED) }
                        return@launch
                    }
                }
                when (val m = mode) {
                    CrossExtensionMatchMode.Group -> Unit
                    is CrossExtensionMatchMode.LocalTracking -> {
                        val sharing = checkNotNull(savedSharing)
                        val current = withCurrentSelection(sharing, origin, resolvedTargets) {
                            (listOf(origin) + targets).forEach {
                                sharing.newLinks.watch(it, localTrackerRepository, sourcePreferences)
                            }
                            trackLocally(m, origin, targets)
                        }
                        if (!current) return@launch
                    }
                    is CrossExtensionMatchMode.Rating -> {
                        val current = withCurrentSelection(checkNotNull(savedSharing), origin, resolvedTargets) {
                            val record = exh.util.EvaluationModeJournalRecorder.recordRatingWrites(m.rating, targets.size)
                            targets.forEach { record(insertRating.value.awaitWithUndo(it, m.rating)) }
                        }
                        if (!current) return@launch
                    }
                    // KMK --> v0.7.0: Phase 3 – add selected manga to library
                    CrossExtensionMatchMode.Favorite -> {
                        val allCategories = getCategories.subscribe().firstOrNull()
                            ?.filterNot { it.isSystemCategory }
                            .orEmpty()
                        val defaultCategoryId = libraryPreferences.defaultCategory.get()
                        val defaultCategory = allCategories.find { it.id == defaultCategoryId.toLong() }
                        for (manga in targets) {
                            if (manga.favorite) continue
                            val categoryIds = when {
                                defaultCategory != null -> listOf(defaultCategory.id)
                                defaultCategoryId == 0 || allCategories.isEmpty() -> emptyList()
                                else -> emptyList()
                            }
                            setMangaCategories.await(manga.id, categoryIds)
                            updateManga.await(manga.copy(favorite = true).toMangaUpdate())
                        }
                    }
                    // KMK <--
                }
                if (
                    mode is CrossExtensionMatchMode.LocalTracking &&
                    sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()
                ) {
                    confirmedGroupLocalTrackingPropagator.propagateIfAnyTracked(
                        listOf(origin) + targets,
                    )
                }
                if (mode is CrossExtensionMatchMode.LocalTracking) {
                    targets.forEach { target ->
                        confirmedGroupTasteRatingActions.propagateToConfirmedMember(origin, target)
                    }
                }
                // Persist the confirmed group before attaching local tracking. Otherwise a newly
                // selected version can be rated successfully but miss the tracked-work fan-out
                // because it was not yet part of the confirmed group at propagation time.
                if (
                    mode is CrossExtensionMatchMode.Rating &&
                    sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()
                ) {
                    confirmedGroupLocalTrackingPropagator.propagateIfAnyTracked(
                        listOf(origin) + targets,
                    )
                }
                // KMK <--
                // Share through the confirmed-group settings after membership is saved.
                if (mode is CrossExtensionMatchMode.LocalTracking) {
                    val sharing = checkNotNull(savedSharing)
                    val shared = finishSharing(sharing) ||
                        (state.value.groupFeedback == MatchGroupFeedback.PARTIAL && finishSharing(sharing))
                    if (state.value.groupFeedback == MatchGroupFeedback.STALE) return@launch
                    pendingSharing = null
                    val before = checkNotNull(snapshot).selected
                    val originalGroup = before[origin.recordKey()]?.groupId
                    val added = targets.count { originalGroup == null || before[it.recordKey()]?.groupId != originalGroup }
                    reportAutomaticSummary(AutomaticTrackSummary(added == 0, added, 0, 0, shared))
                } else {
                    savedSharing?.let { if (!finishSharing(it)) return@launch }
                }
                completed = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(identityFeedback = CrossSourceIdentityMutationResult.FAILED) }
            } finally {
                mutableState.update { it.copy(isApplying = false) }
            }
            if (completed && state.value.automaticSummary == null) onComplete()
        }
    }

    private suspend fun isCurrentLocked(sharing: PendingSharing): Boolean {
        val rows = getCrossSourceMangaLinks.awaitByGroupId(sharing.groupId)
        return rows.map { it.recordKey() }.toSet() == sharing.members &&
            !identityController.hasRejectedPair(sharing.members) &&
            identityController.selectionCovers(rows, sharing.members.take(1))
    }

    private suspend fun withCurrentSelection(
        sharing: PendingSharing,
        origin: Manga,
        targets: List<Manga>,
        action: suspend () -> Unit,
    ): Boolean =
        GroupTrackingMembershipCoordinator.withMembershipLock {
            if (isCurrentLocked(sharing) && currentRows(origin, targets)) {
                action()
                true
            } else {
                mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.STALE) }
                false
            }
        }

    /**
     * Saves [targets] to local tracking with [m]'s status. A target that is already tracked gets the new status; the rest join the
     * origin's tracking entry ([joinWorkId] when the origin is not tracked), or a new one when there is none.
     */
    private suspend fun trackLocally(
        m: CrossExtensionMatchMode.LocalTracking,
        origin: Manga,
        targets: List<Manga>,
        joinWorkId: String? = null,
    ) {
        val now = System.currentTimeMillis()
        var sharedWorkId = localTrackerRepository.getWorkIdBySourceUrl(origin.source, origin.url) ?: joinWorkId
        for (manga in targets) {
            val existingId = localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url)
            if (existingId != null) {
                val work = localTrackerRepository.getWork(existingId) ?: continue
                if (!preserveTrackedStatus) {
                    localTrackerRepository.upsertWork(
                        work.copy(
                            status = m.status,
                            startDate = LocalTrackingActionPolicy.startDateForStatus(m.status, now, work),
                            finishDate = LocalTrackingActionPolicy.finishDateForStatus(m.status, now, work),
                            updatedAt = now,
                        ),
                    )
                }
                if (sharedWorkId == null) sharedWorkId = existingId
                localTrackerRepository.upsertSource(
                    LocalTrackedWorkSource(
                        workId = existingId,
                        source = manga.source,
                        url = manga.url,
                        title = manga.title,
                        confidence = 100,
                        confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                        createdAt = work.createdAt,
                        updatedAt = now,
                    ),
                )
            } else {
                val newWork = if (sharedWorkId == null) {
                    val historyProgress = LocalTrackingHistoryProgressPolicy.resolve(
                        getHistory.await(manga.id),
                    )
                    val latestRead = historyProgress
                        ?.let { progress -> getChapter.await(progress.chapterId)?.let { progress to it } }
                    LocalTrackedWork(
                        id = UUID.randomUUID().toString(),
                        title = manga.title,
                        normalizedTitle = manga.title.trim().lowercase(Locale.ROOT),
                        status = m.status,
                        lastChapterSource = latestRead?.second?.let { manga.source },
                        lastChapterNumber = latestRead?.second
                            ?.takeIf { it.isRecognizedNumber }
                            ?.chapterNumber,
                        lastChapterUrl = latestRead?.second?.url,
                        lastChapterLabel = latestRead?.second?.name,
                        lastProgressAt = latestRead?.first?.progressAt,
                        createdAt = now,
                        updatedAt = now,
                        // Chapters marked as read without a day were read before now
                        startDate = historyProgress?.firstReadAt
                            ?: now.takeIf { m.status != LocalTrackedWorkStatus.PLANNED && !hasReadChapters(manga.id) },
                        finishDate = LocalTrackingActionPolicy.finishDateWhenAdded(m.status, now, historyProgress?.firstReadAt),
                    )
                } else {
                    null
                }
                val source = LocalTrackedWorkSource(
                    workId = newWork?.id ?: checkNotNull(sharedWorkId),
                    source = manga.source,
                    url = manga.url,
                    title = manga.title,
                    confidence = 100,
                    confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                    createdAt = now,
                    updatedAt = now,
                )
                if (newWork != null) {
                    localTrackerRepository.migrateSourceRelationship(source, progress = null, work = newWork)
                    sharedWorkId = newWork.id
                } else {
                    localTrackerRepository.upsertSource(source)
                }
            }
        }
    }

    private suspend fun finishSharing(sharing: PendingSharing): Boolean {
        val outcome = try {
            if (sharing.needsSharing) {
                shareMatcherGroup(sharing.groupId, sharing.receivers, sharing.members, sharing.leftOut)
            } else {
                ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "KMK group: could not share with the saved versions" }
            ConfirmedGroupJoinSynchronizer.JoinOutcome(false)
        }
        val setupFeedback = if (outcome.membershipChanged) {
            MatchGroupFeedback.STALE
        } else {
            sharing.trackingOrigin?.let { finishTrackingSetup(it, sharing) }
        }
        val feedback = setupFeedback ?: MatchGroupFeedback.PARTIAL.takeUnless { outcome.sharingComplete }
        pendingSharing = when (feedback) {
            MatchGroupFeedback.PARTIAL, MatchGroupFeedback.SETUP_INCOMPLETE -> sharing.copy(
                trackingOrigin = sharing.trackingOrigin.takeIf { setupFeedback == MatchGroupFeedback.SETUP_INCOMPLETE },
                needsSharing = !outcome.sharingComplete,
            )
            else -> null
        }
        mutableState.update {
            it.copy(
                groupFeedback = feedback,
                joinedGroupLabel = sharing.suggestedGroupLabel?.takeIf { feedback == null } ?: it.joinedGroupLabel,
            )
        }
        if (feedback == null && mode is CrossExtensionMatchMode.LocalTracking) {
            val join = sharing.trackerJoin
            if (join != null) {
                enqueueSavedGroupJoin(sharing, join)
            } else {
                sharing.newLinks.publish(localTrackerRepository, sourcePreferences, enqueue)
            }
        }
        return feedback == null
    }

    private suspend fun enqueueSavedGroupJoin(sharing: PendingSharing, join: GroupTrackerOrigin) {
        try {
            val (source, url) = join.link
            val workId = GroupTrackingMembershipCoordinator.withMembershipLock {
                if (getCrossSourceMangaLinks.awaitBySourceUrl(source, url) != join.link || !isCurrentLocked(sharing)) {
                    return@withMembershipLock null
                }
                localTrackerRepository.getWorkIdBySourceUrl(source, url)
            }
            if (!workId.isNullOrBlank()) enqueueGroupJoin(join.mangaId, workId, join.link)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.WARN) { "Automatic tracker linking unavailable" }
        }
    }

    private suspend fun finishTrackingSetup(origin: Manga, sharing: PendingSharing): MatchGroupFeedback? = try {
        GroupTrackingMembershipCoordinator.withMembershipLock {
            if (!isCurrentLocked(sharing) || origin.recordKey() !in sharing.members || !currentRows(origin, emptyList())) {
                MatchGroupFeedback.STALE
            } else {
                ensureTrackedAfterJoinLocked(origin, sharing.groupId)
                null
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logcat(LogPriority.WARN, e) { "KMK group: could not finish local tracking setup" }
        MatchGroupFeedback.SETUP_INCOMPLETE
    }

    fun retryGroupSetup(onComplete: () -> Unit) {
        if (state.value.isApplying) return
        val sharing = pendingSharing ?: return
        mutableState.update { it.copy(isApplying = true) }
        screenModelScope.launch {
            val completed = try {
                finishSharing(sharing)
            } finally {
                mutableState.update { it.copy(isApplying = false) }
            }
            if (completed) {
                if (sharing.suggestedGroupLabel == null) {
                    onComplete()
                } else if (mode is CrossExtensionMatchMode.LocalTracking) {
                    originManga?.let(::loadGroupRating)
                }
            }
        }
    }

    private fun identityPair(origin: Manga, target: Manga): CrossSourceIdentityPair =
        CrossSourceIdentityDecisionPolicy.canonicalPair(
            CrossSourceRecordKey(origin.source, origin.url),
            CrossSourceRecordKey(target.source, target.url),
        )

    override fun onDispose() {
        super.onDispose()
        searchJob?.cancel()
        if (!disposed) {
            disposed = true
            dispatcherHandle.close()
        }
    }

    // KMK v0.8.25
    @androidx.compose.runtime.Immutable
    data class ExistingGroup(
        val groupId: String,
        val label: String,
        val members: List<CrossSourceRecordKey>,
        val exactName: Boolean,
        val originGroup: String? = null,
        val originMembers: Set<CrossSourceRecordKey> = emptySet(),
    ) {
        val versionCount: Int get() = members.size
    }

    /** Only an explicit Add here tap can fold the displayed groups. Never offer the origin's own group. */
    private suspend fun loadExistingGroups(manga: Manga) {
        try {
            val links = getCrossSourceMangaLinks.awaitAll()
            val byGroup = links.groupBy { it.groupId }
            val originGroup = links.firstOrNull { it.recordKey() == manga.recordKey() }?.groupId
            val originMembers = links.filter { it.groupId == originGroup }.map { it.recordKey() }.toSet()
            val names = byGroup.filterKeys { it != originGroup }.map { (groupId, groupLinks) ->
                exh.recs.links.LibraryGroupSuggestionPlanner.GroupNames(
                    groupId = groupId,
                    label = groupLinks.map { it.title }.firstOrNull { it.isNotBlank() } ?: groupId,
                    names = groupLinks.map { it.title }.filter { it.isNotBlank() }.toSet(),
                )
            }
            val suggestion = exh.recs.links.LibraryGroupSuggestionPlanner.plan(listOf(manga), names).firstOrNull() ?: return
            val exact = (suggestion.target as? exh.recs.links.LibraryGroupSuggestionPlanner.Target.Group)
                ?.takeIf { suggestion.confidence == exh.recs.links.LibraryGroupSuggestionPlanner.Confidence.EXACT }
            val shown = (listOfNotNull(exact) + suggestion.alternatives).distinctBy { it.groupId }.take(MAX_EXISTING_GROUPS)
            val exactIds = if (suggestion.confidence == exh.recs.links.LibraryGroupSuggestionPlanner.Confidence.EXACT) {
                listOfNotNull(exact?.groupId)
            } else {
                // several groups share the name exactly: all of them are exact, and none is picked for the user
                suggestion.alternatives.filter { group ->
                    val normalized = exh.recs.links.LibraryGroupSuggestionPlanner.normalize(manga.title)
                    names.firstOrNull { it.groupId == group.groupId }?.names
                        ?.any { exh.recs.links.LibraryGroupSuggestionPlanner.normalize(it) == normalized } == true
                }.map { it.groupId }
            }
            mutableState.update { state ->
                state.copy(
                    existingGroups = shown.map { group ->
                        val rows = byGroup.getValue(group.groupId)
                        val displayed = rows.firstOrNull { it.title.isNotBlank() } ?: rows.first()
                        val members = (listOf(displayed) + rows).map { it.recordKey() }.distinct()
                        ExistingGroup(group.groupId, group.label, members, group.groupId in exactIds, originGroup, originMembers)
                    },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "KMK group: could not look for existing groups" }
        }
    }

    /**
     * Adds the manga being viewed to [groupId] at once and shares the group's rating and progress with it. A title the user
     * marked "Not the same manga" as one already in the group is not added. Versions picked afterwards join the same group,
     * because the manga is then in it.
     */
    fun joinExistingGroup(group: ExistingGroup, onComplete: (() -> Unit)? = null) {
        if (state.value.isApplying) return
        pendingSharing?.let { pending ->
            if (pending.suggestedGroupId == group.groupId) {
                retryGroupSetup(onComplete ?: {})
            }
            return
        }
        val origin = originManga ?: return
        mutableState.update { it.copy(isApplying = true, groupFeedback = null, identityFeedback = null) }
        screenModelScope.launch {
            try {
                var saved: PendingSharing? = null
                val write = newGroupWriter(origin, emptyList()).joinSuggested(
                    origin,
                    group.groupId,
                    group.members,
                    group.originGroup,
                    group.originMembers,
                    sourcePreferences,
                    groupRepository(),
                    recordGroupConfirmations,
                ) { destination, members, link ->
                    saved = PendingSharing(
                        destination,
                        members.map { it.source to it.url },
                        members,
                        suggestedGroupLabel = group.label,
                        suggestedGroupId = group.groupId,
                        trackingOrigin = origin.takeIf { mode is CrossExtensionMatchMode.LocalTracking },
                        trackerJoin = GroupTrackerOrigin(origin.id, link).takeIf { mode is CrossExtensionMatchMode.LocalTracking },
                    )
                }
                when (write) {
                    MatchGroupWrite.SAVED -> {
                        mutableState.update { it.copy(existingGroups = emptyList()) }
                        val sharing = checkNotNull(saved)
                        if (!finishSharing(sharing)) return@launch
                    }
                    MatchGroupWrite.STALE -> {
                        // The group changed while it was shown: nothing was saved. Show the current groups to choose again.
                        mutableState.update { it.copy(existingGroups = emptyList(), groupFeedback = MatchGroupFeedback.STALE) }
                        loadExistingGroups(origin)
                        return@launch
                    }
                    MatchGroupWrite.REVIEW_REQUIRED -> {
                        mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.REVIEW_REQUIRED, reviewGroupId = group.groupId) }
                        return@launch
                    }
                    MatchGroupWrite.KEPT_APART -> {
                        mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.KEPT_APART) }
                        return@launch
                    }
                    MatchGroupWrite.REJECTED -> {
                        mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.REJECTED) }
                        return@launch
                    }
                    else -> {
                        mutableState.update { it.copy(identityFeedback = CrossSourceIdentityMutationResult.FAILED) }
                        return@launch
                    }
                }
                if (mode is CrossExtensionMatchMode.LocalTracking) loadGroupRating(origin)
                onComplete?.invoke()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "KMK group: could not add the manga to an existing group" }
                mutableState.update { it.copy(identityFeedback = CrossSourceIdentityMutationResult.FAILED) }
            } finally {
                mutableState.update { it.copy(isApplying = false) }
            }
        }
    }
    // KMK <--

    /**
     * KMK v0.9.0: Add here in Track mode always leaves the manga tracked. With tracking shared across confirmed versions it joins
     * the tracking entry of a member of [groupId] confirmed as the same manga (sharing usually did this already, but may have
     * stopped early). Otherwise, or when nothing in the group is tracked, it gets its own entry with the chosen status.
     * The caller holds the membership lock through the local reads and tracking write.
     */
    private suspend fun ensureTrackedAfterJoinLocked(origin: Manga, groupId: String) {
        val m = mode as? CrossExtensionMatchMode.LocalTracking ?: return
        if (localTrackerRepository.getWorkIdBySourceUrl(origin.source, origin.url) != null) return
        val groupWorkId = if (sourcePreferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()) {
            val members = getCrossSourceMangaLinks.awaitByGroupId(groupId).filter { it.recordKey() != origin.recordKey() }
            val unconfirmed = identityController.uncoveredMembers(members, listOf(origin.recordKey()))
            members.filter { it.recordKey() !in unconfirmed }
                .firstNotNullOfOrNull { localTrackerRepository.getWorkIdBySourceUrl(it.source, it.url) }
        } else {
            null
        }
        trackLocally(m, origin, listOf(origin), groupWorkId)
    }

    private suspend fun findGroupForReview(participants: List<Manga>): String? = try {
        participants.distinctBy { it.recordKey() }.mapNotNull {
            getCrossSourceMangaLinks.awaitBySourceUrl(it.source, it.url)?.groupId
        }.distinct().singleOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logcat(LogPriority.WARN, e) { "Could not identify a saved group to review" }
        null
    }

    internal fun manualGroupingTargets(): List<Manga> =
        originManga?.let(state.value::manualGroupingTargets).orEmpty()

    internal fun manualGroupingSourceName(manga: Manga): String = sourceManager.getOrStub(manga.source).name

    internal fun manualGroupingChanged(target: Manga, grouped: Boolean) {
        if (!isOrigin(target)) return
        mutableState.update { it.copy(manualOriginGrouped = grouped, joinedGroupLabel = null) }
        if (mode is CrossExtensionMatchMode.LocalTracking) loadGroupRating(target)
    }

    data class State(
        val searchQuery: String = "",
        val items: PersistentMap<Source, MatchItemResult> = persistentMapOf(),
        val selectedKeys: Set<MangaIdentityKey> = emptySet(),
        val manuallyDeselectedKeys: Set<MangaIdentityKey> = emptySet(),
        val groupFeedback: MatchGroupFeedback? = null,
        val reviewGroupId: String? = null,
        val identityFeedback: CrossSourceIdentityMutationResult? = null,
        val isApplying: Boolean = false,
        val groupRating: MangaRating? = null,
        val isGroupRatingLoaded: Boolean = false,
        val isGroupRatingUpdating: Boolean = false,
        val groupRatingUpdateFailed: Boolean = false,
        // KMK v0.8.25: groups with this title or one of its other names, while the manga is not in a group yet
        val existingGroups: List<ExistingGroup> = emptyList(),
        val joinedGroupLabel: String? = null,
        val originLoaded: Boolean = false,
        val manualOriginGrouped: Boolean = false,
        val automaticSummary: AutomaticTrackSummary? = null,
    ) {
        internal val needsGroupReview: Boolean
            get() = groupFeedback == MatchGroupFeedback.REVIEW_REQUIRED || groupFeedback == MatchGroupFeedback.MERGE_REQUIRED

        internal val canRetryGroupSetup: Boolean
            get() = groupFeedback == MatchGroupFeedback.PARTIAL || groupFeedback == MatchGroupFeedback.SETUP_INCOMPLETE

        internal fun manualGroupingTargets(origin: Manga): List<Manga> {
            if (selectedKeys.isEmpty()) return listOf(origin)
            return items.values.asSequence()
                .filterIsInstance<MatchItemResult.Success>()
                .flatMap { it.result.asSequence() }
                .filter { MangaIdentityKey(it.source, it.url) in selectedKeys }
                .distinctBy { MangaIdentityKey(it.source, it.url) }
                .toList()
        }

        val progress: Int = items.count { it.value !is MatchItemResult.Loading }
        val total: Int = items.size
        val totalCandidates: Int = items.values.sumOf {
            if (it is MatchItemResult.Success) it.result.size else 0
        }
    }
}
// KMK <--

// KMK v0.8.25: how many existing groups are offered above the search results
private const val MAX_EXISTING_GROUPS = 4
