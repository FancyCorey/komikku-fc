package exh.recs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.source.isRecoverableSourceRuntimeFailure
import eu.kanade.tachiyomi.source.unwrapSourceRuntimeCause
import eu.kanade.tachiyomi.util.system.DeviceUtil
import exh.recs.group.GroupRecommendationSeed
import exh.recs.group.GroupRecommendationSeedBuilder
import exh.recs.sourceprefs.RecommendationSourcePreferenceStore
import exh.recs.sources.CrossExtensionGenreSearchSource
import exh.recs.sources.RECOMMENDS_SOURCE
import exh.recs.sources.RecommendationPagingSource
import exh.recs.sources.RecommendationSource
import exh.recs.sources.StaticResultPagingSource
import exh.recs.sources.providerKey
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.domain.manga.model.toDomainManga
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.source.NoResultsException
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetChapterCountsByMangaIds
import tachiyomi.domain.taste.interactor.GetDisabledRecommendationSources
import tachiyomi.domain.taste.interactor.GetKnownRecommendationMangaIds
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.model.MangaTaste
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

open class RecommendsScreenModel(
    private val args: RecommendsScreen.Args,
    private val getManga: GetManga = Injekt.get(),
    protected val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    // KMK --> v0.7.43: group-seeded recommendations (Loved/Liked group, row-based like single-manga)
    private val seedBuilder: GroupRecommendationSeedBuilder = GroupRecommendationSeedBuilder(),
    private val getTagAliases: tachiyomi.domain.taste.interactor.GetTagAliases = Injekt.get(),
    private val sourcePreferences: eu.kanade.domain.source.service.SourcePreferences = Injekt.get(),
    // KMK <--
    // KMK --> v0.7.44: group recommendations now honor the same source-selection and candidate
    // visibility policy as For You (Phase E). Only used when args is CrossSourceGroupSeed.
    private val sourceManager: SourceManager = Injekt.get(),
    private val getDisabledSources: GetDisabledRecommendationSources = Injekt.get(),
    private val getMangaTaste: GetMangaTaste = Injekt.get(),
    private val getKnownMangaIds: GetKnownRecommendationMangaIds = Injekt.get(),
    private val getChapterCounts: GetChapterCountsByMangaIds = Injekt.get(),
    // KMK <--
) : StateScreenModel<RecommendsScreenModel.State>(State()) {

    companion object {
        // KMK --> v0.7.44
        /** Mirrors RecommendationPagingSource.MAX_CROSS_EXTENSION_SOURCES (private there). */
        private const val MAX_CROSS_EXTENSION_SOURCES = 20

        private const val TAG = "RecommendsScreenModel"
    }

    private val isLowRamDevice = DeviceUtil.isLowRamDevice(Injekt.get<android.app.Application>())

    // KMK --> v0.8.24 network review: "Use less data on recommendations", decided once when the screen loads
    private val dataSavingDecision by lazy {
        try {
            ForYouDataSavingPolicy.isActiveNow(
                Injekt.get<android.app.Application>(),
                sourcePreferences.recommendationDataSaving().get(),
            )
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Data saving decision failed; loading normally" }
            false
        }
    }

    private fun dataSavingActive(): Boolean = dataSavingDecision
    // KMK <--

    private val coroutineDispatcher = Dispatchers.IO.limitedParallelism(
        RecommendationEffectiveResourcePolicy.sourceConcurrency(isLowRamDevice),
    )

    // KMK v0.8.6: bounded concurrency + timeout for GROUP_PREVIEW row fetch/enrichment only,
    // extracted into GroupPreviewLoadCoordinator (see that class for the full contract/tests).
    // Single-manga and merged-source rows never call into this coordinator.
    private val groupPreviewCoordinator = GroupPreviewLoadCoordinator(
        maxConcurrent = RecommendationEffectiveResourcePolicy.previewConcurrency(isLowRamDevice),
        maxConcurrentEnrichment = RecommendationEffectiveResourcePolicy.previewEnrichmentConcurrency(isLowRamDevice),
    )

    // KMK v0.8.6: load generation guard, extracted into GenerationGuard (see that class for tests).
    // A future refresh/reload entry point (none exists yet — this screen model currently only loads
    // once in `init{}`) can safely supersede an in-flight load using this same instance.
    private val generationGuard = GenerationGuard()

    private val sortComparator = { map: Map<RecommendationPagingSource, RecommendationItemResult> ->
        compareBy<RecommendationPagingSource>(
            { (map[it] as? RecommendationItemResult.Success)?.isEmpty ?: true },
            { it.name },
            { it.category.resourceId },
        )
    }

    init {
        // KMK v0.8.6: switched from ioCoroutineScope (a process-wide scope not tied to this screen's
        // lifecycle) to screenModelScope (cancelled automatically when this ScreenModel is disposed,
        // e.g. leaving the screen), matching the existing convention in
        // BrowsePersonalRecommendationsScreenModel. This directly satisfies plan section 9.2:
        // "leaving the screen cancels in-flight preview work."
        val myGeneration = generationGuard.next()
        val loadStartMs = System.currentTimeMillis()
        screenModelScope.launch {
            // KMK -->
            var sourceManga: tachiyomi.domain.manga.model.Manga? = null
            // KMK --> v0.7.43: group seed — null except for CrossSourceGroupSeed
            var groupSeed: GroupRecommendationSeed? = null
            // KMK <--
            // KMK v0.8.6: hoisted out of the CrossSourceGroupSeed branch below so the GROUP_PREVIEW
            // cache-key fingerprint (built once per load, further down) can include the same
            // disabled/disliked/quality-disliked source state and source order that already govern
            // which sources are eligible and how candidates are filtered — a cached result must miss
            // once any of these change. Empty/single-manga path leaves these at their defaults.
            var effectiveDisabledSourceIds: Set<Long> = emptySet()
            var storedSourceOrder: List<Long> = emptyList()
            var dislikedSourceRaw = ""
            var qualityDislikedSourceRaw = ""
            // Use a single alias snapshot for edition counts, ranking and aspect chips.
            val aliasMap = if (args is RecommendsScreen.Args.MergedSourceMangas) {
                emptyMap()
            } else {
                try {
                    getTagAliases.awaitAliasMap()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyMap()
                }
            }
            val recommendationSources = when (args) {
                is RecommendsScreen.Args.SingleSourceManga -> {
                    val manga = resolveSeed { getManga.await(args.mangaId) } ?: return@launch
                    mutableState.update { it.copy(title = manga.title, primaryMangaId = manga.id) }
                    sourceManga = manga

                    RecommendationPagingSource.createSources(
                        manga,
                        RecommendationSource(args.sourceId),
                        groupGenreOverride = RecommendationScorer.searchOrder(manga.genre.orEmpty()),
                        // KMK v0.8.24 network review
                        dataSaving = dataSavingActive(),
                    )
                }
                is RecommendsScreen.Args.MergedSourceMangas -> {
                    args.mergedResults.map(::StaticResultPagingSource)
                }
                // KMK --> v0.7.43: build the group seed from every confirmed linked version, then
                // reuse the exact same single-manga provider/extension row pipeline as above —
                // the only differences are the seed genre/title lists fed to cross-extension rows,
                // eligible-source selection, candidate visibility, and scoring (below).
                is RecommendsScreen.Args.CrossSourceGroupSeed -> {
                    val (manga, seed) = resolveSeed {
                        val localManga = getManga.await(args.url, args.sourceId) ?: return@resolveSeed null
                        localManga to seedBuilder.build(args.sourceId, args.url, args.primaryTitle, aliasMap)
                    } ?: return@launch
                    groupSeed = seed
                    mutableState.update { it.copy(title = args.primaryTitle, primaryMangaId = manga.id) }
                    sourceManga = manga

                    // KMK --> v0.7.44 Phase E: cross-extension rows honor the same source-selection
                    // policy as For You (recommendation languages, priority order, disabled/disliked
                    // sources) instead of raw visible-source order. Single-manga recommendations are
                    // intentionally unaffected — RecommendationPagingSource.createSources only uses
                    // this when eligibleCrossExtensionSources is passed.
                    val recommendationLanguages = sourcePreferences.recommendationSourceLanguages().get()
                    val disabledSourceIds = getDisabledSources.await().toSet()
                    val dislikedRaw = sourcePreferences.dislikedRecommendationSourceKeys().get()
                    val dislikedInstalledIds = RecommendationSourcePreferenceStore
                        .installedSourceIds(RecommendationSourcePreferenceStore.parse(dislikedRaw))
                    // KMK v0.8.1-fix4: source/library-quality dislikes also exclude installed sources here
                    val qualityDislikedRaw = sourcePreferences.dislikedSourceQualityKeys().get()
                    val qualityDislikedInstalledIds = RecommendationSourcePreferenceStore
                        .installedSourceIds(RecommendationSourcePreferenceStore.parse(qualityDislikedRaw))
                    val effectiveDisabledIds = disabledSourceIds + dislikedInstalledIds + qualityDislikedInstalledIds
                    val storedOrder = RecommendationSourceOrdering.parse(sourcePreferences.recommendationSourceOrder().get())
                    // KMK v0.8.6: hoisted for the GROUP_PREVIEW cache fingerprint — see declaration above.
                    effectiveDisabledSourceIds = effectiveDisabledIds
                    storedSourceOrder = storedOrder
                    dislikedSourceRaw = dislikedRaw
                    qualityDislikedSourceRaw = qualityDislikedRaw
                    val eligibleSources = RecommendationSourceSelector.select(
                        sources = sourceManager.getVisibleSources(),
                        languages = recommendationLanguages,
                        storedOrder = storedOrder,
                        effectiveDisabledIds = effectiveDisabledIds,
                        maxSources = MAX_CROSS_EXTENSION_SOURCES,
                    )
                    // KMK <--

                    RecommendationPagingSource.createSources(
                        manga,
                        RecommendationSource(args.sourceId),
                        groupGenreOverride = RecommendationScorer.searchOrder(seed.tags.ifEmpty { manga.genre.orEmpty() }),
                        groupTitlesOverride = seed.titles.takeIf { it.isNotEmpty() },
                        eligibleCrossExtensionSources = eligibleSources,
                        // KMK v0.8.6: one shared enrichment semaphore for every cross-extension
                        // source created for this group load, so nested detail requests are bounded
                        // by one total budget, not per source. See GroupPreviewLoadCoordinator.
                        sharedEnrichmentSemaphore = groupPreviewCoordinator.sharedEnrichmentSemaphore,
                        // KMK v0.8.24 network review
                        dataSaving = dataSavingActive(),
                    )
                }
                // KMK <--
            }

            // KMK v0.8.6: stale-generation guard — if a newer load has already started (future
            // refresh entry point), this generation must never mutate state.
            if (!generationGuard.isCurrent(myGeneration)) return@launch

            updateItems(
                recommendationSources
                    .associateWith { RecommendationItemResult.Loading }
                    .toPersistentMap(),
            )

            val profile = sourceManga?.let { RecommendationScorer.Profile(it, groupSeed, aliasMap) }
            // KMK --> v0.7.44 Phase E: group recommendations now go through the same shared
            // RecommendationCandidateVisibilityPolicy as For You (favorite/rated/seen/known/
            // min-chapter), not just seed-member/seen exclusion. Context is batch-loaded once for
            // the whole screen here; per-row known-id/chapter-count lookups are batched per row
            // (below) rather than per-candidate. Single-manga Recommendations never applied this
            // policy, so it stays scoped to the group-seed path to keep that behavior unchanged.
            val allTastes: List<MangaTaste> = if (groupSeed != null) {
                try {
                    getMangaTaste.awaitAll()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }
            // KMK v0.8.21-fix4: R1 correction -- Not Interested exclusion for group recommendations
            // now reads MangaTaste (the single rating-family source of truth), matching the exact
            // pattern BrowsePersonalRecommendationsScreenModel's own For You pipeline already uses
            // (see its `seenKeys = allTastes.filter { it.rating == NOT_INTERESTED.value }...`).
            // The legacy seenRecommendationMangaKeys preference is no longer read here; it remains
            // populated only for old-backup restore compatibility (TasteRestorer.restoreSeenMangaKeys).
            val seenKeys: Set<SeenMangaKey> = allTastes
                .asSequence()
                .filter { it.rating == tachiyomi.domain.taste.model.MangaRating.NOT_INTERESTED.value }
                .map { SeenMangaKey(it.source, it.url) }
                .toSet()
            val tasteByKey: Map<MangaTasteKey, MangaTaste> = allTastes.associateBy { MangaTasteKey(it.source, it.url) }
            val visibility = sourcePreferences.recommendationRatedMangaVisibility().get()
            val hideKnownManga = sourcePreferences.recommendationHideKnownManga().get()
            // Same shared supported-value
            // resolution For You uses, so this screen and For You can never disagree about the
            // active threshold (and so it feeds the visibility fingerprint below as a legitimate value).
            val minChapterCount = RecommendationMinChapterCountPolicy.resolve(
                sourcePreferences.recommendationMinChapterCount().get(),
            )
            // KMK <--

            // KMK v0.8.6: single fingerprint of every recommendation-affecting input that is NOT
            // already part of GroupPreviewCache.Key's seed/source/language/budget fields — reviewer
            // finding: the cache key must invalidate on ALL of these, not just group/source/language/
            // budget. Computed once per load (not per row) since none of it is row-specific. See
            // GroupPreviewVisibilityFingerprint for the exact fields covered and why, and
            // GroupPreviewVisibilityFingerprintTest for the "changed input -> different fingerprint"
            // proof that does not require constructing this screen model.
            val groupPreviewVisibilityFingerprint = GroupPreviewVisibilityFingerprint.build(
                effectiveDisabledSourceIds = effectiveDisabledSourceIds,
                storedSourceOrder = storedSourceOrder,
                dislikedSourceRaw = dislikedSourceRaw,
                qualityDislikedSourceRaw = qualityDislikedSourceRaw,
                seenKeys = seenKeys,
                tasteByKey = tasteByKey,
                visibility = visibility,
                hideKnownManga = hideKnownManga,
                minChapterCount = minChapterCount,
            )

            // Every provider in the load shares the same search inputs and preview budget.
            val previewInputs = groupSeed?.let { seed ->
                val saving = dataSavingActive()
                val language = RecommendationSourceFilter
                    .normalizeLanguages(sourcePreferences.recommendationSourceLanguages().get())
                    .sorted()
                    .joinToString(",")
                val budget = GroupPreviewBudgetPolicy.previewCandidateBudget(
                    sourcePreferences.groupPreviewResultBudget().get(),
                )
                withContext(Dispatchers.Default) {
                    val members = seed.memberKeys.sortedWith(compareBy({ it.first }, { it.second }))
                    val normalizedSeed = listOf(
                        seed.seedTags,
                        seed.titles,
                        sourceManga?.source,
                        sourceManga?.url,
                        sourceManga?.title,
                        sourceManga?.genre,
                        aliasMap.toSortedMap(),
                        members,
                        saving,
                    ).toString()
                    GroupPreviewCache.Inputs(
                        groupFingerprint = seed.groupId ?: members.joinToString("|"),
                        language = language,
                        normalizedSeed = normalizedSeed,
                        visibilityFingerprint = groupPreviewVisibilityFingerprint,
                        previewBudget = budget,
                    )
                }
            }

            recommendationSources.map { recSource ->
                async {
                    if (state.value.items[recSource] !is RecommendationItemResult.Loading) {
                        return@async
                    }

                    // KMK v0.8.6: GROUP_PREVIEW rows are bounded to GroupPreviewLoadCoordinator's
                    // concurrent-operation limit and per-row timeout; single-manga/merged rows are
                    // unaffected (isGroupPreview == false skips both, and never touches the cache).
                    val isGroupPreview = groupSeed != null
                    val rowStartMs = System.currentTimeMillis()

                    // KMK v0.8.6: GROUP_PREVIEW cache lookup, keyed per plan section 10. Never
                    // consulted for single-manga/merged rows. A hit skips the source call entirely.
                    val cacheKey = previewInputs?.let { GroupPreviewCache.Key(it, recSource.providerKey.itemKey) }
                    val cachedResult = cacheKey?.let { GroupPreviewCache.get(it) }
                    if (cachedResult != null) {
                        logcat(LogPriority.DEBUG, tag = TAG) {
                            "GROUP_PREVIEW cache HIT count=${cachedResult.mangas.size}"
                        }
                        if (isActive && generationGuard.isCurrent(myGeneration)) {
                            (recSource as? CrossExtensionGenreSearchSource)?.restoreBrowseSearch(
                                cachedResult.textQuery,
                                cachedResult.filtersJson,
                            )
                            updateItem(recSource, RecommendationItemResult.Success(cachedResult.mangas))
                        }
                        return@async
                    } else if (cacheKey != null) {
                        logcat(LogPriority.DEBUG, tag = TAG) { "GROUP_PREVIEW cache MISS" }
                    }

                    try {
                        val page = if (isGroupPreview) {
                            groupPreviewCoordinator.runBounded {
                                withContext(coroutineDispatcher) {
                                    recSource.requestNextPage(1)
                                }
                            } ?: run {
                                logcat(LogPriority.WARN, tag = TAG) {
                                    "GROUP_PREVIEW timeout elapsedMs=${System.currentTimeMillis() - rowStartMs}"
                                }
                                if (isActive && generationGuard.isCurrent(myGeneration)) {
                                    updateItem(
                                        recSource,
                                        RecommendationItemResult.Error(
                                            java.util.concurrent.TimeoutException("Timed out after ${GroupPreviewLoadCoordinator.DEFAULT_TIMEOUT_MS}ms"),
                                        ),
                                    )
                                }
                                return@async
                            }
                        } else {
                            withContext(coroutineDispatcher) {
                                recSource.requestNextPage(1)
                            }
                        }

                        val recSourceId = recSource.associatedSourceId
                        val titles = if (recSourceId != null) {
                            // If the recommendation is associated with a source, resolve it
                            page.mangas.map { it.toDomainManga(recSourceId) }
                                .let { networkToLocalManga(it) }
                        } else {
                            // Otherwise, skip this step. The user will be prompted to choose a source via SmartSearch
                            page.mangas.map { it.toDomainManga(RECOMMENDS_SOURCE) }
                        }
                            .distinctBy { it.url }
                            // KMK --> v0.7.44 Phase E: group candidates now go through the full
                            // shared RecommendationCandidateVisibilityPolicy (seed member, favorite,
                            // rated, seen/not-interested, known, min-chapter) instead of only
                            // excluding seed members and exact Seen. known-id/chapter-count lookups
                            // are batched once per row, not per candidate.
                            .let { list ->
                                val seed = groupSeed
                                if (seed != null) {
                                    val knownIds = if (hideKnownManga) {
                                        try {
                                            getKnownMangaIds.await(list.map { it.id })
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            emptySet()
                                        }
                                    } else {
                                        emptySet()
                                    }
                                    val chapterCounts = if (minChapterCount > 0) {
                                        try {
                                            // KMK v0.8.25: counts For You already checked count here too
                                            chapterCountChecker.knownCounts(list.map { it.id }, getChapterCounts.await(list.map { it.id }))
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            emptyMap()
                                        }
                                    } else {
                                        emptyMap()
                                    }
                                    list.filter { candidate ->
                                        RecommendationCandidateVisibilityPolicy.evaluate(
                                            manga = candidate,
                                            tasteByKey = tasteByKey,
                                            visibility = visibility,
                                            seenKeys = seenKeys,
                                            knownIds = knownIds,
                                            minChapterCount = minChapterCount,
                                            chapterCounts = chapterCounts,
                                            seedMemberKeys = seed.memberKeys,
                                        ) == CandidateVisibility.VISIBLE
                                    }
                                } else {
                                    list
                                }
                            }
                            // KMK <--
                            // KMK -->
                            // Compute frequency only after visibility exclusions, before truncation.
                            .let { list ->
                                if (profile == null) list else withContext(Dispatchers.Default) { profile.rank(list) }
                            }
                        // KMK <--

                        // KMK v0.8.6: truncate to the configured GROUP_PREVIEW initial budget only —
                        // applied last, after fetch/dedupe/visibility/scoring, per plan section 5.
                        // Full paging (opening the source row) is unaffected; single-manga rows never
                        // truncate here (isGroupPreview == false).
                        val budgeted = previewInputs?.let { titles.take(it.previewBudget) } ?: titles

                        // KMK v0.8.6: populate the GROUP_PREVIEW cache with the final, normalized,
                        // already-budgeted result. Never touched for single-manga/merged rows.
                        if (cacheKey != null && isActive && generationGuard.isCurrent(myGeneration)) {
                            val extensionSearch = recSource as? CrossExtensionGenreSearchSource
                            GroupPreviewCache.put(
                                cacheKey,
                                GroupPreviewCache.Result(
                                    mangas = budgeted,
                                    textQuery = extensionSearch?.cachedTextQuery.orEmpty(),
                                    filtersJson = extensionSearch?.cachedFiltersJson,
                                ),
                            )
                        }

                        logcat(LogPriority.DEBUG, tag = TAG) {
                            "GROUP_PREVIEW completed rawCount=${titles.size} finalCount=${budgeted.size} elapsedMs=${System.currentTimeMillis() - rowStartMs}"
                        }

                        if (isActive && generationGuard.isCurrent(myGeneration)) {
                            updateItem(recSource, RecommendationItemResult.Success(budgeted))
                        }
                    } catch (e: CancellationException) {
                        // KMK v0.8.6: never render cancellation as a row error; always propagate so
                        // structured concurrency (leaving the screen, a new load) can observe it.
                        logcat(LogPriority.DEBUG, tag = TAG) { "GROUP_PREVIEW cancelled" }
                        throw e
                    } catch (e: Throwable) {
                        // KMK v0.8.6: fatal VM errors (OutOfMemoryError, StackOverflowError, etc.) are
                        // never treated as an ordinary recoverable source error.
                        // KMK v0.8.10-fix2: narrowed from "every Error is fatal" to "every Error
                        // except a recoverable LinkageError (broken/incompatible extension) is fatal"
                        // -- confirmed NoClassDefFoundError/okhttp3.zstd.Zstd root cause this fixes.
                        // KMK v0.8.10-fix4: this call site wraps recSource.requestNextPage(1), a
                        // polymorphic call across several RecommendationPagingSource/PagingSource
                        // implementations (CrossExtensionGenreSearchSource, RecommendationPagingSource
                        // backed by data-module SourcePagingSource, StaticResultPagingSource, etc), not
                        // a single raw Source method -- so it cannot be wrapped in SourceRuntime.run()
                        // itself; each of those implementations already routes its own direct Source
                        // calls through SourceRuntime.run() (app-module) or the shared core:common
                        // classifier (data-module, which cannot depend on app's SourceRuntime object).
                        // This outer catch now calls the same shared core:common classifier functions
                        // directly instead of going through the RecommendationErrorClassifier
                        // indirection, per the fix4 plan's instruction to prefer direct SourceRuntime/
                        // classifier usage over delegation at call sites where feasible.
                        val cause = e.unwrapSourceRuntimeCause()
                        if (cause is NoResultsException) {
                            if (isActive && generationGuard.isCurrent(myGeneration)) {
                                updateItem(recSource, RecommendationItemResult.Success(emptyList()))
                            }
                            return@async
                        }
                        if (!cause.isRecoverableSourceRuntimeFailure()) throw e
                        logcat(LogPriority.WARN, tag = TAG) {
                            "GROUP_PREVIEW error elapsedMs=${System.currentTimeMillis() - rowStartMs}"
                        }
                        if (isActive && generationGuard.isCurrent(myGeneration)) {
                            updateItem(recSource, RecommendationItemResult.Error(e))
                        }
                    }
                }
            }.awaitAll()
            val completedRows = state.value.items
            val aspectIndex = if (profile == null) {
                emptyMap()
            } else {
                withContext(Dispatchers.Default) {
                    profile.aspectIndex(
                        completedRows.values.asSequence()
                            .filterIsInstance<RecommendationItemResult.Success>()
                            .flatMap { it.result.asSequence() },
                    )
                }
            }
            mutableState.update {
                it.copy(loadFinished = true, aspectLabels = profile?.labels.orEmpty(), aspectIndex = aspectIndex)
            }

            // KMK v0.8.25: as on For You, check the chapter counts the rows do not know yet and take out what is too short
            if (minChapterCount > 0 && isActive && generationGuard.isCurrent(myGeneration)) {
                removeTooShort(minChapterCount) { generationGuard.isCurrent(myGeneration) }
            }

            // KMK v0.8.6: total-elapsed and max-observed-concurrency diagnostics for this load.
            logcat(LogPriority.DEBUG, tag = TAG) {
                "load complete generation=$myGeneration groupPreview=${recommendationSources.size} " +
                    "totalElapsedMs=${System.currentTimeMillis() - loadStartMs} " +
                    "maxObservedConcurrency=${groupPreviewCoordinator.observedMaxConcurrency()}"
            }
        }
    }

    private suspend fun <T> resolveSeed(read: suspend () -> T?): T? = try {
        read().also { seed ->
            if (seed == null) mutableState.update { it.copy(seedProblem = SeedProblem.Missing) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        mutableState.update { it.copy(seedProblem = SeedProblem.ReadFailed) }
        null
    }

    @Composable
    fun getManga(initialManga: Manga): androidx.compose.runtime.State<Manga> {
        return produceState(initialValue = initialManga) {
            getManga.subscribe(initialManga.url, initialManga.source)
                .filterNotNull()
                .collectLatest { manga ->
                    value = manga
                }
        }
    }

    private val chapterCountChecker by lazy { RecommendationChapterCountChecker() }

    private suspend fun removeTooShort(minChapterCount: Int, stillCurrent: () -> Boolean) {
        val rows = state.value.items.values.mapNotNull { (it as? RecommendationItemResult.Success)?.result }
        val local = try {
            getChapterCounts.await(rows.flatten().map { it.id }.filter { it > 0 })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
        val dataSaving = dataSavingActive()
        val limit = if (dataSaving) ForYouChapterCountCheck.MAX_CHECKS_PER_REFRESH else ForYouChapterCountCheck.MAX_CHECKS_ALL_SHOWN
        chapterCountChecker.checkShown(rows, local, limit) { counts ->
            val tooShort = counts.filterValues { it < minChapterCount }.keys
            if (tooShort.isEmpty()) return@checkShown
            mutableState.update { current ->
                if (!stillCurrent()) return@update current
                current.copy(
                    items = current.items.mutate { map ->
                        map.entries.toList().forEach { (source, result) ->
                            if (result is RecommendationItemResult.Success && result.result.any { it.id in tooShort }) {
                                map[source] = result.copy(result = result.result.filterNot { it.id in tooShort })
                            }
                        }
                    },
                )
            }
        }
    }

    private fun updateItems(items: PersistentMap<RecommendationPagingSource, RecommendationItemResult>) {
        mutableState.update {
            it.copy(
                items = items
                    .entries
                    .sortedWith(compareBy(sortComparator(items)) { it.key })
                    .associate { it.toPair() }
                    .toPersistentMap(),
            )
        }
    }

    private fun updateItem(source: RecommendationPagingSource, result: RecommendationItemResult) {
        // KMK -->
        // Read the items inside update {} so results finishing at the same time don't overwrite
        // each other and leave a source loading forever (mihonapp/mihon#4037)
        mutableState.update { currentState ->
            val newItems = currentState.items.mutate {
                it[source] = result
            }
            currentState.copy(
                items = newItems
                    .entries
                    .sortedWith(compareBy(sortComparator(newItems)) { it.key })
                    .associate { it.toPair() }
                    .toPersistentMap(),
            )
        }
        // KMK <--
    }

    fun selectAspect(aspect: String?) {
        mutableState.update { it.copy(selectedAspect = aspect) }
    }

    enum class SeedProblem { Missing, ReadFailed }

    @Immutable
    data class State(
        val title: String? = null,
        val items: PersistentMap<RecommendationPagingSource, RecommendationItemResult> = persistentMapOf(),
        // KMK --> v0.7.43: local manga id of the resolved primary manga (single-manga or group primary)
        val primaryMangaId: Long? = null,
        val seedProblem: SeedProblem? = null,
        val loadFinished: Boolean = false,
        val aspectLabels: Map<String, String> = emptyMap(),
        val aspectIndex: Map<String, String> = emptyMap(),
        val selectedAspect: String? = null,
        // KMK <--
    ) {
        val progress: Int = items.count { it.value !is RecommendationItemResult.Loading }
        val total: Int = items.size
        // Derive the view from current eligible rows, including late chapter removals.
        val availableAspects = if (loadFinished && aspectLabels.isNotEmpty()) {
            val present = items.values.asSequence()
                .filterIsInstance<RecommendationItemResult.Success>()
                .flatMap { it.result.asSequence() }
                .flatMap { it.genre.orEmpty().asSequence() }
                .mapNotNull { aspectIndex[it] }
                .toSet()
            aspectLabels.filterKeys { it in present || it == selectedAspect }
        } else {
            emptyMap()
        }

        val filteredItems = if (selectedAspect == null) {
            items
        } else {
            items.mapValues { (_, result) ->
                if (result is RecommendationItemResult.Success) {
                    result.copy(
                        result = result.result.filter { manga ->
                            manga.genre.orEmpty().any { aspectIndex[it] == selectedAspect }
                        },
                    )
                } else {
                    result
                }
            }.filterValues { it !is RecommendationItemResult.Success || !it.isEmpty }.toImmutableMap()
        }
        val hasNoResults: Boolean = loadFinished && filteredItems.values.all {
            it is RecommendationItemResult.Success && it.isEmpty
        }
    }
}

sealed interface RecommendationItemResult {
    data object Loading : RecommendationItemResult

    data class Error(
        val throwable: Throwable,
    ) : RecommendationItemResult

    data class Success(
        val result: List<Manga>,
    ) : RecommendationItemResult {
        val isEmpty: Boolean
            get() = result.isEmpty()
    }

    fun isVisible(onlyShowHasResults: Boolean): Boolean {
        return !onlyShowHasResults || (this is Success && !this.isEmpty)
    }
}
