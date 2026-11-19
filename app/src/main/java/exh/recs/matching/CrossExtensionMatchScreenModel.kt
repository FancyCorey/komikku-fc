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
import tachiyomi.domain.taste.interactor.SetMangaTasteBatch
import tachiyomi.domain.taste.interactor.UpsertCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import java.util.UUID

enum class MatchGroupFeedback { MERGE_REQUIRED, REVIEW_REQUIRED, REJECTED, STALE, PARTIAL }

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
    private val setMangaTasteBatch: SetMangaTasteBatch = Injekt.get(),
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
    // KMK <--
) : StateScreenModel<CrossExtensionMatchScreenModel.State>(State()) {

    private val groupWriter = CrossExtensionGroupSelection(getCrossSourceMangaLinks, identityController) { links ->
        upsertCrossSourceMangaLinks.await(links)
    }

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
            mutableState.update { it.copy(searchQuery = manga.title) }
            if (mode is CrossExtensionMatchMode.LocalTracking) loadGroupRating(manga)
            // KMK v0.8.25: groups you already have for this title come first, so a version joins them instead of a new group
            launch { loadExistingGroups(manga) }
            // KMK --> v0.7.0: Phase 2 – multi-query alternate-title matching
            search(CrossExtensionMatchQueryPlanner.buildQueries(manga))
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
        val query = state.value.searchQuery.trim()
        if (query.isNotBlank()) search(listOf(query))
    }

    fun searchSource(source: Source) {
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
                    groupFeedback = null,
                    manuallyDeselectedKeys = current.manuallyDeselectedKeys + key,
                )
            } else {
                current.copy(
                    selectedKeys = current.selectedKeys + key,
                    groupFeedback = null,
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

    fun applyRating(onComplete: () -> Unit) {
        if (state.value.isApplying) return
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
                // Search results can outlive a restore, refresh, or another screen's
                // insert. Resolve by the stable source/URL identity immediately before
                // mutation so first-write rating/tracking uses the authoritative local
                // manga row, including newly selected unrated candidates.
                val resolvedTargets = selectedTargets
                    .map { manga ->
                        getMangaInteractor.await(manga.url, manga.source) ?: manga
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
                val targets = resolvedTargets.filter { MangaIdentityKey(it.source, it.url) in allowedKeys }
                val origin = originManga ?: return@launch
                when (groupWriter.apply(origin, resolvedTargets, targets)) {
                    MatchGroupWrite.SAVED -> Unit
                    MatchGroupWrite.MERGE_REQUIRED -> {
                        mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.MERGE_REQUIRED) }
                        return@launch
                    }
                    MatchGroupWrite.REVIEW_REQUIRED -> {
                        mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.REVIEW_REQUIRED) }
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
                    is CrossExtensionMatchMode.LocalTracking -> {
                        val now = System.currentTimeMillis()
                        var sharedWorkId = localTrackerRepository.getWorkIdBySourceUrl(origin.source, origin.url)
                        for (manga in targets) {
                            val existingId = localTrackerRepository.getWorkIdBySourceUrl(manga.source, manga.url)
                            if (existingId != null) {
                                val work = localTrackerRepository.getWork(existingId) ?: continue
                                localTrackerRepository.upsertWork(
                                    work.copy(
                                        status = m.status,
                                        startDate = work.startDate ?: now.takeIf { m.status != LocalTrackedWorkStatus.PLANNED },
                                        finishDate = LocalTrackingActionPolicy.finishDateForStatus(m.status, now),
                                        updatedAt = now,
                                    ),
                                )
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
                                val workId = sharedWorkId ?: UUID.randomUUID().toString().also { newWorkId ->
                                    val historyProgress = LocalTrackingHistoryProgressPolicy.resolve(
                                        getHistory.await(manga.id),
                                    )
                                    val latestRead = historyProgress
                                        ?.let { progress -> getChapter.await(progress.chapterId)?.let { progress to it } }
                                    localTrackerRepository.upsertWork(
                                        LocalTrackedWork(
                                            id = newWorkId,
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
                                            startDate = historyProgress?.firstReadAt
                                                ?: now.takeIf { m.status != LocalTrackedWorkStatus.PLANNED },
                                            finishDate = LocalTrackingActionPolicy.finishDateForStatus(m.status, now),
                                        ),
                                    )
                                    sharedWorkId = newWorkId
                                }
                                localTrackerRepository.upsertSource(
                                    LocalTrackedWorkSource(
                                        workId = workId,
                                        source = manga.source,
                                        url = manga.url,
                                        title = manga.title,
                                        confidence = 100,
                                        confirmation = LocalTrackedWorkSourceConfirmation.USER_CONFIRMED,
                                        createdAt = now,
                                        updatedAt = now,
                                    ),
                                )
                            }
                        }
                    }
                    is CrossExtensionMatchMode.Rating -> {
                        // KMK v0.8.21-fix3: R1 correction -- Not Interested is just another rating
                        // value now; this single branch already writes MangaTaste for all four
                        // states via setMangaTasteBatch, so no separate MarkSeen path is needed.
                        val journalEntries = exh.util.EvaluationModeJournalRecorder.buildRatingChange(
                            getMangaTaste,
                            targets,
                            m.rating.value,
                            when (m.rating) {
                                MangaRating.LOVE -> exh.util.EvaluationJournalActionType.RATE_LOVE
                                MangaRating.LIKE -> exh.util.EvaluationJournalActionType.RATE_LIKE
                                MangaRating.DISLIKE -> exh.util.EvaluationJournalActionType.RATE_DISLIKE
                                MangaRating.NOT_INTERESTED -> exh.util.EvaluationJournalActionType.NOT_INTERESTED
                            },
                        )
                        setMangaTasteBatch.await(targets, m.rating)
                        exh.util.EvaluationModeJournalRecorder.commit(journalEntries)
                    }
                    // KMK --> v0.7.0: Phase 3 – add selected manga to library
                    CrossExtensionMatchMode.Favorite -> {
                        val allCategories = getCategories.subscribe().firstOrNull()
                            ?.filterNot { it.isSystemCategory }
                            .orEmpty()
                        val defaultCategoryId = libraryPreferences.defaultCategory().get()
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
                // KMK v0.8.25: the versions just added to local tracking take everything the group already has, now
                if (mode is CrossExtensionMatchMode.LocalTracking && targets.isNotEmpty()) {
                    if (!syncJoinedVersions(origin, targets)) {
                        mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.PARTIAL) }
                        return@launch
                    }
                }
                completed = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(identityFeedback = CrossSourceIdentityMutationResult.FAILED) }
            } finally {
                mutableState.update { it.copy(isApplying = false) }
            }
            if (completed) onComplete()
        }
    }

    private suspend fun syncJoinedVersions(origin: Manga, targets: List<Manga>): Boolean {
        val groupId = getCrossSourceMangaLinks.awaitBySourceUrl(origin.source, origin.url)?.groupId ?: return false
        return ConfirmedGroupJoinSynchronizer().shareConfirmedSelection(groupId, (targets + origin).map { it.source to it.url }).sharingComplete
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
    ) {
        val versionCount: Int get() = members.size
    }

    /**
     * Groups that already hold this title under the same name (or one of its other names), then close names. Shown only while
     * the manga is not in a group, the way Group library automatically matches titles.
     */
    private suspend fun loadExistingGroups(manga: Manga) {
        try {
            if (getCrossSourceMangaLinks.awaitBySourceUrl(manga.source, manga.url) != null) return
            val links = getCrossSourceMangaLinks.awaitAll()
            if (links.isEmpty()) return
            val byGroup = links.groupBy { it.groupId }
            val names = byGroup.map { (groupId, groupLinks) ->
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
                        ExistingGroup(group.groupId, group.label, members, group.groupId in exactIds)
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
    fun joinExistingGroup(group: ExistingGroup) {
        if (state.value.isApplying) return
        val origin = originManga ?: return
        mutableState.update { it.copy(isApplying = true, groupFeedback = null, identityFeedback = null) }
        screenModelScope.launch {
            try {
                when (groupWriter.joinSuggested(origin, group.groupId, group.members)) {
                    MatchGroupWrite.SAVED -> {
                        val outcome = ConfirmedGroupJoinSynchronizer().shareConfirmedSelection(group.groupId, listOf(origin.source to origin.url))
                        if (!outcome.sharingComplete) {
                            mutableState.update { it.copy(existingGroups = emptyList(), groupFeedback = MatchGroupFeedback.PARTIAL) }
                            return@launch
                        }
                    }
                    MatchGroupWrite.ALREADY_JOINED -> Unit
                    MatchGroupWrite.STALE -> {
                        mutableState.update { it.copy(existingGroups = emptyList(), groupFeedback = MatchGroupFeedback.STALE) }
                        loadExistingGroups(origin)
                        return@launch
                    }
                    MatchGroupWrite.REVIEW_REQUIRED -> {
                        mutableState.update { it.copy(groupFeedback = MatchGroupFeedback.REVIEW_REQUIRED) }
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
                mutableState.update { it.copy(existingGroups = emptyList(), joinedGroupLabel = group.label) }
                if (mode is CrossExtensionMatchMode.LocalTracking) loadGroupRating(origin)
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

    data class State(
        val searchQuery: String = "",
        val items: PersistentMap<Source, MatchItemResult> = persistentMapOf(),
        val selectedKeys: Set<MangaIdentityKey> = emptySet(),
        val manuallyDeselectedKeys: Set<MangaIdentityKey> = emptySet(),
        val groupFeedback: MatchGroupFeedback? = null,
        val identityFeedback: CrossSourceIdentityMutationResult? = null,
        val isApplying: Boolean = false,
        val groupRating: MangaRating? = null,
        val isGroupRatingLoaded: Boolean = false,
        val isGroupRatingUpdating: Boolean = false,
        val groupRatingUpdateFailed: Boolean = false,
        // KMK v0.8.25: groups with this title or one of its other names, while the manga is not in a group yet
        val existingGroups: List<ExistingGroup> = emptyList(),
        val joinedGroupLabel: String? = null,
    ) {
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
