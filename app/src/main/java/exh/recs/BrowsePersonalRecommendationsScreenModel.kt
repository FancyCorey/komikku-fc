package exh.recs

// KMK -->
import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceRuntime
import eu.kanade.tachiyomi.source.SourceRuntimeOperation
import eu.kanade.tachiyomi.source.getOrThrowSourceRuntimeException
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.rethrowIfFatal
import eu.kanade.tachiyomi.util.export.SafArtifactOutcome
import eu.kanade.tachiyomi.util.export.SafExportCoordinator
import eu.kanade.tachiyomi.util.system.DeviceUtil
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.toast
import exh.recs.evaluation.SourceAutoRecheckPolicy
import exh.recs.links.AutomaticExactNameGroupJoin
import exh.recs.links.FOR_YOU_AUTO_GROUP_LIMIT
import exh.recs.matching.ConfirmedGroupLocalTrackingPropagator
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.memory.RecommendationCandidateMemoryEntry
import exh.recs.memory.RecommendationCandidateMemoryRanker
import exh.recs.memory.RecommendationCandidateMemoryStore
import exh.recs.memory.RecommendationDiscoveryPlanner
import exh.recs.memory.RecommendationDiscoveryProgressStore
import exh.recs.memory.RecommendationRetryClassifier
import exh.recs.settings.RecommendationForYouPreviewManga
import exh.recs.settings.RecommendationForYouPreviewRow
import exh.recs.settings.RecommendationForYouPreviewRowType
import exh.recs.settings.RecommendationForYouPreviewSnapshot
import exh.recs.settings.RecommendationForYouPreviewSnapshotStore
import exh.recs.share.RecommendationBundleExporter
import exh.recs.sources.GenreFilterMapper
import exh.util.EvaluationModeFormatter
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.domain.manga.model.toDomainManga
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.ClearRecommendationCache
import tachiyomi.domain.taste.interactor.GetChapterCountsByMangaIds
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetDisabledRecommendationSources
import tachiyomi.domain.taste.interactor.GetKnownRecommendationMangaIds
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.GetRecommendationCache
import tachiyomi.domain.taste.interactor.GetRecommendationCandidateMemory
import tachiyomi.domain.taste.interactor.GetRecommendationDiscoveryProgress
import tachiyomi.domain.taste.interactor.GetTagAliases
import tachiyomi.domain.taste.interactor.GetTasteProfile
import tachiyomi.domain.taste.interactor.PruneRecommendationCandidateMemory
import tachiyomi.domain.taste.interactor.UpsertRecommendationCache
import tachiyomi.domain.taste.interactor.UpsertRecommendationCandidateMemory
import tachiyomi.domain.taste.interactor.UpsertRecommendationDiscoveryProgress
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.MangaTasteClearReceipt
import tachiyomi.domain.taste.model.RatedMangaVisibility
import tachiyomi.domain.taste.model.RecommendationCacheEntry
import tachiyomi.domain.taste.model.RecommendationDiscoveryProgress
import tachiyomi.domain.taste.model.TasteProfile
import tachiyomi.domain.taste.model.normalizeTag
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import xyz.nulldev.ts.api.http.serializer.FilterSerializer
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import tachiyomi.core.common.i18n.stringResource as contextStringResource

data class PersonalRecommendation(
    val manga: Manga,
    val score: Double,
    val matchedGroups: List<String>,
    /**
     * Which discovery lane produced this candidate. Carried all the way through the merge so the
     * personalized-majority invariant can be asserted on the **final displayed list**, not merely on
     * the input quota arithmetic. Defaults to [RecommendationDiscoveryLane.PERSONALIZED] so every
     * pre-existing construction site keeps its exact previous meaning.
     */
    val lane: RecommendationDiscoveryLane = RecommendationDiscoveryLane.PERSONALIZED,
    // KMK <--
    // KMK v0.8.24: a looser match (see ForYouLooserMatchPolicy); never part of Top Picks
    val looser: Boolean = false,
    val scoreSnapshot: ForYouScoreSnapshot? = null,
    val sourcePlacement: ForYouSourcePlacement? = null,
    val topPicksPlacement: ForYouTopPicksPlacement? = null,
)

data class ForYouTopPicksPlacement(val occurrenceBonus: Double, val boostedSourceBonus: Double)

private fun CombinedPicksAccumulator.rankForDisplay(
    boosted: Set<Long>,
    cap: Int,
    // KMK
    liked: Set<Long> = emptySet(),
): List<PersonalRecommendation> =
    rankWithPlacement(boosted, cap, liked).map { placement ->
        placement.recommendation.copy(
            topPicksPlacement = ForYouTopPicksPlacement(placement.occurrenceBonus, placement.boostedSourceBonus),
        )
    }

data class ForYouVersionSeparations(
    private val rejected: Set<CrossSourceIdentityPair> = emptySet(),
    private val groupByManga: Map<CrossSourceRecordKey, String> = emptyMap(),
    private val keptApart: Map<String, Set<String>> = emptyMap(),
    private val metadataMergingAllowed: Boolean = true,
) {
    internal fun canMerge(left: Manga, right: Manga): Boolean {
        if (!metadataMergingAllowed) return false
        if (rejected.isEmpty() && keptApart.isEmpty()) return true
        val first = CrossSourceRecordKey(left.source, left.url)
        val second = CrossSourceRecordKey(right.source, right.url)
        if (CrossSourceIdentityDecisionPolicy.canonicalPair(first, second) in rejected) return false
        val leftGroup = groupByManga[first] ?: return true
        val rightGroup = groupByManga[second] ?: return true
        return rightGroup !in keptApart[leftGroup].orEmpty()
    }
}

sealed interface PersonalRecommendationResult {
    data object Loading : PersonalRecommendationResult
    data class Error(val throwable: Throwable) : PersonalRecommendationResult
    data class Success(val result: List<PersonalRecommendation>) : PersonalRecommendationResult {
        val isEmpty: Boolean get() = result.isEmpty()

        // KMK v0.8.24: every item in this row is a looser match
        val isLooser: Boolean get() = result.isNotEmpty() && result.all { it.looser }

        // KMK v0.8.25: which exploration lanes put cards into this row, so the row can say so
        val hasBecauseLoved: Boolean get() = result.any { it.lane == RecommendationDiscoveryLane.BECAUSE_LOVED }
        val hasSomethingDifferent: Boolean get() = result.any { it.lane == RecommendationDiscoveryLane.SOMETHING_DIFFERENT }
        val reason: String? get() = result
            .flatMap { it.matchedGroups }
            .distinct()
            .take(4)
            .joinToString(", ")
            .ifBlank { null }
    }
}

/** Returns the source rows that currently expose the inline Retry action. */
internal fun retryableRecommendationSourceIds(
    items: Map<Long, PersonalRecommendationResult>,
): Set<Long> = items.asSequence()
    .filter { (_, result) -> result is PersonalRecommendationResult.Error }
    .map { (sourceId, _) -> sourceId }
    .toSet()

internal fun <T> selectRecommendationCandidates(
    sources: List<T>,
    retrySourceIds: Set<Long>?,
    maxAttempts: Int,
    sourceId: (T) -> Long,
): List<T> = if (retrySourceIds == null) {
    sources.take(maxAttempts)
} else {
    sources
        .filter { sourceId(it) in retrySourceIds }
        .distinctBy(sourceId)
}

data class RecommendationSearchContext(
    val textQuery: String,
    val topTags: List<String>,
    val filtersJson: String? = null,
    val restrictionsJson: String? = null,
)

internal fun serializeRecommendationFilters(
    filters: FilterList,
    serializer: FilterSerializer = FilterSerializer(),
): String? = runCatching { serializer.serialize(filters).toString() }.getOrNull()

internal class ForYouNestedVisit {
    private var pending = false

    fun leftHome() {
        pending = true
    }

    fun consumeReturn(): Boolean = pending.also { pending = false }
}

// Capture settings before the cache lookup. Child searches inherit this generation's inputs
// even if another screen edits preferences while a source or database call is suspended.
internal class ForYouSearchSettings(preferences: SourcePreferences, constrained: Boolean) :
    AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ForYouSearchSettings>

    val latest = preferences.recommendationLatestExplorationEnabled().get()
    val percent = preferences.recommendationLatestExplorationPercent().get()
    val effort = preferences.recommendationDiscoveryEffortLevel().get()
    val candidates = preferences.recommendationDiscoveryCandidateBudget().get()
    val exploration = preferences.recommendationExplorationEnabled().get()
    val looser = preferences.recommendationLooserMatches().get()
    val enrichment = preferences.recommendationEnrichmentCap().get()
    val exposureEnabled = preferences.recommendationExposureWindowEnabled().get()
    val exposureDays = RecommendationExposurePolicy.validateWindowDays(preferences.recommendationExposureWindowDays().get())
    val restSkipped = exposureEnabled && preferences.recommendationRestSkippedManga().get()
    val savingMode = ForYouDataSaving.resolve(preferences.recommendationDataSaving().get())
    val saving = ForYouDataSavingPolicy.isActive(savingMode, constrained)
}

private suspend fun searchSettings(): ForYouSearchSettings =
    checkNotNull(currentCoroutineContext()[ForYouSearchSettings])

// Include identities as well as aggregate weights. Two ratings can trade places without changing any tag.
// Without the connection, only the reader's own data-saving choice counts.
internal fun ForYouSearchSettings.forYouCacheInputs(
    tastes: List<MangaTaste>,
    visibility: RatedMangaVisibility,
    includeConnection: Boolean = true,
): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun add(value: Any) {
        digest.update(value.toString().toByteArray())
        digest.update(0.toByte())
    }
    add(visibility)
    add(latest)
    add(percent)
    add(effort)
    add(candidates)
    add(exploration)
    add(looser)
    add(enrichment)
    add(if (includeConnection) saving else savingMode)
    tastes.sortedWith(compareBy<MangaTaste> { it.source }.thenBy { it.url }).forEach {
        add(it.source)
        add(it.url)
        add(it.rating)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** Stable identity for a source manga — survives local manga_id changes across devices/paths. */
internal data class MangaTasteKey(val source: Long, val url: String)

/**
 * Returns true if the manga should be hidden from For You given the current visibility setting.
 * Favorite filtering is kept separate and handled at the call site.
 */
internal fun shouldHideForYou(
    manga: Manga,
    tasteByKey: Map<MangaTasteKey, MangaTaste>,
    visibility: RatedMangaVisibility,
): Boolean {
    val taste = tasteByKey[MangaTasteKey(manga.source, manga.url)] ?: return false
    return when (visibility) {
        RatedMangaVisibility.HIDE_ALL_RATED -> true
        RatedMangaVisibility.HIDE_DISLIKED_ONLY -> taste.rating == MangaRating.DISLIKE.value
        RatedMangaVisibility.SHOW_ALL_RATED -> false
    }
}

// KMK --> v0.7.41 follow-up: shared pure filter seam for live page-one and extra-page discovery
/**
 * Filters [candidates] down to those [CandidateVisibility.VISIBLE] under the shared
 * [RecommendationCandidateVisibilityPolicy]. Used by both the live page-one path and the extra-page
 * discovery path so a known/rated/seen/favorited/below-min-chapter candidate is excluded before
 * scoring, progress recording, or candidate-memory storage — not only at final merge time.
 */
internal fun filterVisibleCandidates(
    candidates: List<Manga>,
    tasteByKey: Map<MangaTasteKey, MangaTaste>,
    visibility: RatedMangaVisibility,
    seenKeys: Set<SeenMangaKey>,
    knownIds: Set<Long>,
    minChapterCount: Int,
    chapterCounts: Map<Long, Long>,
): List<Manga> = candidates.filter { manga ->
    RecommendationCandidateVisibilityPolicy.evaluate(
        manga = manga,
        tasteByKey = tasteByKey,
        visibility = visibility,
        seenKeys = seenKeys,
        knownIds = knownIds,
        minChapterCount = minChapterCount,
        chapterCounts = chapterCounts,
    ) == CandidateVisibility.VISIBLE
}

/** Reconciles retry-created Source instances without duplicating a source-id in the UI order. */
internal fun reconcileSourceOrder(
    current: PersistentList<Source>,
    incoming: List<Source>,
): PersistentList<Source> {
    val replacements = incoming.associateBy { it.id }
    val seen = mutableSetOf<Long>()
    val result = buildList {
        current.forEach { source ->
            val replacement = replacements[source.id] ?: source
            if (seen.add(replacement.id)) add(replacement)
        }
        incoming.forEach { source ->
            if (seen.add(source.id)) add(source)
        }
    }
    return result.toPersistentList()
}
// KMK <--

class BrowsePersonalRecommendationsScreenModel internal constructor(
    // KMK --> v0.7.25: connectivity check before starting For You queries
    private val context: Context = Injekt.get<Application>(),
    private val isOnline: () -> Boolean = { context.activeNetworkState().isOnline },
    private val hasConnection: () -> Boolean = isOnline,
    private val clock: () -> Long = System::currentTimeMillis,
    private val searchDispatcher: kotlinx.coroutines.CoroutineDispatcher =
        kotlinx.coroutines.Dispatchers.IO.limitedParallelism(5),
    // KMK v0.8.25: where [load] itself runs. The production tab passes a background dispatcher so the taste profile, the
    // per-title lookups and the source selection no longer run on the main thread while Browse is composing; null keeps the
    // screen scope's own dispatcher, which host tests rely on for deterministic scheduling.
    private val loadDispatcher: kotlinx.coroutines.CoroutineDispatcher? = null,
    private val isLowRamDevice: Boolean = DeviceUtil.isLowRamDevice(context),
    // Tests can construct the real
    // ScreenModel without starting the Android/network load before collaborators are ready.
    private val autoLoad: Boolean = true,
    // Keep debug-only fixture eligibility injectable for host tests that run under a non-debug
    // variant. Production callers retain the real build flag by default.
    private val isDebugBuild: Boolean = BuildConfig.DEBUG,
    private val naturalObservationSink: ((String) -> Unit)? = null,
    // How many times a failed source retries by itself in each refresh. Host tests that count requests pass 0.
    private val automaticRetryLimit: Int = ForYouAutomaticRetryPolicy.MAX_AUTOMATIC_RETRIES,
    // KMK <--
    private val getTasteProfile: GetTasteProfile = Injekt.get(),
    // KMK --> v0.8.24 recent-reading profile: explicit and nullable (the production tab passes it) so a
    // construction without it keeps the long-term profile only.
    private val getRecentReadingTagWeights: GetRecentReadingTagWeights? = null,
    // v0.8.24 data saving: whether the active connection is metered or slow. Defaults to false so a construction
    // without it behaves as before; the production tab passes the real reading.
    private val isNetworkConstrained: () -> Boolean = { false },
    // v0.8.24 automatic check results acting on For You: explicit and nullable (the production tab passes it).
    private val getSourceRecommendationFit: tachiyomi.domain.taste.interactor.GetSourceRecommendationFit? = null,
    sourceOrderQuality: Flow<Map<Long, Double>> = flowOf(emptyMap()),
    private val readInstalledSourceIdentities: () -> Map<Long, SourceAutoRecheckPolicy.InstalledSourceIdentity> = {
        val extensions = Injekt.get<eu.kanade.tachiyomi.extension.ExtensionManager>().installedExtensionsFlow.value
        SourceAutoRecheckPolicy.installedSourceIdentities(extensions)
    },
    // KMK <--
    private val getTagAliases: GetTagAliases = Injekt.get(),
    private val getDisabledSources: GetDisabledRecommendationSources = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val filterSerializer: FilterSerializer = FilterSerializer(),
    private val networkToLocalManga: NetworkToLocalManga = Injekt.get(),
    private val getMangaInteractor: GetManga = Injekt.get(),
    private val getMangaTaste: GetMangaTaste = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val getRecommendationCache: GetRecommendationCache = Injekt.get(),
    private val upsertRecommendationCache: UpsertRecommendationCache = Injekt.get(),
    private val clearRecommendationCache: ClearRecommendationCache = Injekt.get(),
    private val getKnownMangaIds: GetKnownRecommendationMangaIds = Injekt.get(),
    // KMK --> v0.7.26: chapter count lookup for minimum-chapter filter
    private val getChapterCounts: GetChapterCountsByMangaIds = Injekt.get(),
    // KMK <--
    // KMK --> v0.7.38: For You candidate discovery memory
    private val getMemory: GetRecommendationCandidateMemory = Injekt.get(),
    private val upsertMemory: UpsertRecommendationCandidateMemory = Injekt.get(),
    private val pruneMemory: PruneRecommendationCandidateMemory = Injekt.get(),
    // KMK <--
    // KMK --> v0.7.39: For You rolling discovery progress
    private val getDiscoveryProgress: GetRecommendationDiscoveryProgress = Injekt.get(),
    private val upsertDiscoveryProgress: UpsertRecommendationDiscoveryProgress = Injekt.get(),
    // KMK <--
    // KMK --> v0.8.16: For You long-press selection bulk actions
    private val setMangaTasteBatch: tachiyomi.domain.taste.interactor.SetMangaTasteBatch = Injekt.get(),
    // KMK v0.8.17-fix1: Clear Rating for For You selection, same interactor manga detail already uses.
    private val clearMangaTaste: tachiyomi.domain.taste.interactor.ClearMangaTaste = Injekt.get(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val confirmedMangaGroupTargets: ConfirmedMangaGroupTargets = Injekt.get(),
    private val confirmedGroupLocalTrackingPropagator: ConfirmedGroupLocalTrackingPropagator =
        ConfirmedGroupLocalTrackingPropagator(localTrackerRepository),
    // KMK <--
    // batched tracker lookup so a tracked title is
    // genuinely exempt from the exposure penalty. Fails open (see resolveTrackedExposureKeys).
    private val getTracks: tachiyomi.domain.track.interactor.GetTracks = Injekt.get(),
    // Local-only For You exposure
    // history (soft display reordering only -- see RecommendationExposureRepository KDoc)
    private val getRecommendationExposure: tachiyomi.domain.taste.interactor.GetRecommendationExposure = Injekt.get(),
    private val recordRecommendationExposure: tachiyomi.domain.taste.interactor.RecordRecommendationExposure = Injekt.get(),
    private val pruneRecommendationExposure: tachiyomi.domain.taste.interactor.PruneRecommendationExposure = Injekt.get(),
    private val exactNameJoin: Lazy<AutomaticExactNameGroupJoin> = lazy { AutomaticExactNameGroupJoin() },
) : StateScreenModel<BrowsePersonalRecommendationsScreenModel.State>(State()) {
    // Keep all source fetches in the refresh under one device-aware aggregate limit. The caller's
    // dispatcher remains injectable for host tests; only its effective parallelism changes.
    private val effectiveSearchDispatcher = searchDispatcher.limitedParallelism(
        RecommendationEffectiveResourcePolicy.sourceConcurrency(isLowRamDevice),
    )

    // All downstream source work, including SourceRuntime and enrichment, must share the effective
    // device-aware limit. Passing the raw constructor dispatcher here would bypass the low-RAM cap
    // whenever a nested owner switches context for its own I/O.
    private val coroutineDispatcher = effectiveSearchDispatcher

    // screenModelScope-owned, not Composable-`remember`-owned.
    internal var pendingExportSource: Source? = null
    internal var pendingExportIsTopPicks: Boolean = false
    internal var exportInputSnapshot: BrowsePersonalRecommendationsScreenModel.State? = null
    val exportCoordinator = SafExportCoordinator()

    // [snapshot],
    // [targetSource], and [isTopPicks] are all captured by the caller (personalRecommendationsTab) at
    // the moment the export is requested, before the picker opens.
    fun exportRecommendationBundle(
        context: Context,
        operationId: String,
        uri: android.net.Uri,
        snapshot: State?,
        targetSource: Source?,
        isTopPicks: Boolean,
    ): Boolean {
        if (!exportCoordinator.registerUri(operationId, uri)) return false
        screenModelScope.launch {
            val outcome = exportCoordinator.performWrite(operationId) {
                if (snapshot == null) {
                    SafArtifactOutcome.PARTIAL_OR_EMPTY
                } else {
                    val exporter = RecommendationBundleExporter()
                    val bundle = when {
                        isTopPicks -> {
                            val detail = snapshot.combinedDetailResult as? PersonalRecommendationResult.Success
                            if (detail == null || detail.result.isEmpty()) {
                                null
                            } else {
                                exporter.buildTopPicksBundle(detail.result, KmkRecsReleaseNotes.VERSION_NAME)
                            }
                        }
                        targetSource != null -> {
                            val result = snapshot.items[targetSource] as? PersonalRecommendationResult.Success
                            if (result == null || result.result.isEmpty()) {
                                null
                            } else {
                                exporter.buildSourceRowBundle(
                                    targetSource.name,
                                    targetSource.lang,
                                    result.result,
                                    KmkRecsReleaseNotes.VERSION_NAME,
                                )
                            }
                        }
                        else -> null
                    }
                    if (bundle == null) {
                        SafArtifactOutcome.PARTIAL_OR_EMPTY
                    } else {
                        exporter.writeToUri(context, uri, bundle).fold(
                            onSuccess = { SafArtifactOutcome.SUCCESS },
                            onFailure = { SafArtifactOutcome.FAILED },
                        )
                    }
                }
            }
            withUIContext {
                when (outcome) {
                    SafArtifactOutcome.SUCCESS -> context.toast(KMR.strings.rec_bundle_export_success)
                    SafArtifactOutcome.FAILED -> context.toast(KMR.strings.rec_bundle_export_failure)
                    SafArtifactOutcome.PARTIAL_OR_EMPTY -> context.toast(KMR.strings.rec_bundle_export_empty)
                    SafArtifactOutcome.CANCELLED -> Unit
                    SafArtifactOutcome.IN_PROGRESS -> Unit
                    SafArtifactOutcome.UNRESOLVED -> Unit
                }
            }
        }
        return true
    }

    private var searchJob: Job? = null
    /**
     * The reader's own choices behind the feed: ratings, tags, groups kept apart, settings and installed sources. Coming back
     * from another screen builds the page again only when one of these changed. Reading, the connection, the automatic source
     * order and a source that failed are left out on purpose; none of them is a reason to replace what is on the page.
     */
    private data class FeedInputs(
        val choices: String,
        val focus: RecommendationFocusPolicy.FocusCriteria,
        val sources: List<Long>,
        val sourceTastes: Set<String>,
        val installed: Map<Long, SourceAutoRecheckPolicy.InstalledSourceIdentity>?,
        val separations: ForYouVersionSeparations,
        val display: List<Any>,
    )

    private data class FeedSnapshot(val inputs: FeedInputs, val capturedAt: Long)

    @Volatile private var recentFeed: FeedSnapshot? = null
    private var inputsCheck: Job? = null
    private var loadJob: Job? = null
    private val loadLaunchLock = Any()
    private var disposed = false

    // KMK: automatic retries used in the current refresh, per source; guarded by loadLaunchLock
    private val retryWindows by lazy { ForYouRetryWindow(sourcePreferences.forYouRetryWindows()) }
    private var automaticRetryJob: Job? = null
    private val naturalObservation = ForYouRefreshTelemetry.naturalSession(
        enabled = ::naturalObservationEnabled,
        maxCacheContexts = MAX_SOURCE_ATTEMPTS,
        clock = clock,
        sink = naturalObservationSink,
    )

    private fun naturalObservationEnabled(): Boolean =
        ForYouDebugFixture.resolveMode(
            fixtureBuildEnabled = isDebugBuild || BuildConfig.KMK_BENCHMARK_FIXTURE,
            preferenceValue = sourcePreferences.forYouFixtureMode().get(),
        ) == ForYouDebugFixtureMode.OFF && exh.util.DeveloperOptionsGatePolicy.canExposeDiagnostics(
            sourcePreferences.developerOptionsEnabled().get(),
            sourcePreferences.evaluationMode().get(),
        )

    override fun onDispose() {
        synchronized(loadLaunchLock) {
            disposed = true
            returnCheck?.cancel()
            loadJob?.cancel()
            searchJob?.cancel()
            automaticRetryJob?.cancel()
            // The model has no remaining consumers; disposal only clears its last retry indicators.
            mutableState.value = mutableState.value.settled()
        }
        naturalObservation.close()
    }
    private val enricher = RecommendationCandidateEnricher(networkToLocalManga, coroutineDispatcher)
    // KMK --> v0.7.38: candidate discovery memory helpers
    private val memoryStore = RecommendationCandidateMemoryStore(getMemory, upsertMemory, pruneMemory)
    // KMK <--
    // KMK --> v0.7.39: rolling discovery progress helpers
    private val progressStore = RecommendationDiscoveryProgressStore(getDiscoveryProgress, upsertDiscoveryProgress)
    // KMK <--

    // Top Picks accumulator — guarded by accumulatorLock for concurrent source updates
    private val accumulatorLock = Any()
    private val combinedAccumulator = CombinedPicksAccumulator { left, right ->
        mutableState.value.versionSeparations.canMerge(left, right)
    }

    /**
     * Rejects late results from a superseded refresh before they can mutate the shared accumulator
     * or the rendered source map. Cancellation is cooperative, so an HTTP/enrichment completion can
     * still reach [updateItem] after a newer refresh has started.
     */
    private val activeRefreshGeneration = java.util.concurrent.atomic.AtomicLong(-1L)

    @Volatile private var currentBoostedSourceIds: Set<Long> = emptySet()

    // KMK: installed sources the reader liked; they earn half the Top Picks bonus
    @Volatile private var currentLikedSourceIds: Set<Long> = emptySet()

    // KMK v0.8.25: ratings and tags for the exploration lanes, read once per refresh
    private val getExplorationInputs: tachiyomi.domain.taste.interactor.GetExplorationInputs by lazy {
        tachiyomi.domain.taste.interactor.GetExplorationInputs(Injekt.get(), Injekt.get())
    }

    /** Refresh-owned budget state; never shared by overlapping or superseded refreshes. */
    private data class LatestExplorationBudgetState(
        val limit: Int,
        val attemptsUsed: java.util.concurrent.atomic.AtomicInteger =
            java.util.concurrent.atomic.AtomicInteger(0),
        // KMK v0.8.25: the refresh's exploration searches ("because you loved", "something different"), claimed in order
        val exploration: RecommendationExplorationPlanner.Plan = RecommendationExplorationPlanner.Plan.NONE,
        val explorationAttemptsUsed: java.util.concurrent.atomic.AtomicInteger =
            java.util.concurrent.atomic.AtomicInteger(0),
    )
    // KMK <--

    /**
     * One wall-clock reading per refresh, used by every exposure-reranking comparison this refresh
     * makes -- deterministic ordering requires a single `now`, never a fresh read per source/card.
     */
    @Volatile private var currentRefreshTimestamp: Long = 0L

    /** Cards already recorded for one feed load (an automatic retry continues its parent's load). */
    private var exposureBatchGeneration = -1L
    private var exposedKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<Pair<Long, String>>()
    // KMK <--

    private val mutableShowBroaderResults = MutableStateFlow(false)
    internal val showBroaderResults = mutableShowBroaderResults.asStateFlow()

    private val hiddenManga by lazy { ForYouHiddenManga(sourcePreferences.forYouHiddenManga()) }
    private val sourceRetryHistory by lazy { ForYouSourceRetryHistory(sourcePreferences.forYouSourceRetryHistory()) }

    /** Outcome returned by [searchSource] — carries result, status, and strategy for the caller. */
    private data class SourceSearchOutcome(
        val source: Source,
        val result: PersonalRecommendationResult,
        val successfulStrategy: RecommendationQueryStrategyType?,
        val status: RecommendationSourceRunStatus,
        val isUseful: Boolean,
        val observation: List<ForYouNaturalRequestObservation.Contribution> = emptyList(),
        val fromCache: Boolean = false,
    )

    init {
        // KMK v0.8.25: debug-only start-up stage trace; see ForYouStartupTrace
        ForYouStartupTrace.mark("model_created")
        screenModelScope.launch {
            combine(
                sourcePreferences.recommendationSourceOrder().changes(),
                sourcePreferences.recommendationSourceAutoArrange().changes(),
                sourcePreferences.recommendationPinnedSourceIds().changes(),
            ) { _, _, _ -> sourcePreferences.recommendationSourcePriority() }
                .collect { priority ->
                    val order = RecommendationSourceOrdering.parse(priority.order).toPersistentList()
                    val pins = priority.pins.mapNotNull(String::toLongOrNull).toSet()
                    mutableState.update {
                        it.copy(configuredSourceOrder = order, automaticSourceOrder = priority.automatic, pinnedSourceIds = pins)
                    }
                }
        }
        screenModelScope.launch {
            combine(
                sourceOrderQuality,
                sourcePreferences.lovedRecommendationSourceKeys().changes(),
                sourcePreferences.likedRecommendationSourceKeys().changes(),
            ) { quality, loved, liked -> quality to SourceAutoArrange.preferenceBonuses(loved, liked) }
                .collect { (quality, bonuses) ->
                    mutableState.update { it.copy(sourceOrderQuality = quality, sourceOrderPreferenceBonuses = bonuses) }
                }
        }
        if (autoLoad) {
            requestLoad(forceRefresh = false)
        }
    }

    // Only the preset UI observes this preference. Edits also work without an active collector.
    internal val savedFocusModes by lazy { sourcePreferences.savedFocusModes() }

    private fun currentFocusModes() = SavedFocusModeStore.parse(savedFocusModes.get())

    /** Applied focus survives screen/process recreation without becoming taste or saved-mode data. */
    internal val activeFocusCriteria: kotlinx.coroutines.flow.StateFlow<RecommendationFocusPolicy.FocusCriteria> =
        sourcePreferences.activeForYouFocus().changes()
            .map(ActiveFocusStore::parse)
            .stateIn(
                screenModelScope,
                SharingStarted.Eagerly,
                ActiveFocusStore.parse(sourcePreferences.activeForYouFocus().get()),
            )

    // KMK v0.8.25: the minimum chapter count from Your taste, also chosen on the For You focus panel. Saving it does not refresh by
    // itself; the panel's Apply or Clear refreshes once for both changes.
    internal fun minChapterCount(): Int = RecommendationMinChapterCountPolicy.resolve(sourcePreferences.recommendationMinChapterCount().get())

    internal fun setMinChapterCount(value: Int) {
        sourcePreferences.recommendationMinChapterCount().set(RecommendationMinChapterCountPolicy.resolve(value))
    }

    internal fun setActiveFocus(criteria: RecommendationFocusPolicy.FocusCriteria) {
        sourcePreferences.activeForYouFocus().set(ActiveFocusStore.serialize(criteria))
        mutableShowBroaderResults.value = false
        refresh()
    }

    internal fun setShowBroaderResults(show: Boolean) {
        if (!mutableShowBroaderResults.compareAndSet(!show, show)) return
        if (ActiveFocusStore.parse(sourcePreferences.activeForYouFocus().get()).include.isNotEmpty()) {
            requestLoad(forceRefresh = false)
        }
    }

    /** No-ops on a blank [name], per [SavedFocusModeStore.create]'s own contract. */
    fun saveFocusMode(name: String, includeGroups: Set<String>, excludeGroups: Set<String> = emptySet(), matchAll: Boolean = true) {
        val updated = SavedFocusModeStore.create(
            current = currentFocusModes(),
            name = name,
            includeGroups = includeGroups,
            excludeGroups = excludeGroups,
            matchAll = matchAll,
            now = clock(),
            newId = { UUID.randomUUID().toString() },
        )
        savedFocusModes.set(SavedFocusModeStore.serialize(updated))
    }

    // KMK v0.8.21-fix4: R4/AUG-14 completion -- rename/edit/delete/reorder were already fully
    // implemented and tested at the SavedFocusModeStore level (slice 3); only the screen-model
    // and UI wiring were the deferred remainder. Each simply delegates to the store's pure
    // function and writes the result back through the same reactive preference every other
    // mutation here already uses -- no new persistence mechanism.
    /** No-ops on a blank [newName], per [SavedFocusModeStore.rename]'s own contract. */
    fun renameFocusMode(id: String, newName: String) {
        val updated = SavedFocusModeStore.rename(currentFocusModes(), id, newName, now = clock())
        savedFocusModes.set(SavedFocusModeStore.serialize(updated))
    }

    fun updateFocusModeCriteria(id: String, includeGroups: Set<String>, excludeGroups: Set<String>, matchAll: Boolean) {
        val updated = SavedFocusModeStore.updateCriteria(currentFocusModes(), id, includeGroups, excludeGroups, matchAll, now = clock())
        savedFocusModes.set(SavedFocusModeStore.serialize(updated))
    }

    fun deleteFocusMode(id: String) {
        val updated = SavedFocusModeStore.delete(currentFocusModes(), id)
        savedFocusModes.set(SavedFocusModeStore.serialize(updated))
    }

    fun reorderFocusModes(orderedIds: List<String>) {
        val updated = SavedFocusModeStore.reorder(currentFocusModes(), orderedIds)
        savedFocusModes.set(SavedFocusModeStore.serialize(updated))
    }

    internal val nestedVisit = ForYouNestedVisit()
    private var returningFromManga = false
    private var returnCheck: Job? = null

    // Keep the exclusion observer alive across short visits. Throw away its replay when it stops.
    internal val exclusionReader by lazy { forYouExclusionReader(sourcePreferences) }
    internal val feedExclusions by lazy {
        exclusionReader.updates.stateIn(
            screenModelScope,
            SharingStarted.WhileSubscribed(stopTimeoutMillis = 600_000L, replayExpirationMillis = 0),
            ForYouExclusionRead.Loading,
        )
    }

    internal val displayCache = ForYouDisplayCache()

    internal fun openingManga() {
        returningFromManga = true
    }

    internal fun resumeMangaVisit(): Boolean {
        if (!returningFromManga) return false
        returningFromManga = false
        synchronized(loadLaunchLock) {
            if (disposed) return true
            val current = mutableState.value
            val running = current.isLoading && current.resultGeneration > 0
            val recent = currentFeedInputs() != null
            if (!running && !recent && !current.isOffline) return false
            recheckShownCards(current)
            return true
        }
    }

    /** What the feed on the page was built from, or null once it is a day old. */
    private fun currentFeedInputs(): FeedInputs? =
        recentFeed?.takeIf { clock() - it.capturedAt in 0L until CACHE_TTL_MS }?.inputs

    /** Takes out cards that stopped being eligible, without loading anything or moving the others. Call with [loadLaunchLock]. */
    private fun recheckShownCards(current: State) {
        returnCheck?.cancel()
        returnCheck = screenModelScope.launch(loadDispatcher ?: kotlin.coroutines.EmptyCoroutineContext) {
            // Never cancel an in-flight source check just because the reader tapped Back.
            val before = mutableState.first { !it.isLoading || it.resultGeneration != current.resultGeneration }
            if (before.resultGeneration != current.resultGeneration || before.items.isEmpty()) return@launch
            try {
                val offline = !isOnline()
                val eligibility = offlineEligibility(before, activeFocusCriteria.value, rescore = offline)
                currentCoroutineContext().ensureActive()
                mutableState.update { latest ->
                    if (latest.resultGeneration != before.resultGeneration) return@update latest
                    eligibility.filterReturn(latest, offline)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never keep unverifiable cards after a failed local read.
                mutableState.update { latest ->
                    if (latest.resultGeneration != before.resultGeneration) {
                        latest
                    } else {
                        latest.forYouDisplayState(null).settled().copy(loadFailed = true)
                    }
                }
            }
        }
    }

    fun refresh() {
        requestLoad(forceRefresh = true)
    }

    // KMK -->
    /**
     * Coming back from a group, rating or settings screen. The page stays as it is while nothing it was built from changed.
     * A changed rating, tag, group or setting builds it again from the saved results where they still match.
     */
    fun reloadAfterNestedVisit() {
        synchronized(loadLaunchLock) {
            if (disposed) return
            val before = mutableState.value
            val shown = currentFeedInputs()
            if (shown == null || before.isOffline || before.loadFailed || before.profileIsEmpty || !isOnline()) {
                requestLoad(forceRefresh = false)
                return
            }
            inputsCheck?.cancel()
            inputsCheck = screenModelScope.launch(loadDispatcher ?: kotlin.coroutines.EmptyCoroutineContext) {
                val unchanged = try {
                    readFeedInputs() == shown
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                synchronized(loadLaunchLock) {
                    // A full load that started meanwhile has already read the current choices.
                    if (!isActive || disposed || recentFeed?.inputs !== shown) return@launch
                    if (unchanged) recheckShownCards(mutableState.value) else requestLoad(forceRefresh = false)
                }
            }
        }
    }

    private suspend fun readFeedInputs(): FeedInputs {
        val aliasMap = tachiyomi.domain.taste.interactor.buildRecommendationTagAliasMap(getTagAliases.awaitAll())
        val disabled = effectiveDisabledSourceIds()
        val order = RecommendationSourceOrdering.parse(sourcePreferences.recommendationSourceOrder().get())
        val languages = sourcePreferences.recommendationSourceLanguages().get()
        val applied = ActiveFocusStore.parse(sourcePreferences.activeForYouFocus().get())
        return feedInputs(
            settings = ForYouSearchSettings(sourcePreferences, constrained = false),
            tastes = getMangaTaste.awaitAll(),
            profile = getTasteProfile.await(),
            aliasMap = aliasMap,
            disabled = disabled,
            order = order,
            languages = languages,
            focus = if (mutableShowBroaderResults.value) RecommendationFocusPolicy.FocusCriteria.EMPTY else applied,
            sources = RecommendationSourceSelector.select(sourceManager.getVisibleSources(), languages, order, disabled),
            installed = try {
                readInstalledSourceIdentities()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            },
            separations = loadVersionSeparations(),
        )
    }

    private fun feedInputs(
        settings: ForYouSearchSettings,
        tastes: List<MangaTaste>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        disabled: Set<Long>,
        order: List<Long>,
        languages: Set<String>,
        focus: RecommendationFocusPolicy.FocusCriteria,
        sources: List<Source>,
        installed: Map<Long, SourceAutoRecheckPolicy.InstalledSourceIdentity>?,
        separations: ForYouVersionSeparations,
    ): FeedInputs {
        val notInterested = tastes.filter { it.rating == MangaRating.NOT_INTERESTED.value }
            .mapTo(HashSet()) { SeenMangaKey(it.source, it.url) }
        // Auto-arrange moves sources after every load. Only an order the reader made is a choice.
        val automatic = sourcePreferences.recommendationSourceAutoArrange().get()
        val choices = profileFingerprint(
            settings.forYouCacheInputs(tastes, ratedVisibility(), includeConnection = false),
            emptyList(),
            profile,
            aliasMap,
            disabled,
            if (automatic) emptyList() else order,
            languages,
            sourcePreferences.recommendationHideKnownManga().get(),
            notInterested.size,
            minChapterCount(),
            sourcePreferences.recommendationResultBudget().get(),
            notInterested,
            personalized = true,
        ).substringBefore(':')
        val ids = sources.map { it.id }
        return FeedInputs(
            choices = choices,
            focus = focus,
            sources = if (automatic) ids.sorted() else ids,
            sourceTastes = sourcePreferences.lovedRecommendationSourceKeys().get().mapTo(HashSet()) { "loved:$it" } +
                sourcePreferences.likedRecommendationSourceKeys().get().map { "liked:$it" },
            installed = installed?.filterKeys { it in ids },
            separations = separations,
            display = listOf(
                settings.exposureEnabled,
                settings.exposureDays,
                settings.restSkipped,
                automatic,
                sourcePreferences.recommendationPinnedSourceIds().get(),
                sourcePreferences.recommendationRecentReadingEnabled().get(),
                sourcePreferences.recommendationRecentReadingInfluence().get(),
                sourcePreferences.recommendationRecentReadingWindowDays().get(),
                sourcePreferences.recommendationRecentReadingMinChapters().get(),
            ),
        )
    }
    // KMK <--

    // KMK -->
    fun onConnectionLost() {
        synchronized(loadLaunchLock) {
            val state = mutableState.value
            if (!state.isOffline && !hasConnection() &&
                (state.isLoading || state.queuedRetrySourceIds.isNotEmpty() || state.failedSourceIds().isNotEmpty())
            ) {
                requestLoad(forceRefresh = false)
            }
        }
    }

    /** Pull to refresh or the toolbar button releases the shared runtime cooldown. */
    fun userRefresh() {
        eu.kanade.tachiyomi.source.SourceRuntimeFailureRegistry.releaseHeld()
        requestLoad(forceRefresh = true, allowUnvalidatedConnection = true)
    }
    // KMK <--

    // KMK v0.9.0 -->
    /** One title For You found that joined its group by its exact name. */
    data class AutoGrouped(
        val title: String,
        val entryId: String,
        val groupId: String? = null,
        val recoveryPending: Boolean = false,
        val undoFailed: Boolean = false,
        // KMK v0.9.0: See all opens these manga on the bulk tracking page
        val mangaId: Long? = null,
        val cover: MangaCover? = null,
    )

    private data class AutoGroupRequest(val generation: Long, val cards: List<PersonalRecommendation>)

    private val autoGroupedNow = MutableStateFlow<List<AutoGrouped>>(emptyList())
    private var lastAutoGroupGeneration: Long? = null
    private var pendingAutoGroup: AutoGroupRequest? = null
    private var autoGroupJob: Job? = null
    private val autoGroupUndoRunning = MutableStateFlow(false)
    val autoGroupUndoInProgress = autoGroupUndoRunning.asStateFlow()

    /** Unacknowledged automatic joins and their Undo entries. */
    val autoGrouped: kotlinx.coroutines.flow.StateFlow<List<AutoGrouped>> = autoGroupedNow.asStateFlow()

    fun autoGroupedShown(entryIds: Set<String>) {
        autoGroupedNow.update { entries -> entries.filterNot { it.entryId in entryIds } }
    }

    /** The journal owns restoration and keeps any pending follow-up available for a retry. */
    fun undoAutoGrouped(joined: List<AutoGrouped>) {
        if (!autoGroupUndoRunning.compareAndSet(false, true)) return
        screenModelScope.launch {
            try {
                val results = withContext(coroutineDispatcher) {
                    joined.asReversed().associateWith { entry ->
                        try {
                            exactNameJoin.value.undo(entry.entryId).result
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            logcat(LogPriority.WARN) { "An automatic group join could not be undone" }
                            exh.util.GroupUndoResult.FAILED
                        }
                    }
                }
                autoGroupedNow.update { current ->
                    current.mapNotNull { entry ->
                        when (results[entry]) {
                            null -> entry
                            exh.util.GroupUndoResult.MEMBERSHIP_RESTORED -> entry.copy(recoveryPending = true, undoFailed = false)
                            exh.util.GroupUndoResult.FAILED -> entry.copy(undoFailed = true)
                            else -> null
                        }
                    }
                }
                val undone = results.count { it.value == exh.util.GroupUndoResult.RESTORED }
                val pending = results.count { it.value == exh.util.GroupUndoResult.MEMBERSHIP_RESTORED }
                val failed = results.size - undone - pending
                val message = when {
                    undone == results.size -> context.contextStringResource(KMR.strings.for_you_auto_group_undone)
                    pending == results.size -> context.contextStringResource(KMR.strings.automatic_exact_name_group_join_undo_pending)
                    failed == results.size -> context.contextStringResource(KMR.strings.rated_manga_group_undo_failed)
                    else -> context.contextStringResource(KMR.strings.for_you_auto_group_undo_status, undone, pending, failed)
                }
                context.toast(message)
            } finally {
                autoGroupUndoRunning.value = false
                startPendingAutoGroup()
            }
        }
    }

    internal fun autoGroupDisplayedCandidates(generation: Long, cards: List<PersonalRecommendation>) {
        if (cards.isEmpty() || !canAutoGroup(generation) || pendingAutoGroup?.generation == generation) return
        pendingAutoGroup = AutoGroupRequest(generation, cards)
        startPendingAutoGroup()
    }

    private fun canAutoGroup(generation: Long): Boolean {
        val state = mutableState.value
        return !disposed && !state.isLoading && !state.loadFailed && !state.isOffline &&
            state.queuedRetrySourceIds.isEmpty() && state.activeRetrySourceIds.isEmpty() &&
            generation == state.resultGeneration && generation != lastAutoGroupGeneration &&
            sourcePreferences.automaticExactNameGroupJoinEnabled().get()
    }

    // All queue changes are on the screen scope. Keep only the latest displayed generation while a join or Undo runs.
    private fun startPendingAutoGroup() {
        if (disposed || pendingAutoGroup == null || autoGroupJob?.isActive == true || autoGroupUndoRunning.value) return
        autoGroupJob = screenModelScope.launch(start = CoroutineStart.LAZY) {
            while (!autoGroupUndoRunning.value) {
                ForYouVisibility.process.awaitVisible()
                if (autoGroupUndoRunning.value) break
                val (generation, cards) = pendingAutoGroup ?: break
                pendingAutoGroup = null
                val limit = FOR_YOU_AUTO_GROUP_LIMIT - autoGroupedNow.value.size
                if (limit <= 0 || !canAutoGroup(generation)) continue

                lastAutoGroupGeneration = generation
                val joined = try {
                    withContext(coroutineDispatcher) {
                        exactNameJoin.value.onCandidatesFound(cards.map { it.manga }, limit) {
                            generation == mutableState.value.resultGeneration && !autoGroupUndoRunning.value
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Allow a later explicit presentation to try again. Never loop on a failing database.
                    lastAutoGroupGeneration = null
                    logcat(LogPriority.WARN) { "Automatic grouping of For You titles did not finish" }
                    emptyList()
                }
                if (joined.isNotEmpty()) {
                    val receipts = withContext(coroutineDispatcher) {
                        joined.map { match ->
                            val cover = cards.firstOrNull { it.manga.id == match.mangaId }?.manga?.asMangaCover()
                            AutoGrouped(match.title, match.entryId, match.groupId, mangaId = match.mangaId, cover = cover)
                        }
                    }
                    autoGroupedNow.update { it + receipts }
                    val entryIds = receipts.mapTo(mutableSetOf()) { it.entryId }
                    screenModelScope.launch {
                        delay(30_000L)
                        autoGroupUndoRunning.first { !it }
                        autoGroupedNow.update { entries ->
                            entries.filterNot { it.entryId in entryIds && !it.recoveryPending && !it.undoFailed }
                        }
                    }
                }
            }
        }
        autoGroupJob?.start()
    }
    // KMK <--

    fun retryFailedSourcesOrRefresh() {
        val state = mutableState.value
        retryFailedSources(state.failedSourceIds(), state.resultGeneration)
    }

    fun retrySource(sourceId: Long, generation: Long) = retryFailedSources(setOf(sourceId), generation)

    fun retryFailedSources(sourceIds: Set<Long>, generation: Long) {
        synchronized(loadLaunchLock) {
            val state = mutableState.value
            if (disposed || generation != state.resultGeneration || state.isOffline || state.loadFailed) return
            val failed = state.retryableSourceIds().intersect(sourceIds) - state.activeRetrySourceIds -
                state.waitingForServer(clock())
            if (state.isLoading) {
                val requested = failed - state.queuedRetrySourceIds
                if (requested.isEmpty()) return
                mutableState.update { it.copy(queuedRetrySourceIds = it.queuedRetrySourceIds + requested) }
            } else {
                // Not loading: a tap on a source that is waiting for its automatic retry starts it now.
                val requested = failed
                if (requested.isEmpty()) return
                // Sources waiting for an automatic retry join this run now; only the tapped ones count as manual.
                val waiting = state.queuedRetrySourceIds.intersect(state.retryableSourceIds())
                requestLoad(forceRefresh = true, retrySourceIds = requested + waiting, manualRetrySourceIds = requested)
            }
        }
    }

    private fun State.failedSourceIds() = retryableRecommendationSourceIds(items.mapKeys { (source, _) -> source.id })

    private fun State.retryableSourceIds() = failedSourceIds() + restingSources.map { it.id }

    /** Keep active and semaphore-queued sources in their original run until their results are saved. */
    private fun finishSourceRun(
        generation: Long,
        attempts: Map<Long, Int>,
        persistRun: (automaticRetryIds: Set<Long>) -> Unit,
    ) {
        synchronized(loadLaunchLock) {
            val state = mutableState.value
            if (disposed || generation != state.resultGeneration) return
            val pending = state.queuedRetrySourceIds.intersect(state.retryableSourceIds())
            if (pending.isNotEmpty()) {
                persistRun(emptySet())
                requestLoad(forceRefresh = true, retrySourceIds = pending)
                return
            }
            val automatic = ForYouAutomaticRetryPolicy.sourcesToRetry(
                failed = state.failedSourceIds().intersect(attempts.keys),
                used = attempts,
                limit = automaticRetryLimit,
                canRetry = !state.isOffline && !state.loadFailed && isOnline(),
            )
            persistRun(automatic)
            if (automatic.isEmpty()) {
                mutableState.update { it.settled() }
                return
            }
            val attempt = automatic.maxOf { attempts.getValue(it) + 1 }
            // Show the rows as waiting to retry while the short pause runs.
            mutableState.update { it.settled().copy(queuedRetrySourceIds = automatic) }
            automaticRetryJob?.cancel()
            // Only a pause: the retry itself starts through requestLoad on the load dispatcher.
            automaticRetryJob = screenModelScope.launch {
                delay(ForYouAutomaticRetryPolicy.delayMillis(attempt))
                ForYouVisibility.process.awaitVisible()
                synchronized(loadLaunchLock) {
                    val current = mutableState.value
                    if (disposed || current.resultGeneration != generation || current.isOffline || current.loadFailed) {
                        return@launch
                    }
                    val stillFailed = current.queuedRetrySourceIds.intersect(current.failedSourceIds())
                    if (stillFailed.isEmpty()) return@launch
                    automaticRetryJob = null
                    if (!isOnline() && hasConnection()) {
                        // Validation can drop during the backoff. Keep the current feed and let the user refresh.
                        mutableState.update { it.settled() }
                        return@launch
                    }
                    requestLoad(forceRefresh = true, retrySourceIds = stillFailed, manualRetrySourceIds = emptySet())
                }
            }
        }
    }

    // KMK --> v0.8.24
    /**
     * "Don't use in For You" on a source that keeps failing: the same recommendation-only switch as For You feed (the
     * extension stays installed and enabled), recorded in Action History so it can be undone. The row leaves the page now;
     * later refreshes skip the source.
     */
    fun stopUsingSourceInForYou(sourceId: Long, onDone: (Boolean) -> Unit) {
        screenModelScope.launch {
            val setSourceEnabled = Injekt.get<tachiyomi.domain.taste.interactor.SetRecommendationSourceEnabled>()
            val wasEnabled = try {
                val enabled = sourceId !in getDisabledSources.await()
                setSourceEnabled.await(sourceId, enabled = false)
                enabled
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "Could not turn off a For You source: ${e::class.simpleName}" }
                onDone(false)
                return@launch
            }
            val entry = exh.util.PreferenceUndoEntry(
                id = exh.util.PreferenceUndoEntry.newId(),
                timestamp = System.currentTimeMillis(),
                actionType = exh.util.PreferenceJournalActionType.SOURCE_EXCLUSION,
                identityKey = sourceId.toString(),
                previousValue = wasEnabled,
                expectedPostValue = false,
                readCurrent = { sourceId !in getDisabledSources.await() },
                restore = { enabled -> setSourceEnabled.await(sourceId, enabled) },
            )
            exh.util.PreferenceUndoJournal.record(entry)
            mutableState.update { state ->
                state.copy(
                    items = state.items.mutate { map -> map.keys.filter { it.id == sourceId }.forEach(map::remove) },
                    resting = state.resting.mutate { map -> map.keys.filter { it.id == sourceId }.forEach(map::remove) },
                )
            }
            onDone(true)
        }
    }
    // KMK <--

    // KMK --> v0.8.24
    /**
     * "Check source" on a source that keeps failing: loads its Popular page once, outside For You's searches, to tell a
     * source that only fails in For You from one that does not work at all. One request, only when the user asks.
     */
    fun checkSource(source: Source) {
        if (mutableState.value.sourceChecks[source.id] == ForYouSourceFailurePolicy.Check.CHECKING) return
        mutableState.update { it.copy(sourceChecks = it.sourceChecks.put(source.id, ForYouSourceFailurePolicy.Check.CHECKING)) }
        screenModelScope.launch {
            val check = try {
                val popular = withTimeoutOrNull(ForYouSourceFailurePolicy.CHECK_TIMEOUT_MS) {
                    SourceRuntime.run(
                        source,
                        SourceRuntimeOperation.Popular,
                        coroutineDispatcher,
                        bypassSuppression = true,
                    ) {
                        getPopularManga(1)
                    }.getOrThrowSourceRuntimeException()
                }
                when {
                    popular == null -> ForYouSourceFailurePolicy.Check.BROKEN
                    popular.mangas.none { RecommendationCatalogueLanePolicy.isUsableEntry(it.url, it.title) } ->
                        ForYouSourceFailurePolicy.Check.EMPTY
                    else -> ForYouSourceFailurePolicy.Check.WORKS
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ForYouSourceFailurePolicy.Check.BROKEN
            }
            mutableState.update { it.copy(sourceChecks = it.sourceChecks.put(source.id, check)) }
        }
    }
    // KMK <--

    /** Serializes refresh requests so a superseded load cannot cancel a newer search job. */
    private fun requestLoad(
        forceRefresh: Boolean,
        retrySourceIds: Set<Long>? = null,
        // Failed retries of these sources count toward hiding them; automatic retries never do.
        manualRetrySourceIds: Set<Long>? = retrySourceIds,
        allowUnvalidatedConnection: Boolean = false,
    ) {
        synchronized(loadLaunchLock) {
            if (disposed) return
            returnCheck?.cancel()
            automaticRetryJob?.cancel()
            automaticRetryJob = null
            val appliedFocus = ActiveFocusStore.parse(sourcePreferences.activeForYouFocus().get())
            val showBroader = mutableShowBroaderResults.value
            val previous = mutableState.value
            val previousGeneration = previous.resultGeneration
            if (retrySourceIds == null) {
                recentFeed = null
                inputsCheck?.cancel()
            }
            naturalObservation.supersession(previousGeneration, previousGeneration + 1)
            ForYouRefreshTelemetry.superseded(previousGeneration)
            loadJob?.cancel()
            searchJob?.cancel()
            // Reserve the generation before launching work. A cancelled older load can otherwise
            // reach its late state reset after this request and steal the active-generation slot.
            val refreshGeneration = mutableState.updateAndGet {
                it.withoutLoadingRows().copy(
                    resultGeneration = it.resultGeneration + 1,
                    retryDisplayParent = if (retrySourceIds == null) null else it.displayGeneration,
                    automaticRetryParent = if (manualRetrySourceIds?.isEmpty() == true) {
                        it.automaticRetryParent ?: it.resultGeneration
                    } else {
                        null
                    },
                    queuedRetrySourceIds = emptySet(),
                    activeRetrySourceIds = retrySourceIds.orEmpty(),
                    waitingRetrySourceIds = retrySourceIds.orEmpty(),
                    isLoading = true,
                    // A forced refresh can supersede a nested return before its retained cards are verified.
                    checkingEligibility = it.checkingEligibility ||
                        (
                            !forceRefresh &&
                                (it.items.isNotEmpty() || it.combinedResult != null || it.combinedDetailResult != null)
                            ),
                    loadFailed = false,
                    isOffline = false,
                    profileIsEmpty = false,
                )
            }.resultGeneration
            naturalObservation.generationStart(refreshGeneration)
            activeRefreshGeneration.updateAndGet { currentGeneration ->
                RecommendationRefreshGenerationPolicy.activate(currentGeneration, refreshGeneration)
            }
            loadJob = screenModelScope.launch(loadDispatcher ?: kotlin.coroutines.EmptyCoroutineContext) {
                try {
                    load(
                        forceRefresh = forceRefresh,
                        retrySourceIds = retrySourceIds,
                        manualRetrySourceIds = manualRetrySourceIds,
                        refreshGeneration = refreshGeneration,
                        appliedFocus = appliedFocus,
                        showBroader = showBroader,
                        allowUnvalidatedConnection = allowUnvalidatedConnection,
                        interruptedLoad = previousGeneration > 0 && previous.isLoading,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failLoad(refreshGeneration)
                }
            }
        }
    }

    private fun failLoad(refreshGeneration: Long) {
        synchronized(loadLaunchLock) { if (activeRefreshGeneration.get() == refreshGeneration) recentFeed = null }
        mutableState.update { state ->
            if (state.resultGeneration != refreshGeneration) return@update state
            val verified = if (state.checkingEligibility) {
                state.withoutSourceRows(state.items.keys.mapTo(HashSet()) { it.id })
                    .copy(combinedResult = null, combinedDetailResult = null)
            } else {
                state.withoutLoadingRows()
            }
            verified.settled().copy(loadFailed = true)
        }
    }

    /**
     * Records cards of the current [State.resultGeneration] that are actually on screen.
     *
     * The Tab reports cards once at least half of each has settled inside the feed and its row (see
     * [ForYouCardVisibility]); loaded cards that were never on screen are not exposure. It may report
     * several times for one load as the reader scrolls. Each title is written at most once per load:
     * [exposedKeys] keeps the titles already recorded, and an automatic retry continues its parent's
     * set, so retained cards are not counted again. A failed write releases its cards for a later
     * report. A write runs on [screenModelScope] and never blocks composition.
     */
    internal fun recordVisibleExposure(state: State, cards: List<PersonalRecommendation>) {
        if (cards.isEmpty() || state.resultGeneration != mutableState.value.resultGeneration) return
        val generation = state.resultGeneration
        val settled = RecommendationExposureCapturePolicy.isSettled(
            isLoading = state.isLoading,
            hasItems = state.items.isNotEmpty(),
            total = state.total,
            progress = state.progress,
        )
        if (!settled) return
        val recorded = synchronized(loadLaunchLock) {
            if (generation != mutableState.value.resultGeneration) return
            val batch = state.automaticRetryParent ?: generation
            if (batch != exposureBatchGeneration) {
                exposureBatchGeneration = batch
                exposedKeys = java.util.concurrent.ConcurrentHashMap.newKeySet()
            }
            exposedKeys
        }

        val shownAt = clock()
        screenModelScope.launch(coroutineDispatcher) {
            var newlyShown = emptyMap<Pair<Long, String>, Long?>()
            try {
                val mangaIds = cards.associate { rec ->
                    (rec.manga.source to rec.manga.url) to rec.manga.id.takeIf { it > 0L }
                }
                newlyShown = mangaIds.filterKeys { recorded.add(it) }
                if (newlyShown.isEmpty()) return@launch
                recordRecommendationExposure.await(newlyShown.keys.toList(), newlyShown, shownAt)
            } catch (e: CancellationException) {
                // The screen is closing; the write may already have committed, so keep the cards.
                throw e
            } catch (e: Exception) {
                // A failed exposure write must never change or block the visible result. Release the
                // cards so the next time they are on screen they can be recorded.
                recorded.removeAll(newlyShown.keys)
            }
        }
    }
    // KMK <--

    // KMK --> v0.8.24
    // Fail-open: any problem reading results means nothing is skipped.
    private data class AutomaticSourceCheck(val skipped: Set<Long> = emptySet(), val recovery: Set<Long> = emptySet())

    private suspend fun loadAutomaticSourceCheck(
        installed: Map<Long, SourceAutoRecheckPolicy.InstalledSourceIdentity>,
    ): AutomaticSourceCheck {
        val reader = getSourceRecommendationFit ?: return AutomaticSourceCheck()
        if (!sourcePreferences.recommendationAutoRecheckEnabled().get() ||
            !sourcePreferences.recommendationAutoRecheckApplyToForYou().get()
        ) {
            return AutomaticSourceCheck()
        }
        return try {
            val fits = reader.awaitAll()
            val history = SourceFitStatsStore.parse(sourcePreferences.recommendationSourceFitStats().get())
            val now = clock()
            AutomaticSourceCheck(
                SourceAutoRecheckPolicy.skippedSourceIds(fits, history, now, installed),
                SourceAutoRecheckPolicy.recoverySourceIds(fits, history, now, installed),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AutomaticSourceCheck()
        }
    }
    // KMK <--

    private suspend fun loadVersionSeparations(): ForYouVersionSeparations = withContext(coroutineDispatcher) {
        val decisions = runCatching { Injekt.get<GetCrossSourceIdentityDecisions>() }.getOrNull()
            ?: return@withContext ForYouVersionSeparations()
        try {
            val rejected = decisions.awaitAll().filter(CrossSourceIdentityDecisionPolicy::isCurrentRejection)
                .mapTo(mutableSetOf()) { it.pair }
            val separated = sourcePreferences.sameNameGroupsKeptApart().get().map { it.split(',').toSet() }
            val groups = buildMap<String, MutableSet<String>> {
                separated.forEach { ids -> ids.forEach { id -> getOrPut(id, ::mutableSetOf).addAll(ids - id) } }
            }
            val groupByManga = if (groups.isEmpty()) {
                emptyMap()
            } else {
                Injekt.get<GetCrossSourceMangaLinks>().awaitAll().filter { it.groupId in groups }
                    .associate { CrossSourceRecordKey(it.source, it.url) to it.groupId }
            }
            ForYouVersionSeparations(rejected, groupByManga, groups)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep both cards when saved identity decisions could not be loaded.
            ForYouVersionSeparations(metadataMergingAllowed = false)
        }
    }

    private suspend fun effectiveDisabledSourceIds(): Set<Long> {
        val disabledSourceIds = getDisabledSources.await().toSet()
        currentCoroutineContext().ensureActive()
        // KMK -->
        val dislikedRaw = sourcePreferences.dislikedRecommendationSourceKeys().get()
        val dislikedInstalledIds = exh.recs.sourceprefs.RecommendationSourcePreferenceStore
            .installedSourceIds(exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(dislikedRaw))
        // KMK v0.8.1-fix4: source/library-quality dislikes also exclude installed sources from For You —
        // a source marked poor/too-explicit as a whole should not keep feeding recommendation rows.
        val qualityDislikedRaw = sourcePreferences.dislikedSourceQualityKeys().get()
        val qualityDislikedInstalledIds = exh.recs.sourceprefs.RecommendationSourcePreferenceStore
            .installedSourceIds(exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(qualityDislikedRaw))
        return disabledSourceIds + dislikedInstalledIds + qualityDislikedInstalledIds
    }

    private fun sourcePriorities(eligibleSources: List<Source>): Pair<Set<Long>, Set<Long>> {
        // Loved sources are searched like the top-priority ones; liked ones get half the Top Picks bonus
        val lovedInstalledIds = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.installedSourceIds(
            exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(sourcePreferences.lovedRecommendationSourceKeys().get()),
        )
        val likedInstalledIds = exh.recs.sourceprefs.RecommendationSourcePreferenceStore.installedSourceIds(
            exh.recs.sourceprefs.RecommendationSourcePreferenceStore.parse(sourcePreferences.likedRecommendationSourceKeys().get()),
        )
        val boostedSourceIds = RecommendationSourceOrdering.boostedSourceIds(eligibleSources) +
            // KMK
            eligibleSources.map { it.id }.filter { it in lovedInstalledIds }
        val likedSourceIds = eligibleSources.map { it.id }.filter { it in likedInstalledIds }.toSet() - boostedSourceIds // KMK
        return boostedSourceIds to likedSourceIds
    }

    private fun ratedVisibility(): RatedMangaVisibility {
        // Legacy Show all rated still allows Love and Like. Negative choices are always excluded from For You.
        return when (val savedVisibility = sourcePreferences.recommendationRatedMangaVisibility().get()) {
            RatedMangaVisibility.SHOW_ALL_RATED -> RatedMangaVisibility.HIDE_DISLIKED_ONLY
            else -> savedVisibility
        }
    }

    // Suspended reads only authorize individual cards. Never put a captured row back into the feed.
    private class OfflineEligibility(
        val sources: Set<Long> = emptySet(),
        val visible: Map<Long, MangaTasteKey> = emptyMap(),
        val settings: ForYouSearchSettings? = null,
        val focusAliases: Map<String, String>? = null,
        val emptyProfile: Boolean = false,
        val failed: Boolean = false,
        val restored: Map<Source, PersonalRecommendationResult> = emptyMap(),
        val localScores: Map<Long, ForYouScoreSnapshot> = emptyMap(),
        val recentWeights: Map<String, Double>? = null,
        val separations: ForYouVersionSeparations? = null,
        val boosted: Set<Long> = emptySet(),
        val liked: Set<Long> = emptySet(),
    ) {
        private fun PersonalRecommendationResult.filterCards(retained: Set<Long>): PersonalRecommendationResult {
            if (this !is PersonalRecommendationResult.Success) return this
            val policy = settings ?: return copy(result = emptyList())
            val remaining = result.filter { card ->
                val manga = card.manga
                manga.source in retained &&
                    visible[manga.id] == MangaTasteKey(manga.source, manga.url) &&
                    (!card.looser || policy.looser) &&
                    (card.lane != RecommendationDiscoveryLane.LATEST_CATALOGUE || (policy.latest && policy.percent > 0)) &&
                    (!card.lane.isExploration || policy.exploration)
            }
            if (localScores.isEmpty()) return if (remaining.size == result.size) this else copy(result = remaining)

            // Keep eligible source cards even when their last positive recent match disappeared.
            // Do not fabricate exposure positions or move exploration cards into personalized slots.
            val updated = remaining.map { card ->
                val snapshot = localScores[card.manga.id] ?: return@map card
                card.copy(
                    score = snapshot.score,
                    matchedGroups = snapshot.matchedGroups,
                    scoreSnapshot = snapshot,
                    sourcePlacement = null,
                )
            }
            fun ranked(card: PersonalRecommendation) = card.manga.id in localScores &&
                !card.looser && card.lane == RecommendationDiscoveryLane.PERSONALIZED
            val rankedCards = updated.filter(::ranked).sortedByDescending { it.score }.iterator()
            return copy(result = updated.map { if (ranked(it)) rankedCards.next() else it })
        }

        private fun State.withEligiblePicks(retained: Set<Long>): State {
            if (localScores.isEmpty()) {
                fun keep(row: PersonalRecommendationResult?) =
                    (row?.filterCards(retained) as? PersonalRecommendationResult.Success)?.takeUnless { it.isEmpty }
                return copy(combinedResult = keep(combinedResult), combinedDetailResult = keep(combinedDetailResult))
            }

            // Undo can promote a card that no longer exists in either picks list. Only the
            // current filtered rows may supply it, never a row captured before suspended reads.
            val accumulator = CombinedPicksAccumulator(versionSeparations::canMerge)
            sourceOrder.forEach { source ->
                val row = items[source] as? PersonalRecommendationResult.Success ?: return@forEach
                accumulator.add(row.result, source.id)
            }
            val detail = accumulator.rankForDisplay(boostedSources, TOP_PICKS_DETAIL_CAP, likedSources)
            return copy(
                combinedResult = detail.take(TOP_PICKS_ROW_CAP).takeIf { it.isNotEmpty() }
                    ?.let { PersonalRecommendationResult.Success(it) },
                combinedDetailResult = detail.takeIf { it.isNotEmpty() }?.let { PersonalRecommendationResult.Success(it) },
            )
        }

        // Preserve row order, retry state and the active generation when returning from manga details.
        fun filterReturn(current: State, offline: Boolean): State = current.copy(
            items = current.items.mutate { rows ->
                current.items.forEach { (source, row) ->
                    val filtered = row.filterCards(sources)
                    if (filtered !== row) rows[source] = filtered
                }
            },
            profileIsEmpty = emptyProfile,
            recentWeights = recentWeights ?: current.recentWeights,
            isOffline = offline,
        ).withEligiblePicks(sources)

        fun apply(current: State): State {
            // A newer edit or refresh must win over disk reads that were still in flight.
            val state = if (current.items.isEmpty() && restored.isNotEmpty() && current.combinedResult == null) {
                current.copy(
                    items = restored.toPersistentMap(),
                    sourceOrder = restored.keys.toPersistentList(),
                    versionSeparations = separations ?: current.versionSeparations,
                    boostedSources = boosted,
                    likedSources = liked,
                )
            } else {
                current
            }
            val present = state.items.keys.mapTo(HashSet()) { it.id }
            // Connection errors are not source failures. Do not offer WebView while offline.
            val retained = state.items.filterValues { it is PersonalRecommendationResult.Success }
                .keys.mapTo(HashSet()) { it.id } intersect sources
            val removed = (present + state.sourceStatuses.keys + state.searchContexts.keys) - retained
            val latest = state.withoutSourceRows(removed)

            return latest.settled().copy(
                sourceOrder = state.sourceOrder.filter { it.id in retained }.toPersistentList(),
                items = latest.items.mapValues { it.value.filterCards(retained) }.toPersistentMap(),
                isOffline = true,
                loadFailed = failed,
                profileIsEmpty = emptyProfile,
                focusAliasMap = focusAliases ?: latest.focusAliasMap,
                recentWeights = recentWeights ?: latest.recentWeights,
            ).withEligiblePicks(retained)
        }
    }

    private suspend fun offlineEligibility(
        state: State,
        focus: RecommendationFocusPolicy.FocusCriteria,
        rescore: Boolean = true,
    ): OfflineEligibility {
        val cards = (state.items.values + listOfNotNull(state.combinedResult, state.combinedDetailResult))
            .filterIsInstance<PersonalRecommendationResult.Success>()
            .flatMap { it.result }
        val base = getTasteProfile.await()
        val aliases = tachiyomi.domain.taste.interactor.buildRecommendationTagAliasMap(getTagAliases.awaitAll())
        val profile = getRecentReadingTagWeights?.let { base.copy(recentTagWeights = it.await(base, aliases)) } ?: base
        // Focus can supply search tags without a taste profile. ForYouDerived applies it to
        // the eligible slate for display, so clearing or broadening Focus needs no second copy.
        val baseAliases = buildFocusAliasMap(aliases)
        val groups = buildFocusKnownGroups(
            aliases.entries.groupBy({ it.value }) { it.key },
            exh.recs.sources.SourceGenreCatalogCache.snapshot(),
            baseAliases,
        )
        val focusAliases = FocusPickerLayout.withPluralMerges(baseAliases, groups)
        val discovery = RecommendationFocusPolicy.Discovery(focus, focusAliases).takeIf { it.tags.isNotEmpty() }
        val tags = discovery?.tags ?: topSearchTags(profile)
        if (tags.isEmpty()) {
            return OfflineEligibility(emptyProfile = true)
        }
        val settings = ForYouSearchSettings(sourcePreferences, constrained = false)
        val languages = sourcePreferences.recommendationSourceLanguages().get()
        val order = RecommendationSourceOrdering.parse(sourcePreferences.recommendationSourceOrder().get())
        val disabled = effectiveDisabledSourceIds()
        val enabled = RecommendationSourceSelector.select(sourceManager.getVisibleSources(), languages, order, disabled)
        val sources = enabled.mapTo(HashSet()) { it.id }
        val tastes = getMangaTaste.awaitAll()
        val minimum = minChapterCount()
        val hideKnown = sourcePreferences.recommendationHideKnownManga().get()
        val restored = linkedMapOf<Source, PersonalRecommendationResult.Success>()
        // Cold offline open. Use the existing expiring cache, never run an extension or a retry.
        if (state.items.isEmpty() && cards.isEmpty() && enabled.isNotEmpty()) {
            val query = discovery?.queryKey ?: tags.sorted().joinToString(",")
            val visibility = ratedVisibility()
            val byKey = tastes.associateBy { MangaTasteKey(it.source, it.url) }
            val seen = tastes.filter { it.rating == MangaRating.NOT_INTERESTED.value }
                .mapTo(HashSet()) { SeenMangaKey(it.source, it.url) }
            val budget = sourcePreferences.recommendationResultBudget().get()
            // A previous online session may have been metered. Match each policy separately.
            fun fingerprintFor(policy: ForYouSearchSettings) = profileFingerprint(
                policy.forYouCacheInputs(tastes, visibility), tags, profile, aliases, disabled, order, languages,
                hideKnown, seen.size, minimum, budget, seen,
                personalized = discovery == null,
            )
            val fingerprint = fingerprintFor(settings)
            val alternate = ForYouSearchSettings(sourcePreferences, constrained = true)
                .takeIf { it.saving != settings.saving }?.let(::fingerprintFor)
            val installed = readInstalledSourceIdentities()
            val hidden = sourceRetryHistory.snapshot(installed).hidden
            val skipped = loadAutomaticSourceCheck(installed).skipped
            sources.removeAll(hidden)
            sources.removeAll(skipped)
            val rowLimit = if (isLowRamDevice || settings.saving) {
                ForYouDataSavingPolicy.SAVING_MAX_VISIBLE_SOURCE_ROWS
            } else {
                MAX_VISIBLE_SOURCE_ROWS
            }
            for (source in enabled.take(MAX_SOURCE_ATTEMPTS)) {
                if (restored.size >= rowLimit) break
                currentCoroutineContext().ensureActive()
                if (source.id in hidden || source.id in skipped) continue
                val row = loadFromCacheObserved(
                    source.id,
                    query,
                    fingerprint,
                    byKey,
                    visibility,
                    false,
                    seen,
                    alternateFingerprint = alternate,
                    offlinePersonal = discovery == null,
                ).orEmpty().filter { it.manga.source == source.id }.take(ForYouResultBudgetPolicy.validate(budget))
                if (row.isNotEmpty()) restored[source] = PersonalRecommendationResult.Success(row)
            }
        }
        val ids = (if (restored.isEmpty()) cards else restored.values.flatMap { it.result })
            .map { it.manga.id }.distinct()
        if (ids.isEmpty()) return OfflineEligibility()
        val seen = tastes.filter { it.rating == MangaRating.NOT_INTERESTED.value }
            .mapTo(HashSet()) { SeenMangaKey(it.source, it.url) }
        val eligible = filterVisibleCandidates(
            candidates = (
                if (restored.isEmpty()) {
                    ids.chunked(500).flatMap { getMangaInteractor.await(it) }
                } else {
                    // Each restored card was just resolved from the local database.
                    restored.values.flatMap { row -> row.result.map { it.manga } }
                }
                ).filter { manga ->
                if (manga.source !in sources) return@filter false
                manga.genre.orEmpty().none { genre ->
                    tachiyomi.domain.taste.interactor.resolveRecommendationTagGroup(genre, aliases) in profile.blockedGroups
                }
            },
            tasteByKey = tastes.associateBy { MangaTasteKey(it.source, it.url) },
            visibility = ratedVisibility(),
            seenKeys = seen,
            knownIds = if (hideKnown) getKnownMangaIds.await(ids) else emptySet(),
            minChapterCount = minimum,
            chapterCounts = if (minimum > 0) knownChapterCounts(ids) else emptyMap(),
        )
        val visible = eligible.associate { it.id to MangaTasteKey(it.source, it.url) }
        // Cached rows supply candidate IDs only. Focus keeps its separate matching rules.
        val recentWeights = profile.recentTagWeights.takeIf { rescore && discovery == null }
        val localScores = if (
            recentWeights != null && (restored.isNotEmpty() || recentWeights != state.recentWeights) && eligible.isNotEmpty()
        ) {
            val adjusted = buildNotInterestedAdjustedProfile(profile, seen, aliases)
            eligible.associate { manga ->
                val scored = PersonalRecommendationScorer.score(manga, adjusted, aliases)
                manga.id to ForYouWhyThis.snapshot(scored, aliases, adjusted)
            }
        } else {
            emptyMap()
        }
        val cold = restored.isNotEmpty() && discovery == null
        val priorities = if (cold) sourcePriorities(enabled.filter { it.id in sources }) else null
        return OfflineEligibility(
            sources,
            visible,
            settings,
            focusAliases,
            restored = restored,
            localScores = localScores,
            recentWeights = recentWeights,
            separations = if (cold) loadVersionSeparations() else null,
            boosted = priorities?.first.orEmpty(),
            liked = priorities?.second.orEmpty(),
        )
    }

    private suspend fun load(
        forceRefresh: Boolean,
        retrySourceIds: Set<Long>? = null,
        manualRetrySourceIds: Set<Long>? = retrySourceIds,
        refreshGeneration: Long,
        appliedFocus: RecommendationFocusPolicy.FocusCriteria,
        showBroader: Boolean,
        allowUnvalidatedConnection: Boolean,
        interruptedLoad: Boolean,
    ) {
        if (activeRefreshGeneration.get() != refreshGeneration) return
        val retryOnly = retrySourceIds?.takeIf { it.isNotEmpty() }
        val fixtureMode = ForYouDebugFixture.resolveMode(
            fixtureBuildEnabled = isDebugBuild || BuildConfig.KMK_BENCHMARK_FIXTURE,
            preferenceValue = sourcePreferences.forYouFixtureMode().get(),
        )
        ForYouRefreshTelemetry.begin(fixtureMode, refreshGeneration)
        ForYouStartupTrace.mark("load_start")
        // Internet validation does not establish whether a particular source is reachable.
        val canRequestSources = isOnline() || (allowUnvalidatedConnection && hasConnection())
        if (!ForYouDebugFixture.usesFixtureInputs(fixtureMode) && !canRequestSources) {
            val pending = mutableState.updateAndGet { state ->
                if (state.resultGeneration == refreshGeneration) state.restoreInterruptedRows() else state
            }
            if (pending.resultGeneration != refreshGeneration) return
            val eligibility = try {
                // Do not start a second copy of a stalled profile read after a disconnect.
                if (interruptedLoad && pending.items.isEmpty() && pending.combinedResult == null &&
                    pending.combinedDetailResult == null
                ) {
                    OfflineEligibility()
                } else {
                    offlineEligibility(pending, appliedFocus)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never publish unverified retained cards when a local eligibility read fails.
                OfflineEligibility(failed = true)
            }
            mutableState.update { state ->
                if (state.resultGeneration != refreshGeneration) state else eligibility.apply(state)
            }
            return
        }
        // KMK <--

        val focus = if (showBroader) RecommendationFocusPolicy.FocusCriteria.EMPTY else appliedFocus
        ForYouStartupTrace.mark("online_checked")
        clearRecommendationCache.awaitExpired()
        // Prune exposure rows older
        // than the configured window plus its grace period on every refresh -- ordering history only,
        // never touches ratings/library/manga/taste. A failed prune must never block the refresh.
        try {
            val windowDays = RecommendationExposurePolicy.validateWindowDays(
                sourcePreferences.recommendationExposureWindowDays().get(),
            )
            pruneRecommendationExposure.await(RecommendationExposurePolicy.pruneBefore(clock(), windowDays))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        }

        ForYouStartupTrace.mark("cache_and_exposure_done")
        val baseProfile = ForYouDebugFixture.profile(fixtureMode) { getTasteProfile.await() }
        ForYouStartupTrace.mark("taste_profile_loaded")
        currentCoroutineContext().ensureActive()
        // KMK --> v0.8.24: aliases load before the empty check so recent reading can count as taste evidence on
        // its own; the recent weights are skipped for debug fixtures and fail open inside the interactor.
        val tagAliases = getTagAliases.awaitAll()
        ForYouStartupTrace.mark("tag_aliases_loaded")
        currentCoroutineContext().ensureActive()
        val aliasMap = tachiyomi.domain.taste.interactor.buildRecommendationTagAliasMap(tagAliases)
        val recentReading = getRecentReadingTagWeights
        val profile = if (recentReading != null && fixtureMode == ForYouDebugFixtureMode.OFF) {
            baseProfile.copy(recentTagWeights = recentReading.await(baseProfile, aliasMap))
        } else {
            baseProfile
        }
        ForYouStartupTrace.mark("recent_reading_loaded")
        currentCoroutineContext().ensureActive()
        // KMK <--
        val groupToAliases = aliasMap.entries.groupBy({ it.value }) { it.key }
        val effectiveDisabledIds = effectiveDisabledSourceIds()
        // KMK <--

        val baseFocusAliasMap = buildFocusAliasMap(aliasMap)
        val baseFocusKnownGroups = buildFocusKnownGroups(
            groupToAliases,
            exh.recs.sources.SourceGenreCatalogCache.snapshot(),
            baseFocusAliasMap,
        )
        val focusAliasMap = FocusPickerLayout.withPluralMerges(baseFocusAliasMap, baseFocusKnownGroups)
        val focusKnownGroups = baseFocusKnownGroups.map { canonicalFocusGroup(it, focusAliasMap) }.toSet()
        val focusDiscovery = RecommendationFocusPolicy.Discovery(focus, focusAliasMap).takeIf { it.tags.isNotEmpty() }
        val topTags = focusDiscovery?.tags ?: topSearchTags(profile)
        if (topTags.isEmpty()) {
            if (retryOnly == null) {
                mutableState.update {
                    if (it.resultGeneration != refreshGeneration) {
                        it
                    } else {
                        it.withoutSourceRows(it.items.keys.mapTo(HashSet()) { source -> source.id }).settled().copy(
                            combinedResult = null,
                            combinedDetailResult = null,
                            profileIsEmpty = true,
                            focusAliasMap = focusAliasMap,
                            focusKnownGroups = focusKnownGroups + FocusTagCategory.commonGenres.map {
                                canonicalFocusGroup(it, focusAliasMap)
                            },
                        )
                    }
                }
            } else {
                mutableState.update {
                    if (it.resultGeneration != refreshGeneration) it else it.settled()
                }
            }
            return
        }

        val searchAliases = if (focusDiscovery == null) groupToAliases else focusAliasMap.entries.groupBy({ it.value }) { it.key }
        val aliasCandidates = buildAliasCandidates(topTags, searchAliases)

        val recommendationLanguages = sourcePreferences.recommendationSourceLanguages().get()
        val storedOrder = RecommendationSourceOrdering.parse(sourcePreferences.recommendationSourceOrder().get())
        // KMK --> v0.7.40: use shared selector (language filter + ordering + disabled exclusion)
        val orderedEnabledSources = RecommendationSourceSelector.select(
            sources = ForYouDebugFixture.sources(fixtureMode, sourceManager.getVisibleSources()),
            languages = if (ForYouDebugFixture.usesFixtureInputs(fixtureMode)) setOf("en") else recommendationLanguages,
            storedOrder = if (ForYouDebugFixture.usesFixtureInputs(fixtureMode)) {
                ForYouDebugFixture.sourceIds(fixtureMode).toList()
            } else {
                storedOrder
            },
            effectiveDisabledIds = if (ForYouDebugFixture.usesFixtureInputs(fixtureMode)) emptySet() else effectiveDisabledIds,
        )
        // KMK <--

        ForYouStartupTrace.mark("sources_selected")
        val installed = try {
            if (fixtureMode == ForYouDebugFixtureMode.OFF) readInstalledSourceIdentities() else emptyMap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val retryHistory = sourceRetryHistory.snapshot(installed.orEmpty())
        val sourceCheck = installed?.let { loadAutomaticSourceCheck(it) } ?: AutomaticSourceCheck()
        currentCoroutineContext().ensureActive()
        val eligibleSources = exh.recs.evaluation.SourceAutoRecheckPolicy.withoutSkipped(
            orderedEnabledSources.filterNot { it.id in retryHistory.hidden && it.id !in manualRetrySourceIds.orEmpty() },
            sourceCheck.skipped - retryOnly.orEmpty() - retryHistory.updated,
            Source::id,
        )
        // The user's first eligible sources keep priority. Recovery only changes scheduling.
        val (boostedSourceIds, likedSourceIds) = sourcePriorities(eligibleSources)
        val versionSeparations = loadVersionSeparations()
        currentCoroutineContext().ensureActive()
        mutableState.update {
            if (it.resultGeneration == refreshGeneration) {
                it.copy(versionSeparations = versionSeparations, boostedSources = boostedSourceIds, likedSources = likedSourceIds)
            } else {
                it
            }
        }

        val strategyMap = RecommendationQueryPlanner.parseStrategies(
            sourcePreferences.recommendationSourceStrategies().get(),
        ).toMutableMap()
        // KMK v0.8.13: last-run statuses, used by RecommendationStrategyRecoveryPolicy to decide
        // whether a persisted strategy hint is still trustworthy for this refresh.
        val lastStatusMap = RecommendationSourceRunStatusStore.parse(
            sourcePreferences.recommendationLastSourceRunStatuses().get(),
        )

        val hideKnownManga = sourcePreferences.recommendationHideKnownManga().get()
        // KMK v0.8.21-fix3: R1 correction -- Not Interested exclusion now reads MangaTaste (the
        // single rating-family source of truth) instead of the legacy seenRecommendationMangaKeys
        // preference. seenKeys keeps its existing Set<SeenMangaKey> shape (a plain (source, url)
        // value tuple, not tied to the preference's own persistence) so every downstream consumer
        // of this variable is unaffected -- only where it's computed FROM changes.
        val allTastes = getMangaTaste.awaitAll()
        currentCoroutineContext().ensureActive()
        val seenKeys = allTastes
            .asSequence()
            .filter { it.rating == tachiyomi.domain.taste.model.MangaRating.NOT_INTERESTED.value }
            .map { SeenMangaKey(it.source, it.url) }
            .toSet()
        val leftOutKeys = seenKeys + hiddenManga.entries().map { SeenMangaKey(it.source, it.url) }
        val seenMangaCount = seenKeys.size
        // KMK --> v0.7.43: Not Interested (internal storage still "seen") becomes a mild negative
        // signal — similar candidates are slightly deprioritized, much weaker than Dislike. Query
        // tag selection above (topTags) intentionally still uses the raw, unadjusted profile; only
        // scoring/ranking uses scoringProfile.
        // Synthetic debug fixtures must remain deterministic and independent of the preserved
        // user's real Not Interested history. Production refreshes retain the live adjustment;
        // otherwise a user's accumulated genre penalties can make the fixture's intentionally
        // positive candidates disappear before the mixed-result device gate is observable.
        val scoringProfile = if (ForYouDebugFixture.usesFixtureInputs(fixtureMode)) {
            profile
        } else {
            buildNotInterestedAdjustedProfile(profile, seenKeys, aliasMap)
        }
        // KMK <--
        // KMK --> v0.7.26: minimum locally-known chapter count filter (0 = off)
        // resolved through the shared
        // supported-value policy before it reaches searchSource(), the visibility policy, the
        // memory merge, and profileFingerprint() below -- so every consumer of this refresh uses
        // one identical threshold and an unsupported persisted value cannot silently filter at a
        // threshold the picker never offered.
        val minChapterCount = RecommendationMinChapterCountPolicy.resolve(
            sourcePreferences.recommendationMinChapterCount().get(),
        )
        // KMK <--
        // KMK v0.8.2: visible-card budget per row; raw value, validated by ForYouResultBudgetPolicy
        val resultBudget = sourcePreferences.recommendationResultBudget().get()
        // KMK <--
        val visibility = ratedVisibility()
        val settings = ForYouSearchSettings(sourcePreferences, isNetworkConstrained())
        val dataSaving = settings.saving
        val fingerprint = profileFingerprint(
            settings.forYouCacheInputs(allTastes, visibility),
            topTags,
            profile,
            aliasMap,
            effectiveDisabledIds,
            storedOrder,
            recommendationLanguages,
            hideKnownManga,
            seenMangaCount,
            minChapterCount,
            resultBudget,
            seenKeys,
            personalized = focusDiscovery == null && fixtureMode == ForYouDebugFixtureMode.OFF,
        )
        val queryKey = focusDiscovery?.queryKey ?: topTags.sorted().joinToString(",")
        val loadedAt = clock()
        if (retryOnly == null && fixtureMode == ForYouDebugFixtureMode.OFF) {
            val inputs = feedInputs(
                settings,
                allTastes,
                profile,
                aliasMap,
                effectiveDisabledIds,
                storedOrder,
                recommendationLanguages,
                focus,
                orderedEnabledSources,
                installed,
                versionSeparations,
            )
            synchronized(loadLaunchLock) {
                if (activeRefreshGeneration.get() != refreshGeneration || disposed) return
                recentFeed = FeedSnapshot(inputs, loadedAt)
            }
        }
        val useWindows = automaticRetryLimit > 0 && fixtureMode == ForYouDebugFixtureMode.OFF
        val enabledIds = orderedEnabledSources.map { it.id }
        val retrySnapshot = if (useWindows) {
            retryWindows.snapshot(enabledIds, installed.orEmpty(), loadedAt)
        } else {
            ForYouRetryWindow.Snapshot()
        }
        val windows = retrySnapshot.active
        val due = retrySnapshot.expired.keys
        // A source that kept failing is checked quietly after the page is ready. When that would leave most sources out,
        // such as the day after a lost connection, they load normally.
        val dueForCheck = retrySnapshot.expired.filterValues { it.held(automaticRetryLimit) }.keys
        val healthy = eligibleSources.count { it.id !in dueForCheck && windows[it.id]?.held(automaticRetryLimit) != true }
        val restUntilChecked = if (dueForCheck.size <= healthy) dueForCheck else emptySet()
        val completedSourceResults = linkedMapOf<Long, Pair<Source, List<PersonalRecommendation>>>()
        val retryCombined: Pair<PersonalRecommendationResult?, PersonalRecommendationResult?>?
        synchronized(accumulatorLock) {
            combinedAccumulator.clear()
            currentBoostedSourceIds = boostedSourceIds
            currentLikedSourceIds = likedSourceIds // KMK
            if (retryOnly != null) {
                mutableState.value.items.forEach { (source, result) ->
                    val topPicksEligible = (result as? PersonalRecommendationResult.Success)?.result?.filterNot { it.looser }.orEmpty()
                    if (source.id !in retryOnly && topPicksEligible.isNotEmpty()) {
                        completedSourceResults[source.id] = source to topPicksEligible
                        combinedAccumulator.add(topPicksEligible, source.id)
                    }
                }
            }
            val detailRanked = combinedAccumulator.rankForDisplay(boostedSourceIds, TOP_PICKS_DETAIL_CAP, likedSourceIds)
            val rowRanked = detailRanked.take(TOP_PICKS_ROW_CAP)
            retryCombined = if (retryOnly == null) {
                null
            } else {
                (rowRanked.takeIf { it.isNotEmpty() }?.let { PersonalRecommendationResult.Success(it) }) to
                    (detailRanked.takeIf { it.isNotEmpty() }?.let { PersonalRecommendationResult.Success(it) })
            }
        }

        val matchProfile = focusDiscovery?.negativeTaste(scoringProfile) ?: scoringProfile

        val tasteByKey = allTastes.associate { MangaTasteKey(it.source, it.url) to it }
        val hiddenTastesBySource = tasteByKey.values.filter { it.rating < 0 }.groupBy { it.source }
        val fallbackQuery = topTags.take(3).joinToString(" ")

        // KMK F2-03 corrective slice B: reuses the request-reserved resultGeneration (rather than
        // inventing a second, parallel counter) as SourceGenreCatalogCache's own per-source staleness
        // generation -- it is already the exact "monotonically increasing, fixed for this whole
        // refresh's lifetime, captured before any per-source async work starts" value the cache needs.
        // See SourceGenreCatalogCache.record's own doc.
        // KMK F2-03 corrective slice B (2026-08-27, tombstone-generation follow-up correction
        // 2026-08-28, atomicity correction 2026-08-27, production-caller-boundary correction
        // 2026-08-27): explicit pruning owner for "a source is removed, disabled, or no longer
        // eligible" (see SourceGenreCatalogCache.pruneIneligibleSources's own doc for why this is
        // scoped to installed-and-not-disabled, independent of the language filter). Passes
        // refreshGeneration -- captured above, immutable for this whole refresh -- so pruning also
        // raises this source's staleness barrier to at least this refresh's generation.
        //
        // This call site deliberately passes ONLY this refresh's own current eligible source ids --
        // it does NOT need to compute or track which sources have disappeared since an earlier
        // refresh. A THIRD independent review found that an earlier version of this fix (passing an
        // extra "known ineligible" set computed HERE from sourceManager.getVisibleSources()) still
        // could not protect a source that was eligible in an OLDER refresh, never recorded anything,
        // and was UNINSTALLED before this refresh -- such a source is invisible to
        // getVisibleSources() entirely, so no caller-side computation at this call site could ever
        // reconstruct it. SourceGenreCatalogCache.everEligibleSourceIds now owns that history
        // instead (see its own doc): the cache remembers every source id ANY past call here ever
        // marked eligible, so a source this call's own installedAndEnabledSourceIds omits but a
        // PAST call's didn't is still discoverable as "known, now ineligible" -- without this call
        // site needing to know anything about the past. Skipped entirely under a synthetic debug
        // fixture run (ForYouDebugFixture) so a developer's fixture session can never prune the real
        // catalog (and, as importantly, never pollutes everEligibleSourceIds with fixture-only ids).
        if (!ForYouDebugFixture.usesFixtureInputs(fixtureMode)) {
            val installedAndEnabledSourceIds = sourceManager.getVisibleSources()
                .asSequence()
                .map { it.id }
                .filterNot { it in effectiveDisabledIds }
                .toSet()
            exh.recs.sources.SourceGenreCatalogCache.pruneIneligibleSources(
                eligibleSourceIds = installedAndEnabledSourceIds,
                generation = refreshGeneration,
            )
        }

        currentCoroutineContext().ensureActive()
        val loadContext = currentCoroutineContext()
        synchronized(loadLaunchLock) {
            if (!loadContext.isActive || activeRefreshGeneration.get() != refreshGeneration) return
            searchJob?.cancel()
            val handleSearchFailure = CoroutineExceptionHandler { _, error ->
                if (error is Exception) {
                    failLoad(refreshGeneration)
                } else {
                    throw error
                }
            }
            searchJob = screenModelScope.launch(effectiveSearchDispatcher + handleSearchFailure + settings) {
                val allStatuses = mutableMapOf<Long, RecommendationSourceRunStatus>()
                val hiddenAfterRetry = mutableSetOf<Long>()
                var usefulCount = 0
                val refreshFocus = focus

                // Give one due source a recovery attempt out of the existing request allowance.
                val paused = eligibleSources.filter { source ->
                    if (windows[source.id]?.serverWait == true) return@filter true
                    source.id !in manualRetrySourceIds.orEmpty() &&
                        (source.id in restUntilChecked || windows[source.id]?.held(automaticRetryLimit) == true)
                }
                val hiddenByRetries = orderedEnabledSources.filter { it.id in retryHistory.hidden }
                val resting = (paused + hiddenByRetries).distinctBy { it.id }.associateWith { source ->
                    (windows[source.id] ?: retrySnapshot.expired[source.id])?.cause ?: ForYouSourceFailurePolicy.Cause.UNKNOWN
                }.toPersistentMap()
                val ready = eligibleSources - paused.toSet()
                val recovery = if (retryOnly == null) ready.firstOrNull { it.id in sourceCheck.recovery } else null
                val candidateSources = selectRecommendationCandidates(
                    sources = if (recovery == null) ready else listOf(recovery) + ready.filter { it.id != recovery.id },
                    retrySourceIds = retryOnly,
                    maxAttempts = MAX_SOURCE_ATTEMPTS,
                    sourceId = Source::id,
                )
                val sourcePriority = orderedEnabledSources.withIndex().associate { it.value.id to it.index }

                // Resolve a private Latest budget for this refresh. It is passed to every source
                // search instead of living on the ScreenModel, so a cancelled older refresh cannot
                // reset or consume the newer refresh's counter.
                val baseLatestBudgetState = LatestExplorationBudgetState(
                    // KMK v0.8.24: no Latest exploration (extra requests) while saving data
                    limit = if (dataSaving) {
                        0
                    } else {
                        RecommendationLatestBudgetPolicy.resolveAttempts(
                            enabled = settings.latest,
                            configuredPercent = settings.percent,
                            attemptedSourceCount = candidateSources.size,
                        )
                    },
                )
                // KMK v0.8.25: the same refresh-owned carrier also holds this refresh's exploration searches
                val latestBudgetState = baseLatestBudgetState.copy(
                    exploration = if (focusDiscovery == null) {
                        buildExplorationPlan(profile, aliasMap, dataSaving, candidateSources.size)
                    } else {
                        RecommendationExplorationPlanner.Plan.NONE
                    },
                )
                currentRefreshTimestamp = clock()

                // KMK --> v0.8.24: a work queue instead of fixed batches. A source starts the moment a slot frees, so one
                // slow source no longer holds back every source behind it (the 2026-10-11 log showed sources 6-10
                // starting only after the slowest of 1-5). Concurrency is the same SOURCE_BATCH_SIZE; results are applied
                // as they arrive; once enough rows are useful the sources that have not finished are cancelled.
                val slots = Semaphore(SOURCE_BATCH_SIZE)
                // KMK v0.8.24: adaptive per-source limit for this refresh
                val sourceDeadline = ForYouSourceDeadlinePolicy()
                val looserMatchesEnabled = focusDiscovery == null && settings.looser
                val outcomeChannel = Channel<SourceSearchOutcome>(capacity = candidateSources.size.coerceAtLeast(1))
                val enoughRows = AtomicBoolean(false)
                val visibleRowCap = if (dataSaving) {
                    ForYouDataSavingPolicy.SAVING_MAX_VISIBLE_SOURCE_ROWS
                } else {
                    MAX_VISIBLE_SOURCE_ROWS
                }
                // Finish setup before replacing previous rows. Only a worker that starts can
                // publish Loading, and a retry drops failed rows that are now ineligible.
                val scheduledIds = candidateSources.mapTo(HashSet()) { it.id }
                currentCoroutineContext().ensureActive()
                mutableState.update { state ->
                    if (state.resultGeneration != refreshGeneration) return@update state
                    val base = if (retryOnly == null) {
                        state.copy(
                            // Keep references to verified cards only while a refresh can be interrupted.
                            refreshRows = if (forceRefresh && !state.checkingEligibility) {
                                state.items.filter { (source, row) ->
                                    source.id in scheduledIds && row is PersonalRecommendationResult.Success
                                }
                            } else {
                                emptyMap()
                            },
                            items = persistentMapOf(),
                            sourceOrder = persistentListOf(),
                            resting = resting,
                            inFlightSourceOrder = orderedEnabledSources.map { it.id },
                            combinedResult = null,
                            combinedDetailResult = null,
                            sourceStatuses = persistentMapOf(),
                            searchContexts = persistentMapOf(),
                        )
                    } else {
                        state.withoutSourceRows(retryOnly - scheduledIds - paused.map { it.id }.toSet()).copy(
                            combinedResult = retryCombined?.first,
                            combinedDetailResult = retryCombined?.second,
                        )
                    }
                    base.copy(
                        serverWaitDeadlines = windows.filterValues { it.serverWait }.mapValues { it.value.until },
                        checkingEligibility = false,
                        focusAliasMap = focusAliasMap,
                        focusKnownGroups = focusKnownGroups,
                        recentWeights = if (retryOnly == null) matchProfile.recentTagWeights else base.recentWeights,
                        focusPreferredGroups = FocusPickerLayout.preferredGroups(scoringProfile, focusAliasMap),
                    )
                }
                val priorErrors = if (retryOnly == null) {
                    emptyMap()
                } else {
                    mutableState.value.items.mapNotNull { (source, result) ->
                        if (source.id in scheduledIds && result is PersonalRecommendationResult.Error) source.id to result else null
                    }.toMap()
                }
                fun searchContextFor(source: Source) = RecommendationSearchContext(
                    fallbackQuery,
                    topTags,
                    restrictionsJson = Json.encodeToString(
                        ForYouBrowseRestrictions.fromProfile(
                            sourceId = source.id,
                            blockedGroups = profile.blockedGroups,
                            tastes = hiddenTastesBySource[source.id].orEmpty(),
                            aliases = aliasMap,
                            minimumKnownChapterCount = minChapterCount,
                        ),
                    ),
                )

                suspend fun kotlinx.coroutines.CoroutineScope.searchOne(source: Source, isRetry: Boolean): SourceSearchOutcome {
                    // KMK v0.8.24: a source far slower than the others in this refresh ends as an error row instead
                    // of holding the refresh open (on the user's tablet one failing source took 116 s while the other
                    // 13 finished within 6 s). The limit adapts (ForYouSourceDeadlinePolicy), so a slow network is
                    // not cut off. The search runs as a child of this worker so waiting can stop even when the
                    // source is stuck in a call that ignores cancellation; its late result is dropped.
                    // KMK v0.9.0: one detail-page allowance for this source's whole search; the slot is given back
                    // while its detail pages load
                    val enrichmentBudget = EnrichmentBudget(
                        limit = RecommendationEnrichmentCapPolicy.forSource(
                            settings.enrichment,
                            isBoosted = source.id in boostedSourceIds,
                        ),
                        slot = slots,
                    )
                    val running = async {
                        // KMK v0.8.24: one pool per source search, only when looser matches are on
                        val looserPool = if (looserMatchesEnabled) LooserCandidatePool() else EmptyCoroutineContext
                        withContext(enrichmentBudget + looserPool + (focusDiscovery ?: EmptyCoroutineContext)) {
                            withLooserMatches(matchProfile, aliasMap) {
                                searchSource(
                                    source, queryKey, fingerprint, topTags, matchProfile, aliasMap, aliasCandidates,
                                    tasteByKey, visibility, hideKnownManga, leftOutKeys,
                                    forceRefresh = forceRefresh || isRetry || source.id in retryHistory.updated || source.id in due,
                                    source.id in boostedSourceIds,
                                    lastStrategy = if (focusDiscovery == null) strategyMap[source.id] else null,
                                    // KMK v0.8.13
                                    lastRunStatus = if (focusDiscovery == null) lastStatusMap[source.id] else null,
                                    // KMK --> v0.7.26
                                    minChapterCount = minChapterCount,
                                    // KMK <--
                                    // KMK v0.8.2
                                    resultBudget = resultBudget,
                                    latestBudgetState = latestBudgetState,
                                    // KMK <--
                                    refreshGeneration = refreshGeneration,
                                    // A retry or new extension version should reach the provider.
                                    bypassSourceFailureSuppression = isRetry ||
                                        source.id in retryHistory.updated || source.id in due,
                                    dataSaving = dataSaving,
                                )
                            }
                        }
                    }
                    // Waiting is measured in check intervals, so it follows the coroutine clock (also in tests).
                    var waitedMs = 0L
                    var outcome: SourceSearchOutcome? = null
                    try {
                        while (outcome == null) {
                            outcome = withTimeoutOrNull(ForYouSourceDeadlinePolicy.CHECK_INTERVAL_MS) { running.await() }
                            if (outcome == null) {
                                waitedMs += ForYouSourceDeadlinePolicy.CHECK_INTERVAL_MS
                                val limitMs = sourceDeadline.limitMs()
                                if (waitedMs >= limitMs) outcome = ForYouSourceDeadline.timedOut(running, source, limitMs)
                            } else {
                                sourceDeadline.recordFinished(waitedMs)
                            }
                        }
                    } finally {
                        // KMK v0.9.0: this worker must hold its slot again before withPermit lets it go
                        withContext(kotlinx.coroutines.NonCancellable) { enrichmentBudget.reclaim() }
                    }
                    return checkNotNull(outcome)
                }
                val workers = candidateSources.map { source ->
                    launch {
                        ForYouVisibility.process.withVisibleSlot(slots) {
                            if (enoughRows.get()) return@withVisibleSlot

                            // Register this source in the UI as Loading when its search actually starts
                            val initialContext = searchContextFor(source)
                            mutableState.update { state ->
                                if (state.resultGeneration != refreshGeneration) return@update state
                                state.copy(
                                    items = state.items.mutate { map ->
                                        map.keys.filter { it.id == source.id }.forEach { map.remove(it) }
                                        map[source] = PersonalRecommendationResult.Loading
                                    },
                                    waitingRetrySourceIds = state.waitingRetrySourceIds - source.id,
                                    sourceOrder = reconcileSourceOrder(state.sourceOrder, listOf(source)),
                                    searchContexts = state.searchContexts.mutate { map -> map[source.id] = initialContext },
                                )
                            }
                            // KMK v0.8.24: a registration that landed just after the row cap was reached removes itself,
                            // so a stopped source never leaves a spinner behind (see stopUnfinishedSources).
                            if (enoughRows.get()) {
                                stopUnfinishedSources(refreshGeneration, setOf(source.id), priorErrors)
                                return@withVisibleSlot
                            }
                            outcomeChannel.send(searchOne(source, retryOnly != null))
                        }
                    }
                }

                val attempts = mutableMapOf<Long, Int>()
                var received = 0
                while (received < candidateSources.size) {
                    val outcome = outcomeChannel.receive()
                    received++
                    if (outcome.successfulStrategy != null) {
                        synchronized(strategyMap) { strategyMap[outcome.source.id] = outcome.successfulStrategy }
                    } else if (RecommendationStrategyRecoveryPolicy.shouldForgetAfterRun(outcome.status)) {
                        // KMK v0.8.13: a failed/no-result run disproves the persisted strategy hint
                        // for this source -- remove only this source's entry, never the whole map.
                        synchronized(strategyMap) { strategyMap.remove(outcome.source.id) }
                    }
                    val sourceId = outcome.source.id
                    allStatuses[sourceId] = outcome.status
                    val identity = installed?.get(sourceId)
                    if (useWindows && !outcome.fromCache && isOnline()) {
                        val error = (outcome.result as? PersonalRecommendationResult.Error)?.throwable
                        val entry = synchronized(loadLaunchLock) {
                            if (disposed || activeRefreshGeneration.get() != refreshGeneration) return@launch
                            retryWindows.record(sourceId, identity, clock(), error)
                        }
                        if (entry?.automatic == true && sourceId !in manualRetrySourceIds.orEmpty()) {
                            attempts[sourceId] = entry.failures - 1
                        }
                        mutableState.update { state ->
                            if (state.resultGeneration != refreshGeneration) return@update state
                            val waits = state.serverWaitDeadlines - sourceId
                            state.copy(
                                serverWaitDeadlines = if (entry?.serverWait == true) waits + (sourceId to entry.until) else waits,
                            )
                        }
                    }
                    if (focusDiscovery == null && identity != null && !outcome.fromCache &&
                        (retryOnly != null || sourceId in retryHistory.recorded)
                    ) {
                        val failedRetry = retryOnly != null && sourceId in manualRetrySourceIds.orEmpty() &&
                            outcome.result is PersonalRecommendationResult.Error && isOnline()
                        val hidden = synchronized(loadLaunchLock) {
                            if (!isActive || activeRefreshGeneration.get() != refreshGeneration) return@launch
                            val hide = sourceRetryHistory.recordResult(
                                sourceId = sourceId,
                                identity = identity,
                                succeeded = outcome.result is PersonalRecommendationResult.Success,
                                failedRetry = failedRetry,
                            )
                            if (hide) {
                                val cause = (outcome.result as? PersonalRecommendationResult.Error)?.throwable
                                    ?.let(ForYouSourceFailurePolicy::cause) ?: ForYouSourceFailurePolicy.Cause.UNKNOWN
                                mutableState.update { state ->
                                    state.withoutSourceRows(setOf(sourceId))
                                        .copy(resting = state.resting.put(outcome.source, cause))
                                }
                            }
                            hide
                        }
                        if (hidden) {
                            hiddenAfterRetry += sourceId
                            continue
                        }
                    }
                    if (outcome.isUseful) usefulCount++
                    if (outcome.result is PersonalRecommendationResult.Success) endRest(refreshGeneration, outcome.source)
                    updateItem(
                        refreshGeneration,
                        outcome.source,
                        outcome.result,
                        outcome.status,
                        completedSourceResults,
                        sourcePriority,
                        observation = outcome.observation,
                    )
                    if (
                        usefulCount >= visibleRowCap &&
                        mutableState.value.dedupedItems(refreshFocus).values.count {
                            it is PersonalRecommendationResult.Success && !it.isEmpty && !it.isLooser
                        } >= visibleRowCap
                    ) {
                        enoughRows.set(true)
                        workers.forEach { it.cancel() }
                        // KMK v0.8.24: sources stopped mid-search never report; without this their Loading rows stayed,
                        // so the refresh never counted as finished (spinners, and no exposure recorded for it).
                        stopUnfinishedSources(refreshGeneration, scheduledIds, priorErrors)
                        break
                    }
                }
                outcomeChannel.close()
                // KMK <--

                // Adjust statuses to reflect post-dedupe visibility (Shown → HiddenByDuplicateHandling
                // when all of a source's cards were hidden by cross-source display dedupe).
                if (isActive) {
                    val dedupedMap = mutableState.value.dedupedItems()
                    val sourceHasVisible = mutableState.value.items.keys.associate { src ->
                        val result = dedupedMap[src]
                        src.id to (result is PersonalRecommendationResult.Success && !result.isEmpty)
                    }
                    val adjusted = adjustStatusesForDedupe(allStatuses, sourceHasVisible)
                    allStatuses.clear()
                    allStatuses.putAll(adjusted)
                    mutableState.update { state ->
                        if (state.resultGeneration != refreshGeneration) return@update state
                        state.copy(sourceStatuses = state.sourceStatuses.mutate { it.putAll(adjusted - hiddenAfterRetry) })
                    }

                    // KMK v0.8.14-fix1: persist a read-only preview snapshot for Recommendation Settings'
                    // "For You sources" screen once this refresh has at least one visible row -- see
                    // RecommendationForYouPreviewSnapshotStore. Built from already-finalized display state
                    // (dedupedMap/combinedResult), not raw fetch data, so the preview matches exactly what
                    // this run's real For You page shows.
                    if (focusDiscovery == null) persistForYouPreviewSnapshot(dedupedMap)

                    // KMK F2-03 (KFC-V0.8.21-FIX2-CORRECTIVE-RECHECK-AND-RELEASE-PROGRAM) correction:
                    // the EARLIER focusKnownGroups written into State (below, before searchJob was even
                    // launched) snapshotted SourceGenreCatalogCache before this refresh's own per-source
                    // getFilterList() calls (inside searchSource(), one per batch above) had recorded
                    // anything into it -- on a truly fresh process, that snapshot is empty, so a newly
                    // discovered source's genre filters could never appear in the focus picker until an
                    // UNRELATED later refresh happened to re-snapshot a since-populated cache. This
                    // second, later recomputation -- now that every batch's searchSource() calls have
                    // completed and recorded their filter lists -- makes newly discovered criteria
                    // available within the SAME logically requested refresh instead of a hidden second
                    // one. Guarded by isActive (this whole block already is) so a cancelled refresh never
                    // writes a stale/inconsistent focusKnownGroups.
                    val refreshedFocusKnownGroups = buildFocusKnownGroups(
                        groupToAliases,
                        exh.recs.sources.SourceGenreCatalogCache.snapshot(),
                        focusAliasMap,
                    )
                    if (refreshedFocusKnownGroups != focusKnownGroups) {
                        mutableState.update { it.copy(focusKnownGroups = refreshedFocusKnownGroups) }
                    }
                }

                // A superseded refresh may observe cancellation at the batch boundary rather
                // than while awaiting a source. Its partial strategy/status/fit data must not
                // overwrite the newer refresh's durable state.
                if (!isActive) return@launch

                // KMK v0.8.25: after the page is shown, check the chapter counts of every shown pick whose count is unknown,
                // or only the ones on screen while saving data, and take out the ones that are too short
                if (minChapterCount > 0) {
                    val limit = if (dataSaving) ForYouChapterCountCheck.MAX_CHECKS_PER_REFRESH else ForYouChapterCountCheck.MAX_CHECKS_ALL_SHOWN
                    launch { checkShownChapterCounts(refreshGeneration, minChapterCount, limit) }
                }
                ForYouStartupTrace.mark("refresh_finished")
                ForYouRefreshTelemetry.finish(
                    generation = refreshGeneration,
                    evaluatedCandidates = allStatuses.values.sumOf { it.evaluatedCount },
                    visibleCandidates = (mutableState.value.combinedResult as? PersonalRecommendationResult.Success)
                        ?.result?.size ?: 0,
                )
                finishSourceRun(refreshGeneration, attempts) { automaticRetryIds ->
                    if (focusDiscovery == null) {
                        sourcePreferences.recommendationSourceStrategies().set(
                            RecommendationQueryPlanner.serializeStrategies(strategyMap),
                        )
                        val previousStatuses = if (retryOnly != null) {
                            lastStatusMap
                        } else {
                            val enabledIds = orderedEnabledSources.mapTo(HashSet()) { it.id }
                            lastStatusMap.filterKeys { it in enabledIds }
                        }
                        sourcePreferences.recommendationLastSourceRunStatuses().set(
                            RecommendationSourceRunStatusStore.serialize((previousStatuses + allStatuses).values),
                        )
                        val settledStatuses = (allStatuses - automaticRetryIds).values
                        if (settledStatuses.isNotEmpty()) {
                            val current = SourceFitStatsStore.parse(sourcePreferences.recommendationSourceFitStats().get())
                            val topPicks = (mutableState.value.combinedResult as? PersonalRecommendationResult.Success)
                                ?.result.orEmpty().mapTo(HashSet()) { it.manga.source }
                            val updated = SourceFitStatsStore.mergeRun(current, settledStatuses, topPicks)
                            sourcePreferences.recommendationSourceFitStats().set(SourceFitStatsStore.serialize(updated.values))
                        }
                    }
                }

                // The page is settled. Try a few resting sources without showing anything; only one that works again joins.
                if (!useWindows || dataSaving) return@launch
                val held = retryWindows.snapshot(enabledIds, installed.orEmpty(), clock()).active
                val settled = mutableState.value
                if (settled.resultGeneration != refreshGeneration || settled.isLoading || settled.queuedRetrySourceIds.isNotEmpty()) {
                    return@launch
                }
                val recovered = mutableMapOf<Long, RecommendationSourceRunStatus>()
                // Separate from the page: a check that breaks or never answers cannot fail or hold up the finished load.
                val checks = kotlinx.coroutines.SupervisorJob(coroutineContext[Job])
                val checkScope = kotlinx.coroutines.CoroutineScope(coroutineContext + checks)
                for (source in settled.restingSources.filter { it.id !in held }.take(MAX_QUIET_CHECKS)) {
                    if (!isActive || !isOnline() || !ForYouVisibility.process.isVisible) break
                    val outcome = try {
                        ForYouVisibility.process.withVisibleSlot(slots) { checkScope.searchOne(source, true) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        break
                    }
                    if (outcome.fromCache || !isOnline()) continue
                    val error = (outcome.result as? PersonalRecommendationResult.Error)?.throwable
                    val identity = installed?.get(source.id)
                    synchronized(loadLaunchLock) {
                        if (!isActive || disposed || activeRefreshGeneration.get() != refreshGeneration) {
                            checks.cancel()
                            return@launch
                        }
                        retryWindows.record(source.id, identity, clock(), error)
                        if (error == null && identity != null) {
                            sourceRetryHistory.recordResult(source.id, identity, succeeded = true, failedRetry = false)
                        }
                    }
                    if (error != null) continue
                    recovered[source.id] = outcome.status
                    endRest(refreshGeneration, source)
                    if (!outcome.isUseful) continue
                    mutableState.update { state ->
                        if (state.resultGeneration != refreshGeneration) return@update state
                        state.copy(
                            sourceOrder = reconcileSourceOrder(state.sourceOrder, listOf(source))
                                .sortedBy { sourcePriority[it.id] ?: Int.MAX_VALUE }.toPersistentList(),
                            searchContexts = state.searchContexts.mutate { it[source.id] = searchContextFor(source) },
                        )
                    }
                    updateItem(
                        refreshGeneration,
                        source,
                        outcome.result,
                        outcome.status,
                        completedSourceResults,
                        sourcePriority,
                        observation = outcome.observation,
                    )
                }
                checks.complete()
                if (recovered.isEmpty() || !isActive) return@launch
                if (focusDiscovery == null) {
                    val saved = sourcePreferences.recommendationLastSourceRunStatuses()
                    saved.set(
                        RecommendationSourceRunStatusStore.serialize(
                            (RecommendationSourceRunStatusStore.parse(saved.get()) + recovered).values,
                        ),
                    )
                }
                if (minChapterCount > 0) {
                    checkShownChapterCounts(refreshGeneration, minChapterCount, ForYouChapterCountCheck.MAX_CHECKS_PER_REFRESH)
                }
            }
        }
    }

    /**
     * Searches a single source using the query planner. Returns a [SourceSearchOutcome] describing
     * the result, diagnostic status, and the successful query strategy (if any).
     */
    private suspend fun searchSource(
        source: Source,
        queryKey: String,
        fingerprint: String,
        topTags: List<String>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        aliasCandidates: Map<String, List<String>>,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        hideKnownManga: Boolean,
        // KMK --> v0.6.20: always filter seen manga
        seenKeys: Set<SeenMangaKey>,
        // KMK <--
        forceRefresh: Boolean,
        isBoosted: Boolean,
        lastStrategy: RecommendationQueryStrategyType?,
        // KMK v0.8.13: this source's most recently recorded run status, used to decide whether
        // [lastStrategy] is still trustworthy -- see RecommendationStrategyRecoveryPolicy.
        lastRunStatus: RecommendationSourceRunStatus? = null,
        // KMK --> v0.7.26: minimum locally-known chapter count (0 = off)
        minChapterCount: Int = 0,
        // KMK <--
        // KMK v0.8.2: user-configured visible-card budget (raw preference value; validated inside
        // ForYouResultBudgetPolicy.resolve() below, never trusted directly).
        resultBudget: Int = ForYouResultBudgetPolicy.DEFAULT,
        latestBudgetState: LatestExplorationBudgetState = LatestExplorationBudgetState(0),
        // KMK F2-03 corrective slice B: this refresh()'s own resultGeneration, threaded through so
        // SourceGenreCatalogCache.record() can reject a stale, superseded refresh's late-arriving
        // result -- see that call site's own comment and SourceGenreCatalogCache.record's doc.
        refreshGeneration: Long = 0,
        bypassSourceFailureSuppression: Boolean = false,
        // KMK --> v0.8.24: skip the optional extra discovery page while saving data
        dataSaving: Boolean = false,
        // KMK <--
    ): SourceSearchOutcome {
        // KMK --> v0.7.38: load remembered candidates before cache check so they are available for merge
        val remembered = try {
            memoryStore.loadForSourceQuery(source.id, queryKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        // KMK <--
        // KMK --> v0.7.40: load full progress records so the planner can classify retryable failures
        val progressRecords = try {
            progressStore.progressRecords(source.id, queryKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        // KMK <--

        if (!forceRefresh) {
            val cached = loadFromCacheObserved(
                source.id, queryKey, fingerprint, tasteByKey, visibility, hideKnownManga, seenKeys,
                minChapterCount, refreshGeneration,
            )
            if (cached != null) {
                ForYouRefreshTelemetry.cacheHit(refreshGeneration, cached.size)
                val rememberedLanes = remembered.associateBy { it.sourceId to it.url }
                val cachedWithProvenance = cached.map { rec ->
                    val stored = rememberedLanes[rec.manga.source to rec.manga.url]
                    val lane = RecommendationDiscoveryLane.fromStorageKey(stored?.queryStrategy)
                    if (lane == null) rec else rec.copy(lane = lane)
                }
                // KMK --> v0.7.38: merge cached page-1 results with remembered candidates from all pages
                val displayLimit = ForYouResultBudgetPolicy.resolve(resultBudget, isBoosted) // KMK v0.8.2
                val resolvedMemory = resolveMemoryEntries(remembered)
                // Cached cards already passed the known check. Only memory can introduce unchecked IDs.
                val knownIdsForFilter = if (hideKnownManga && resolvedMemory.isNotEmpty()) {
                    val verified = cached.mapTo(HashSet()) { it.manga.id }
                    knownOrUnverifiedIds(resolvedMemory.map { it.first.id }.toSet() - verified)
                } else {
                    emptySet()
                }
                // KMK --> v0.7.41: batch chapter counts across cached + memory so memory candidates
                // are min-chapter filtered by the same shared policy as cached candidates.
                val chapterCountsForFilter = if (minChapterCount > 0 && (cached.isNotEmpty() || resolvedMemory.isNotEmpty())) {
                    val allMangaIds = (cached.map { it.manga.id } + resolvedMemory.map { it.first.id }).distinct()
                    try {
                        knownChapterCounts(allMangaIds)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN) { "Cached-merge chapter-count lookup failed, skipping min-chapter filter" }
                        emptyMap()
                    }
                } else {
                    emptyMap()
                }
                // KMK <--
                // KMK --> v0.7.40 Deliverable A: always merge so cache and memory compete for slots
                val cacheExposure = buildExposureRerankContext(
                    source.id,
                    cachedWithProvenance + resolvedMemory.map { PersonalRecommendation(it.first, 0.0, emptyList()) },
                    tasteByKey,
                )
                val latestSlots = latestDisplaySlots(displayLimit, dataSaving)
                val explorationSlots = explorationDisplaySlots(displayLimit, dataSaving)
                val placements = mutableMapOf<Long, ForYouSourcePlacement>()
                val merged = RecommendationCandidateMemoryRanker.merge(
                    resolvedMemory, cachedWithProvenance, profile, aliasMap,
                    tasteByKey, visibility, seenKeys, knownIdsForFilter, displayLimit,
                    // KMK --> v0.7.41: apply min-chapter policy in the merge too
                    minChapterCount, chapterCountsForFilter,
                    // KMK <--
                    exposureByKey = cacheExposure.exposureByKey,
                    interactions = cacheExposure.interactions,
                    exposureNow = cacheExposure.now,
                    exposureWindowDays = cacheExposure.windowDays,
                    restSkipped = cacheExposure.restSkipped,
                    allowNeutralLatest = latestSlots > 0,
                    allowNeutralExploration = explorationSlots > 0,
                    latestSlots = latestSlots,
                    explorationSlots = explorationSlots,
                    onPlacement = { rec, placement -> placements[rec.manga.id] = placement },
                    focus = currentCoroutineContext()[RecommendationFocusPolicy.Discovery],
                ).map { it.withPlacement(placements[it.manga.id]) }
                // KMK <--
                if (merged.isNotEmpty()) {
                    return SourceSearchOutcome(
                        source = source,
                        result = PersonalRecommendationResult.Success(merged),
                        successfulStrategy = null,
                        status = RecommendationSourceRunStatus(
                            sourceId = source.id,
                            status = RecommendationSourceStatus.Shown,
                            visibleCount = merged.size,
                            evaluatedCount = progressRecords.sumOf { it.rawCount }.coerceAtLeast(0),
                        ),
                        isUseful = true,
                        fromCache = true,
                    )
                }
            }
        }

        val displayLimit = ForYouResultBudgetPolicy.resolve(resultBudget, isBoosted) // KMK v0.8.2
        // KMK --> v0.7.34: enrichment cap is user-configurable; boosted sources always get 2×
        val enrichLimit = RecommendationEnrichmentCapPolicy.forSource(searchSettings().enrichment, isBoosted)
        // KMK <--
        val rawCap = displayLimit * RAW_CANDIDATE_MULTIPLIER
        val minUseful = if (isBoosted) {
            RecommendationQueryPlanner.MIN_USEFUL_RESULTS_BOOSTED
        } else {
            RecommendationQueryPlanner.MIN_USEFUL_RESULTS_NORMAL
        }

        // KMK v0.8.13: a persisted strategy is only a hint -- resolve it through the recovery policy
        // first so a stale terminal TEXT_ONLY_TOP_TAGS lock or a strategy already disproved by a
        // recent failed run does not skip the strict-to-lenient chain.
        val effectiveStrategy = resolveEffectiveStrategy(lastStrategy, progressRecords, remembered.size, lastRunStatus)
        val defaultPlans = RecommendationQueryPlanner.buildPlans(topTags, effectiveStrategy)
        val focus = currentCoroutineContext()[RecommendationFocusPolicy.Discovery]
        val planCap = if (dataSaving) ForYouDataSavingPolicy.SAVING_MAX_PLANS_PER_SOURCE else RecommendationQueryPlanner.MAX_STRATEGIES_PER_SOURCE
        val plans = focus?.plans(defaultPlans, source.id, refreshGeneration, planCap) ?: defaultPlans
        // KMK v0.8.10-fix2: widened from Exception? to Throwable? -- this loop previously only
        // caught Exception, so a broken/incompatible extension's LinkageError (e.g. the confirmed
        // NoClassDefFoundError: okhttp3.zstd.Zstd from the Asura Scans extension constructing its
        // HTTP client) was never caught here at all and crashed the whole For You load. See the new
        // catch(Error) branch below and RecommendationErrorClassifier.isRecoverableSourceFailure.
        val personalized = runPersonalizedPlans(
            source = source,
            queryKey = queryKey,
            fingerprint = fingerprint,
            topTags = topTags,
            profile = profile,
            aliasMap = aliasMap,
            aliasCandidates = aliasCandidates,
            tasteByKey = tasteByKey,
            visibility = visibility,
            hideKnownManga = hideKnownManga,
            seenKeys = seenKeys,
            forceRefresh = forceRefresh,
            isBoosted = isBoosted,
            lastStrategy = lastStrategy,
            lastRunStatus = lastRunStatus,
            minChapterCount = minChapterCount,
            resultBudget = resultBudget,
            latestBudgetState = latestBudgetState,
            refreshGeneration = refreshGeneration,
            bypassSourceFailureSuppression = bypassSourceFailureSuppression,
            dataSaving = dataSaving,
            remembered = remembered,
            displayLimit = displayLimit,
            enrichLimit = enrichLimit,
            rawCap = rawCap,
            minUseful = minUseful,
            plans = plans,
        )
        if (personalized.outcome != null) return personalized.outcome
        var hadRawResults = personalized.hadRawResults
        var lastError = personalized.lastError

        // Bounded Latest exploration lane.
        // Bounded Latest exploration lane.
        // Deliberately placed AFTER the full personalized strict-to-lenient chain and BEFORE the
        // existing Popular fallback, so:
        //   - personalized relevance remains the dominant lane and is never pre-empted;
        //   - Latest gets its chance before Popular, which is the whole point of the lane (Popular is
        //     a historical-prominence signal and is exactly what over-exposes familiar titles);
        //   - the existing Popular fallback contract is untouched for every source where Latest is
        //     unsupported, empty, failing, or out of budget.
        // Its failure can never alter `lastError` (which belongs to the personalized chain) and can
        // never suppress the Popular fallback below.
        val latest = tryLatestCatalogueLane(
            source, queryKey, fingerprint, topTags, profile, aliasMap, tasteByKey, visibility,
            seenKeys, hideKnownManga, minChapterCount, enrichLimit, displayLimit, rawCap,
            remembered, hadRawResults, lastError, latestBudgetState,
        )
        if (latest.outcome != null) return latest.outcome
        hadRawResults = latest.hadRawResults

        // KMK v0.8.13: extracted -- see tryCatalogueFallback's KDoc for the affected-source false
        // no-match investigation this addresses (unchanged from v0.8.12 other than the extraction
        // itself and the v0.8.13 QUERY_STRATEGY diagnostics recording added in Phase D).
        val fallback = tryCatalogueFallback(
            source, queryKey, fingerprint, topTags, profile, aliasMap, tasteByKey, visibility,
            seenKeys, hideKnownManga, minChapterCount, enrichLimit, displayLimit, rawCap,
            remembered, hadRawResults, lastError,
            allowAfterFilteredSearch = !dataSaving,
            dataSaving = dataSaving,
        )
        if (fallback.outcome != null) return fallback.outcome
        hadRawResults = fallback.hadRawResults

        return finalEmptyOutcome(source, hadRawResults, lastError)
    }

    private data class PersonalizedPlanSearchOutcome(
        val outcome: SourceSearchOutcome?,
        val hadRawResults: Boolean,
        val lastError: Throwable?,
    )

    /**
     * Runs the personalized query plan chain separately from the source orchestration method.
     *
     * Keeping the plan loop behind this owner-local seam prevents the orchestration method from
     * exceeding Android's compiler instruction limit while preserving the existing per-source
     * cancellation and recoverable-error boundaries.
     */
    private data class LaterPageAllowance(var pages: Int, var candidates: Int) {
        val available: Boolean get() = pages > 0 && candidates > 0
    }

    private data class PersonalizedPlanAttemptResult(
        val outcome: SourceSearchOutcome?,
        val hadRawResults: Boolean,
        val lastError: Throwable?,
        val shouldContinue: Boolean,
    )

    private suspend fun runPersonalizedPlans(
        source: Source,
        queryKey: String,
        fingerprint: String,
        topTags: List<String>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        aliasCandidates: Map<String, List<String>>,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        hideKnownManga: Boolean,
        seenKeys: Set<SeenMangaKey>,
        forceRefresh: Boolean,
        isBoosted: Boolean,
        lastStrategy: RecommendationQueryStrategyType?,
        lastRunStatus: RecommendationSourceRunStatus?,
        minChapterCount: Int,
        resultBudget: Int,
        latestBudgetState: LatestExplorationBudgetState,
        refreshGeneration: Long,
        bypassSourceFailureSuppression: Boolean,
        dataSaving: Boolean,
        remembered: List<RecommendationCandidateMemoryEntry>,
        displayLimit: Int,
        enrichLimit: Int,
        rawCap: Int,
        minUseful: Int,
        plans: List<RecommendationQueryPlan>,
    ): PersonalizedPlanSearchOutcome {
        var lastError: Throwable? = null
        var hadRawResults = false
        val admitted = linkedMapOf<Pair<Long, String>, PersonalRecommendation>()
        val contributions = mutableListOf<ForYouNaturalRequestObservation.Contribution>()
        val focus = currentCoroutineContext()[RecommendationFocusPolicy.Discovery]
        val additionalPages = if (dataSaving || focus?.usesSeparateQueries == true) {
            0
        } else {
            exh.recs.memory.DiscoveryEffortLevel.resolve(searchSettings().effort)
                .additionalPagesPerRefresh
        }
        val discoveryAllowance = LaterPageAllowance(
            pages = additionalPages,
            candidates = exh.recs.memory.RecommendationDiscoveryCandidateBudgetPolicy.resolve(
                searchSettings().candidates,
            ),
        )

        // KMK --> v0.8.24: while saving data a source gets at most a couple of query strategies (the best-known
        // one first), instead of retrying with every remaining strategy
        val effectivePlans = if (dataSaving) plans.take(ForYouDataSavingPolicy.SAVING_MAX_PLANS_PER_SOURCE) else plans
        // KMK <--
        for ((index, plan) in effectivePlans.withIndex()) {
            if (!currentCoroutineContext().isActive) {
                return PersonalizedPlanSearchOutcome(
                    outcome = SourceSearchOutcome(
                        source,
                        PersonalRecommendationResult.Success(emptyList()),
                        null,
                        RecommendationSourceRunStatus(source.id, RecommendationSourceStatus.NoMatches),
                        false,
                    ),
                    hadRawResults = hadRawResults,
                    lastError = lastError,
                )
            }
            val attempt = executePersonalizedPlan(
                source = source,
                queryKey = queryKey,
                fingerprint = fingerprint,
                topTags = topTags,
                profile = profile,
                aliasMap = aliasMap,
                aliasCandidates = aliasCandidates,
                tasteByKey = tasteByKey,
                visibility = visibility,
                hideKnownManga = hideKnownManga,
                seenKeys = seenKeys,
                forceRefresh = forceRefresh,
                isBoosted = isBoosted,
                lastStrategy = lastStrategy,
                lastRunStatus = lastRunStatus,
                minChapterCount = minChapterCount,
                resultBudget = resultBudget,
                latestBudgetState = latestBudgetState,
                refreshGeneration = refreshGeneration,
                bypassSourceFailureSuppression = bypassSourceFailureSuppression && index == 0,
                dataSaving = dataSaving,
                remembered = remembered,
                displayLimit = displayLimit,
                enrichLimit = enrichLimit,
                rawCap = rawCap,
                minUseful = minUseful,
                plan = plan,
                isLastPlan = index == effectivePlans.lastIndex,
                admitted = admitted,
                contributions = contributions,
                discoveryAllowance = discoveryAllowance,
            )
            hadRawResults = hadRawResults || attempt.hadRawResults
            // A suppressed follow-up would hide the actual timeout or server response.
            lastError = attempt.lastError
            val failure = lastError?.let(ForYouSourceFailurePolicy::original)
            if (failure is java.io.IOException || failure is eu.kanade.tachiyomi.network.HttpException ||
                failure is LinkageError || failure?.let(ForYouSourceFailurePolicy::cause) == ForYouSourceFailurePolicy.Cause.SITE_CHECK
            ) {
                break
            }
            if (attempt.outcome != null) {
                return PersonalizedPlanSearchOutcome(
                    outcome = attempt.outcome,
                    hadRawResults = hadRawResults,
                    lastError = lastError,
                )
            }
            if (attempt.shouldContinue) continue
        }

        val partial = if (admitted.isEmpty()) {
            emptyList()
        } else {
            val exposure = buildExposureRerankContext(source.id, admitted.values.toList(), tasteByKey)
            mergeFreshAndRememberedCandidates(
                remembered, admitted.values.toList(), profile, aliasMap, tasteByKey, visibility, seenKeys,
                emptySet(), displayLimit, minChapterCount, hideKnownManga, exposure, dataSaving,
            )
        }
        if (partial.isNotEmpty()) {
            saveQualifiedSlate(source.id, queryKey, fingerprint, partial, null)
        }
        return PersonalizedPlanSearchOutcome(
            outcome = partial.takeIf { it.isNotEmpty() }?.let {
                SourceSearchOutcome(
                    source,
                    PersonalRecommendationResult.Success(it),
                    null,
                    RecommendationSourceRunStatus(source.id, RecommendationSourceStatus.Shown, visibleCount = it.size),
                    true,
                    observation = contributions.toList(),
                )
            },
            hadRawResults = hadRawResults,
            lastError = lastError,
        )
    }

    /**
     * One strategy attempt's inputs. The attempt runs as several small functions on this object, so each
     * pause saves only a few values. A single function holding every input and local grew to over 18,000
     * instructions with hundreds of registers, too large for Android's compilers, and ran only in the
     * fallback interpreter (tablet crash on refresh, 2026-12-22).
     */
    private class PersonalizedPlanRequest(
        val source: Source,
        val queryKey: String,
        val fingerprint: String,
        val topTags: List<String>,
        val profile: TasteProfile,
        val aliasMap: Map<String, String>,
        val aliasCandidates: Map<String, List<String>>,
        val tasteByKey: Map<MangaTasteKey, MangaTaste>,
        val visibility: RatedMangaVisibility,
        val hideKnownManga: Boolean,
        val seenKeys: Set<SeenMangaKey>,
        val forceRefresh: Boolean,
        val isBoosted: Boolean,
        val lastStrategy: RecommendationQueryStrategyType?,
        val lastRunStatus: RecommendationSourceRunStatus?,
        val minChapterCount: Int,
        val resultBudget: Int,
        val latestBudgetState: LatestExplorationBudgetState,
        val refreshGeneration: Long,
        val bypassSourceFailureSuppression: Boolean,
        val dataSaving: Boolean,
        val remembered: List<RecommendationCandidateMemoryEntry>,
        val displayLimit: Int,
        val enrichLimit: Int,
        val rawCap: Int,
        val minUseful: Int,
        val plan: RecommendationQueryPlan,
        val isLastPlan: Boolean,
        val admitted: MutableMap<Pair<Long, String>, PersonalRecommendation>,
        val contributions: MutableList<ForYouNaturalRequestObservation.Contribution>,
        val discoveryAllowance: LaterPageAllowance,
    ) {
        var hadRawResults = false
    }

    private suspend fun executePersonalizedPlan(
        source: Source,
        queryKey: String,
        fingerprint: String,
        topTags: List<String>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        aliasCandidates: Map<String, List<String>>,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        hideKnownManga: Boolean,
        seenKeys: Set<SeenMangaKey>,
        forceRefresh: Boolean,
        isBoosted: Boolean,
        lastStrategy: RecommendationQueryStrategyType?,
        lastRunStatus: RecommendationSourceRunStatus?,
        minChapterCount: Int,
        resultBudget: Int,
        latestBudgetState: LatestExplorationBudgetState,
        refreshGeneration: Long,
        bypassSourceFailureSuppression: Boolean,
        dataSaving: Boolean,
        remembered: List<RecommendationCandidateMemoryEntry>,
        displayLimit: Int,
        enrichLimit: Int,
        rawCap: Int,
        minUseful: Int,
        plan: RecommendationQueryPlan,
        isLastPlan: Boolean,
        admitted: MutableMap<Pair<Long, String>, PersonalRecommendation>,
        contributions: MutableList<ForYouNaturalRequestObservation.Contribution>,
        discoveryAllowance: LaterPageAllowance,
    ): PersonalizedPlanAttemptResult = PersonalizedPlanRequest(
        source,
        queryKey,
        fingerprint,
        topTags,
        profile,
        aliasMap,
        aliasCandidates,
        tasteByKey,
        visibility,
        hideKnownManga,
        seenKeys,
        forceRefresh,
        isBoosted,
        lastStrategy,
        lastRunStatus,
        minChapterCount,
        resultBudget,
        latestBudgetState,
        refreshGeneration,
        bypassSourceFailureSuppression,
        dataSaving,
        remembered,
        displayLimit,
        enrichLimit,
        rawCap,
        minUseful,
        plan,
        isLastPlan,
        admitted,
        contributions,
        discoveryAllowance,
    ).runPlan()

    private suspend fun PersonalizedPlanRequest.runPlan(): PersonalizedPlanAttemptResult {
        var lastError: Throwable? = null
        if (!currentCoroutineContext().isActive) {
            return PersonalizedPlanAttemptResult(
                outcome = SourceSearchOutcome(
                    source,
                    PersonalRecommendationResult.Success(emptyList()),
                    null,
                    RecommendationSourceRunStatus(source.id, RecommendationSourceStatus.NoMatches),
                    false,
                ),
                hadRawResults = hadRawResults,
                lastError = lastError,
                shouldContinue = false,
            )
        }
        try {
            return searchPlan()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // KMK v0.8.10-fix7: both source calls above now use
            // getOrThrowSourceRuntimeException(), so a recoverable extension-linkage failure
            // (e.g. NoClassDefFoundError) reaches this primary catch as
            // RecoverableSourceRuntimeException (an Exception), not as a raw Error. This is the
            // main containment path now, not the defensive catch(Error) below.
            lastError = e
        } catch (e: Error) {
            // KMK v0.8.10-fix7: defensive-only guard for any remaining path that has not been
            // migrated to getOrThrowSourceRuntimeException() -- SourceRuntime.run() itself
            // already rethrows CancellationException and any genuinely fatal Error directly
            // from *inside* its run()/runBlockingSourceCall() blocks (they never reach this
            // catch clause from there). KMK v0.8.12-fix1 correction: that guarantee does not
            // cover this whole try block -- enrichment, scoring, and memory/DB lookups between
            // the SourceRuntime calls run outside SourceRuntime's boundary but still inside this
            // try, so an unconditional `catch (e: Error)` here previously swallowed every Error
            // subtype unconditionally, including OutOfMemoryError/StackOverflowError/ThreadDeath.
            // rethrowIfFatal() rethrows anything that is not a recoverable per-source failure
            // (i.e. everything except LinkageError and its subtypes) before this branch ever
            // records it as a per-source lastError.
            rethrowIfFatal(e)
            lastError = e
        }

        return PersonalizedPlanAttemptResult(
            outcome = null,
            hadRawResults = hadRawResults,
            lastError = lastError,
            shouldContinue = false,
        )
    }

    private suspend fun PersonalizedPlanRequest.searchPlan(): PersonalizedPlanAttemptResult {
        // KMK v0.8.10-fix4: routed through SourceRuntime instead of a local
        // try/catch(Exception) -- a recoverable failure (ordinary Exception or an extension
        // LinkageError such as the confirmed Asura Scans NoClassDefFoundError) now also
        // gets recorded in SourceRuntimeFailureRegistry, not just silently swallowed.
        val filterListResult = SourceRuntime.run(
            source,
            SourceRuntimeOperation.FilterList,
            coroutineDispatcher,
            bypassSuppression = bypassSourceFailureSuppression,
        ) {
            getFilterList()
        }
        // KMK C3 (E4.3): free byproduct of the FilterList fetch this call site already makes
        // for search-query purposes -- records this source's genre-like filter labels into
        // the process-lifetime focus criterion catalog cache, no extra network call. See
        // SourceGenreCatalogCache's own doc for why this is "not limited to currently loaded
        // recommendation results."
        //
        // KMK F2-03 corrective slice B: passes the raw Result (not an already-collapsed
        // FilterList) so record() can distinguish a genuinely successful empty extraction
        // (prunes stale labels) from a fetch failure (retains the last known-good labels) --
        // see SourceGenreCatalogCache.record's own doc. refreshGeneration is this whole
        // refresh()'s own resultGeneration, captured once before any per-source search began
        // (see refresh()'s own comment on refreshGeneration), so a stale, superseded refresh's
        // late-arriving result can never overwrite a newer refresh's fresher one for the same
        // source.
        exh.recs.sources.SourceGenreCatalogCache.record(source.id, refreshGeneration, filterListResult)
        val filterList = filterListResult.getOrElse { FilterList() }
        val searchParams = GenreFilterMapper.buildSearch(
            filterList,
            plan.tags,
            aliasCandidates,
            plan.forceTextOnly,
            // KMK --> v0.7.0: Phase 7 — push blocked tags as exclusion filters
            blockedGenres = profile.blockedGroups.toList(),
            aliasMap = aliasMap,
            // KMK <--
        )

        val filtersJson = serializeRecommendationFilters(searchParams.filters, filterSerializer)
        if (currentCoroutineContext().isActive) {
            mutableState.update { state ->
                val current = state.searchContexts[source.id]
                if (state.resultGeneration != refreshGeneration || current == null) return@update state
                val search = current.copy(textQuery = searchParams.textQuery, topTags = plan.tags, filtersJson = filtersJson)
                state.copy(searchContexts = state.searchContexts.mutate { it[source.id] = search })
            }
        }

        // KMK v0.8.10-fix7: routed through SourceRuntime instead of a raw call inside
        // withContext -- getOrThrowSourceRuntimeException() converts a recoverable failure
        // (which may be a raw LinkageError, an Error not an Exception) into
        // RecoverableSourceRuntimeException so the existing outer catch(Exception) below
        // records it as lastError through the primary containment path, not the defensive
        // catch(Error) below. A genuinely fatal error or CancellationException still
        // propagates directly out of SourceRuntime.run() itself, before ever reaching this
        // line.
        val concreteQuery = plan.type.name + ":" + searchParams.textQuery + ":" + filtersJson
        val observationQuery = if (naturalObservationEnabled()) concreteQuery else ""
        val pageCursorDigest = MessageDigest.getInstance("SHA-256").digest(concreteQuery.toByteArray()).joinToString("") {
            "%02x".format(it)
        }
        val discoveryKey = "$queryKey:pages:$pageCursorDigest"
        var currentProgressRecords = if (!discoveryAllowance.available) {
            emptyList()
        } else {
            try {
                progressStore.progressRecords(source.id, discoveryKey)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
        val pageRequest = naturalObservation.requestStart(
            refreshGeneration,
            source.id,
            observationQuery,
            fingerprint,
            1,
        )
        val page = runObservedPersonalizedSearch(
            source,
            searchParams,
            1,
            pageRequest,
            bypassSourceFailureSuppression,
        )

        val rawSMangas = RecommendationRawCandidatePolicy.distinctWithinLimit(page.mangas, rawCap) { it.url }
        if (rawSMangas.isNotEmpty()) hadRawResults = true

        // KMK v0.8.13: extracted -- identical raw-manga-to-scored-recommendations pipeline
        // used by both this plan loop and the catalogue fallback (see processRawCandidates).
        val discoveryEnabled = discoveryAllowance.available &&
            page.hasNextPage &&
            (currentProgressRecords.isEmpty() || RecommendationDiscoveryPlanner.nextPageToProbe(currentProgressRecords, clock()) != null)
        val pageOneEnrichLimit = if (discoveryEnabled) enrichLimit - enrichLimit / 2 else enrichLimit
        val processed = processRawCandidates(
            source, rawSMangas, tasteByKey, visibility, seenKeys, minChapterCount,
            hideKnownManga, pageOneEnrichLimit, displayLimit, profile, aliasMap,
        )
        val localized = processed.localized
        val knownIds = processed.knownIds
        val scoredCount = processed.scoredCount
        val recommendations = processed.recommendations

        // KMK --> v0.7.38: upsert page-1 results to memory + try additional page
        // memoryStore.upsertBatch already rethrows CancellationException and swallows
        // ordinary exceptions internally (RecommendationCandidateMemoryStore); this
        // try/catch only guards against a future change to that internal contract.
        try {
            memoryStore.upsertBatch(
                sourceId = source.id,
                querySignature = queryKey,
                queryTags = topTags,
                queryStrategy = plan.type.name,
                page = 1,
                profileFingerprint = fingerprint,
                recommendations = recommendations,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        }
        for (recommendation in recommendations) {
            val key = recommendation.manga.source to recommendation.manga.url
            admitted.merge(key, recommendation) { previous, current ->
                if (current.score > previous.score) current else previous
            }
        }
        pageRequest?.let {
            contributions += ForYouNaturalRequestObservation.Contribution(
                it,
                recommendations.map { rec -> rec.manga.source to rec.manga.url }.toSet(),
            )
        }
        // Retain short results for the next strategy. When a viable later page is available,
        // let this strategy use the reserved enrichment allowance before moving on.
        val separateFocusQueries = currentCoroutineContext()[RecommendationFocusPolicy.Discovery]?.usesSeparateQueries == true
        val underfilled = (admitted.size < minUseful || separateFocusQueries) && !isLastPlan
        if (underfilled && (!discoveryEnabled || rawSMangas.isEmpty())) {
            return PersonalizedPlanAttemptResult(null, hadRawResults, null, shouldContinue = true)
        }
        try {
            progressStore.recordProgress(
                sourceId = source.id,
                querySignature = queryKey,
                queryTags = topTags,
                queryStrategy = plan.type.name,
                page = 1,
                profileFingerprint = fingerprint,
                rawCount = rawSMangas.size,
                localizedCount = localized.size,
                scoredCount = scoredCount,
                visibleCount = recommendations.size,
                filteredCount = rawSMangas.size - localized.size,
                status = when {
                    recommendations.isNotEmpty() -> RecommendationDiscoveryProgress.STATUS_SUCCESS
                    rawSMangas.isNotEmpty() -> RecommendationDiscoveryProgress.STATUS_FILTERED
                    else -> RecommendationDiscoveryProgress.STATUS_EMPTY
                },
            )
            // Keep the planner's local snapshot in step with the page-1 write. Without
            // this, a fresh query has an empty pre-refresh snapshot and cannot schedule
            // its first additional page until a later refresh, regardless of the user's
            // configured discovery effort.
            currentProgressRecords = currentProgressRecords
                .filterNot { it.page == 1 }
                .plus(
                    RecommendationDiscoveryProgress(
                        sourceId = source.id,
                        querySignature = discoveryKey,
                        queryTagsJson = topTags.joinToString(","),
                        queryStrategy = plan.type.name,
                        page = 1,
                        evaluatedAt = clock(),
                        rawCount = rawSMangas.size,
                        localizedCount = localized.size,
                        scoredCount = scoredCount,
                        visibleCount = recommendations.size,
                        filteredCount = rawSMangas.size - localized.size,
                        status = when {
                            recommendations.isNotEmpty() -> RecommendationDiscoveryProgress.STATUS_SUCCESS
                            rawSMangas.isNotEmpty() -> RecommendationDiscoveryProgress.STATUS_FILTERED
                            else -> RecommendationDiscoveryProgress.STATUS_EMPTY
                        },
                        errorMessage = null,
                        profileFingerprint = fingerprint,
                    ),
                )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        }
        // KMK <--

        discoverLaterPlanPages(searchParams, discoveryKey, observationQuery, currentProgressRecords, discoveryEnabled, rawSMangas, recommendations)
        if (underfilled && admitted.size < minUseful) {
            return PersonalizedPlanAttemptResult(null, hadRawResults, null, shouldContinue = true)
        }
        // KMK <--
        return finishPlan(recommendations, knownIds, pageRequest)
    }

    /** Probes later pages and adds what they find to [PersonalizedPlanRequest.admitted] and its contributions. */
    private suspend fun PersonalizedPlanRequest.discoverLaterPlanPages(
        searchParams: GenreFilterMapper.SearchParams,
        discoveryKey: String,
        observationQuery: String,
        pageOneProgress: List<RecommendationDiscoveryProgress>,
        discoveryEnabled: Boolean,
        rawSMangas: List<SManga>,
        recommendations: List<PersonalRecommendation>,
    ) {
        // A refresh shares one page and candidate allowance across this source's strategies.
        // Recheck the request's frontier after each page to respect backoff and the last page.
        var currentProgressRecords = pageOneProgress
        val additionalPageResults = mutableListOf<PersonalRecommendation>()
        val additionalContributions = mutableListOf<ForYouNaturalRequestObservation.Contribution>()
        if (
            discoveryEnabled &&
            RecommendationAdditionalPagePolicy.shouldDiscoverAdditionalPage(
                planType = plan.type,
                pageOneRawCount = rawSMangas.size,
                pageOneVisibleCount = recommendations.size,
                lastError = null,
            )
        ) {
            val plannedPages = RecommendationDiscoveryPlanner.planAdditionalPages(
                progressRecords = currentProgressRecords,
                maxAdditionalPages = discoveryAllowance.pages,
                nowMs = clock(),
            )
            for ((iteration, plannedPage) in plannedPages.withIndex()) {
                if (!currentCoroutineContext().isActive) break
                // The planner assumes each earlier probe succeeds. Reconcile that plan
                // against the persisted frontier before each probe so a retryable,
                // blocked, or exhausted result never causes a later page to be probed.
                val nextPage = RecommendationDiscoveryPlanner.nextPageToProbe(
                    currentProgressRecords,
                    clock(),
                ) ?: break
                if (nextPage != plannedPage) break
                val additionalPage = discoverAdditionalPageObserved(
                    source = source,
                    progressRecords = currentProgressRecords,
                    queryKey = discoveryKey,
                    topTags = topTags,
                    fingerprint = fingerprint,
                    queryStrategy = plan.type.name,
                    searchParams = searchParams,
                    tasteByKey = tasteByKey,
                    visibility = visibility,
                    seenKeys = seenKeys,
                    profile = profile,
                    aliasMap = aliasMap,
                    minChapterCount = minChapterCount,
                    // KMK --> v0.7.41 follow-up
                    hideKnownManga = hideKnownManga,
                    // KMK <--
                    candidateBudget = discoveryAllowance.candidates,
                    refreshGeneration = refreshGeneration,
                    observationQuery = observationQuery,
                    enrichLimit = enrichLimit,
                )
                val (pageResults, probedPage, consumedCandidateCount) = additionalPage
                additionalPage.observation?.let(additionalContributions::add)
                if (probedPage == 0) break
                discoveryAllowance.pages--
                discoveryAllowance.candidates -= consumedCandidateCount
                if (pageResults.isNotEmpty()) {
                    additionalPageResults += pageResults
                    // memoryStore.upsertBatch already rethrows CancellationException and
                    // swallows ordinary exceptions internally; this try/catch only guards
                    // against a future change to that internal contract.
                    try {
                        memoryStore.upsertBatch(
                            sourceId = source.id,
                            querySignature = queryKey,
                            queryTags = topTags,
                            queryStrategy = plan.type.name,
                            page = probedPage,
                            profileFingerprint = fingerprint,
                            recommendations = pageResults,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                    }
                }
                // The candidate budget is an aggregate per-refresh bound. Do not continue
                // probing planned pages after the bound is exhausted; a zero budget would
                // otherwise still create a page probe with no candidates to process. The
                // check follows the memory upsert so the final allowed page is retained.
                if (discoveryAllowance.candidates <= 0 || !additionalPage.mayAdvance) break
                if (iteration + 1 < plannedPages.size) {
                    currentProgressRecords = try {
                        val pageOne = currentProgressRecords.filter { it.page == 1 }
                        pageOne + progressStore.progressRecords(source.id, discoveryKey).filter { it.page > 1 }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        currentProgressRecords
                    }
                }
            }
        }
        for (rec in additionalPageResults) admitted.putIfAbsent(rec.manga.source to rec.manga.url, rec)
        contributions.addAll(additionalContributions)
    }

    private suspend fun PersonalizedPlanRequest.finishPlan(
        recommendations: List<PersonalRecommendation>,
        knownIds: Set<Long>,
        pageRequest: ForYouNaturalRequestObservation.Request?,
    ): PersonalizedPlanAttemptResult {
        try {
            memoryStore.pruneIfNeeded(source.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        }

        // KMK v0.8.13: extracted -- identical remembered+fresh merge pipeline used by both
        // this plan loop and the catalogue fallback (see mergeFreshAndRememberedCandidates).
        // Every admitted page competes in the same merge and final visibility check.
        val allNew = admitted.values.toList()
        // Bounded additive
        // Latest augmentation -- see tryAdditiveLatestAugmentation's KDoc for why this is the
        // structural fix for "Latest does not run when personalized results already exist".
        // Only ever reached from this success path (mutually exclusive with the
        // hadRawResults == false rescue path further below), and shares the same per-refresh
        // budget pool, so total Latest source-touches per refresh stay bounded either way.
        val latestAdditive = tryAdditiveLatestAugmentation(
            source, queryKey, fingerprint, topTags, profile, aliasMap, tasteByKey, visibility,
            seenKeys, hideKnownManga, minChapterCount, enrichLimit, displayLimit, rawCap,
            latestBudgetState = latestBudgetState,
            excludeMangaIds = allNew.mapNotNull { it.manga.id.takeIf { id -> id != 0L } }.toSet(),
        )
        // Bounded soft
        // reordering by local exposure history -- see ExposureRerankContext/
        // RecommendationDisplayReranker. Batched once per source (not once per card); a
        // failed lookup fails open to no reordering (ExposureRerankContext.NONE), never to
        // hiding results. "Interacted" is derived live from favorite + existing taste data
        // already loaded for this refresh -- not a stored copy -- so it is always current.
        // KMK v0.8.25: a few "because you loved" / "something different" cards, bounded per refresh
        val explorationAdditive = tryAdditiveExplorationAugmentation(
            source, queryKey, fingerprint, topTags, profile, aliasMap, tasteByKey, visibility,
            seenKeys, hideKnownManga, minChapterCount, enrichLimit, displayLimit, rawCap,
            state = latestBudgetState,
            excludeMangaIds = (allNew + latestAdditive).mapNotNull { it.manga.id.takeIf { id -> id != 0L } }.toSet(),
        )
        val candidatePool = allNew + latestAdditive + explorationAdditive
        val exposureContext = buildExposureRerankContext(source.id, candidatePool, tasteByKey)
        val mergedRecommendations = mergeFreshAndRememberedCandidates(
            remembered, candidatePool, profile, aliasMap, tasteByKey, visibility, seenKeys,
            knownIds, displayLimit, minChapterCount, hideKnownManga, exposureContext,
            dataSaving = dataSaving,
        )

        // KMK v0.8.24: nothing to show yet. Previously the last search step returned its empty result here, so the
        // Latest lane and the Popular fallback after the search chain never ran for a source whose searches found
        // nothing. Hand back to the chain instead; searchSource then tries them and decides the final status.
        if (mergedRecommendations.isEmpty()) {
            return PersonalizedPlanAttemptResult(
                outcome = null,
                hadRawResults = hadRawResults,
                lastError = null,
                shouldContinue = true,
            )
        }

        val singleQueryResult = contributions.size == 1 && mergedRecommendations.all { shown ->
            recommendations.any { it.manga.id == shown.manga.id }
        }
        saveQualifiedSlate(source.id, queryKey, fingerprint, mergedRecommendations, pageRequest.takeIf { singleQueryResult })
        val status = RecommendationSourceRunStatus(
            sourceId = source.id,
            status = if (mergedRecommendations.isNotEmpty()) {
                RecommendationSourceStatus.Shown
            } else if (hadRawResults) {
                RecommendationSourceStatus.FilteredOut
            } else {
                RecommendationSourceStatus.NoMatches
            },
            visibleCount = mergedRecommendations.size,
            evaluatedCount = progressStore.progressRecords(source.id, queryKey)
                .sumOf { it.rawCount }
                .coerceAtLeast(0),
        )
        return PersonalizedPlanAttemptResult(
            outcome = SourceSearchOutcome(
                source = source,
                result = PersonalRecommendationResult.Success(mergedRecommendations),
                // KMK --> v0.7.44 Phase D.3: only persist this strategy as "successful" when it
                // actually produced a visible result. Previously this was set unconditionally
                // once the last plan in the chain was reached, so a source could get "locked"
                // onto a strategy that produced zero results just because it was tried last.
                successfulStrategy = plan.type.takeIf {
                    recommendations.any { current -> mergedRecommendations.any { it.manga.id == current.manga.id } }
                },
                // KMK <--
                status = status,
                isUseful = mergedRecommendations.isNotEmpty(),
                observation = contributions.toList(),
            ),
            hadRawResults = hadRawResults,
            lastError = null,
            shouldContinue = false,
        )
    }
    /**
     * Bounded Latest-catalogue exploration probe for one source.
     *
     * Mirrors [tryCatalogueFallback]'s shape exactly -- same `CatalogueFallbackOutcome` contract,
     * same reuse of [processRawCandidates]/[mergeFreshAndRememberedCandidates], so **every** existing
     * filter still applies unchanged: blocked/adult tags, language, minimum chapters, known/rated/
     * Not Interested filtering, metadata confidence, enrichment, the positive-taste-evidence gate,
     * cross-source dedup, and per-source runtime isolation. Latest provenance never lets a candidate
     * bypass an exclusion rule.
     *
     * Differences from the Popular fallback, all deliberate:
     * - it runs even when the personalized attempts *did* return raw results, because its purpose is
     *   controlled exploration rather than rescuing a false no-match (it still only *returns* an
     *   outcome when the personalized chain produced nothing usable, so it can never displace a
     *   personalized result set);
     * - it is gated by [RecommendationCatalogueLanePolicy] on capability, eligibility, and the
     *   refresh's shared [RecommendationLatestBudgetPolicy] budget;
     * - it records itself under [RecommendationDiscoveryLane.LATEST_CATALOGUE], never under the
     *   Popular sentinel, so the two lanes stay distinguishable in memory and diagnostics forever.
     *
     * Never throws for a per-source problem: cancellation and fatal errors propagate (via
     * [SourceRuntime] and [rethrowIfFatal]); everything else becomes a bounded outcome.
     */
    private suspend fun readLatestCataloguePage(source: Source, budget: LatestExplorationBudgetState): MangasPage? {
        if (budget.attemptsUsed.get() >= budget.limit) return null
        return SourceRuntime.run(source, SourceRuntimeOperation.Latest, coroutineDispatcher) {
            // The capability getter also runs extension code. Guard it along with the request.
            if (!RecommendationCatalogueLanePolicy.shouldAttempt(
                    supportsLatest = supportsLatest,
                    sourceIsEligible = true,
                    latestAttemptsUsed = budget.attemptsUsed.get(),
                    latestBudget = budget.limit,
                )
            ) {
                return@run null
            }
            // Claim the slot atomically before the call, since other sources share this budget.
            if (budget.attemptsUsed.getAndIncrement() >= budget.limit) return@run null
            getLatestUpdates(RecommendationCatalogueLanePolicy.LATEST_PAGE)
        }.getOrNull()
    }

    private suspend fun tryLatestCatalogueLane(
        source: Source,
        queryKey: String,
        fingerprint: String,
        topTags: List<String>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        seenKeys: Set<SeenMangaKey>,
        hideKnownManga: Boolean,
        minChapterCount: Int,
        enrichLimit: Int,
        displayLimit: Int,
        rawCap: Int,
        remembered: List<RecommendationCandidateMemoryEntry>,
        hadRawResults: Boolean,
        lastError: Throwable?,
        latestBudgetState: LatestExplorationBudgetState,
    ): CatalogueFallbackOutcome {
        // Only offer Latest when the personalized chain produced nothing usable and did not itself
        // fail -- identical gating to the Popular fallback, so a source that already has personalized
        // results keeps them and a malfunctioning source is not poked again.
        if (!RecommendationCatalogueFallbackPolicy.shouldAttempt(hadRawResults, lastError != null) ||
            !currentCoroutineContext().isActive
        ) {
            return CatalogueFallbackOutcome(null, hadRawResults)
        }

        var rawFound = hadRawResults
        try {
            val page = readLatestCataloguePage(source, latestBudgetState) ?: return CatalogueFallbackOutcome(null, rawFound)

            val rawSMangas = RecommendationRawCandidatePolicy.distinctWithinLimit(
                page.mangas.filter { RecommendationCatalogueLanePolicy.isUsableEntry(it.url, it.title) },
                rawCap,
            ) { it.url }
            if (rawSMangas.isEmpty()) return CatalogueFallbackOutcome(null, rawFound)
            rawFound = true

            val processed = processRawCandidates(
                source, rawSMangas, tasteByKey, visibility, seenKeys, minChapterCount,
                hideKnownManga, enrichLimit, displayLimit, profile, aliasMap,
            )
            if (processed.recommendations.isEmpty()) return CatalogueFallbackOutcome(null, rawFound)

            val fallbackResults = processed.recommendations.map { it.copy(lane = RecommendationDiscoveryLane.LATEST_CATALOGUE) }
            val exposure = buildExposureRerankContext(source.id, fallbackResults, tasteByKey)
            val mergedRecommendations = mergeFreshAndRememberedCandidates(
                remembered, fallbackResults, profile, aliasMap, tasteByKey,
                visibility, seenKeys, processed.knownIds, displayLimit, minChapterCount, hideKnownManga, exposure,
                dataSaving = false,
            )
            if (mergedRecommendations.isEmpty()) return CatalogueFallbackOutcome(null, rawFound)

            val reason = mergedRecommendations.flatMap { it.matchedGroups }
                .distinct().take(MAX_REASON_TAGS).joinToString(", ").ifBlank { null }
            saveToCache(source.id, queryKey, fingerprint, mergedRecommendations.map { it.manga }, mergedRecommendations.map { it.score }, reason)
            try {
                memoryStore.upsertBatch(
                    sourceId = source.id,
                    querySignature = queryKey,
                    queryTags = topTags,
                    queryStrategy = RecommendationDiscoveryLane.LATEST_CATALOGUE.storageKey,
                    page = RecommendationCatalogueLanePolicy.LATEST_PAGE,
                    profileFingerprint = fingerprint,
                    recommendations = fallbackResults,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }
            try {
                progressStore.recordProgress(
                    sourceId = source.id,
                    querySignature = queryKey,
                    queryTags = topTags,
                    queryStrategy = RecommendationDiscoveryLane.LATEST_CATALOGUE.storageKey,
                    page = RecommendationCatalogueLanePolicy.LATEST_PAGE,
                    profileFingerprint = fingerprint,
                    rawCount = rawSMangas.size,
                    localizedCount = processed.localized.size,
                    scoredCount = processed.scoredCount,
                    visibleCount = mergedRecommendations.size,
                    filteredCount = rawSMangas.size - processed.localized.size,
                    status = RecommendationDiscoveryProgress.STATUS_SUCCESS,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }
            return CatalogueFallbackOutcome(
                SourceSearchOutcome(
                    source = source,
                    result = PersonalRecommendationResult.Success(mergedRecommendations),
                    // Never persisted as a "successful strategy" -- Latest is a bounded exploration
                    // probe, not one of RecommendationQueryStrategyType's tag-search strategies, so it
                    // must never be locked in as one (same rule the Popular fallback follows).
                    successfulStrategy = null,
                    status = RecommendationSourceRunStatus(
                        sourceId = source.id,
                        status = RecommendationSourceStatus.Shown,
                        visibleCount = mergedRecommendations.size,
                    ),
                    isUseful = true,
                ),
                rawFound,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return CatalogueFallbackOutcome(null, rawFound)
        } catch (e: Error) {
            // Same contract as the Popular fallback: only a recoverable per-source failure is
            // swallowed; a fatal VM error thrown anywhere in the enrichment/scoring/merge pipeline
            // propagates rather than masquerading as "Latest found nothing".
            rethrowIfFatal(e)
            return CatalogueFallbackOutcome(null, rawFound)
        }
    }
    // KMK <--

    /**
     * Bounded, additive Latest-catalogue augmentation for a source that **already** produced usable
     * personalized results in this refresh.
     *
     * ## Why this exists (structural fix, not a new feature)
     *
     * [tryLatestCatalogueLane] (added in the prior pass) is gated by
     * `RecommendationCatalogueFallbackPolicy.shouldAttempt(hadRawResults, ...)`, which requires
     * `hadRawResults == false` -- i.e. it only fires when the personalized chain found *nothing*.
     * Because the personalized plan loop in `searchSource()` returns directly on success, that gate
     * meant Latest never ran at all for the common case where personalized search actually worked.
     * This function is the missing "Latest is additive even when personalized already succeeded"
     * path: it is called from inside the personalized loop's own success branch, immediately before
     * the final merge, so a small bounded slice of Latest candidates gets a chance to compete for
     * display alongside the personalized ones on every successful refresh, not only on a fallback.
     *
     * ## Bounds
     *
     * - **Per-source candidate count:** [RecommendationLatestBudgetPolicy.resolveAdditiveSlotsPerSource]
     *   caps how many Latest candidates are even added to the merge input pool -- this bounds Latest's
     *   maximum possible contribution to the row regardless of how any individual candidate scores,
     *   which is what keeps personalized results the majority (proven exhaustively in
     *   `RecommendationLatestBudgetPolicyTest`).
     * - **Per-refresh source-touch count:** shares the same [LatestExplorationBudgetState] pool
     *   [tryLatestCatalogueLane] uses. Only one of the two functions can ever run for a given
     *   source in a given refresh (they sit on mutually exclusive control-flow branches: this one only
     *   when personalized succeeded, the other only when it did not), so the refresh-owned budget is
     *   never double-spent per source and the refresh-wide ceiling still holds.
     *
     * ## Filter/provenance parity
     *
     * Reuses [processRawCandidates] exactly like every other lane -- blocked/adult tags, language,
     * minimum chapters, known/rated/Not Interested filtering, and the positive-taste-evidence gate all
     * apply unchanged. [excludeMangaIds] performs cross-lane dedup so a manga already present in the
     * personalized result set cannot also be counted as a Latest slot. A non-empty result is recorded
     * under its own [RecommendationDiscoveryLane.LATEST_CATALOGUE]-tagged
     * `memoryStore.upsertBatch`/`progressStore.recordProgress` call, kept separate from the
     * personalized batch's `plan.type.name`-tagged upsert, so provenance stays distinct even though
     * the two lanes' candidates are merged together only for *display*.
     *
     * Never throws for a per-source problem and never returns a partial/inconsistent state:
     * cancellation and fatal errors propagate; every other failure yields an empty list, which is a
     * no-op for the caller's merge (fails open to personalized-only results).
     */
    private suspend fun tryAdditiveLatestAugmentation(
        source: Source,
        queryKey: String,
        fingerprint: String,
        topTags: List<String>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        seenKeys: Set<SeenMangaKey>,
        hideKnownManga: Boolean,
        minChapterCount: Int,
        enrichLimit: Int,
        displayLimit: Int,
        rawCap: Int,
        latestBudgetState: LatestExplorationBudgetState,
        excludeMangaIds: Set<Long>,
    ): List<PersonalRecommendation> {
        if (!currentCoroutineContext().isActive) return emptyList()

        val quota = RecommendationLatestBudgetPolicy.resolveAdditiveSlotsPerSource(
            enabled = searchSettings().latest,
            displayLimit = displayLimit,
            configuredPercent = searchSettings().percent,
        )
        if (quota <= 0) return emptyList()

        return try {
            val page = readLatestCataloguePage(source, latestBudgetState) ?: return emptyList()

            val rawSMangas = RecommendationRawCandidatePolicy.distinctWithinLimit(
                page.mangas.filter { RecommendationCatalogueLanePolicy.isUsableEntry(it.url, it.title) },
                rawCap,
            ) { it.url }
            if (rawSMangas.isEmpty()) return emptyList()

            val processed = processRawCandidates(
                source, rawSMangas, tasteByKey, visibility, seenKeys, minChapterCount,
                hideKnownManga, enrichLimit, displayLimit, profile, aliasMap,
                allowNeutralCandidates = true,
            )
            // Cross-lane dedup: a manga already present in the personalized result set for this
            // source must never also be counted as (or displace a slot meant for) a Latest candidate.
            val additive = processed.recommendations
                .filter { it.manga.id == 0L || it.manga.id !in excludeMangaIds }
                .take(quota)
                // Tag the lane so the shared merge can
                // enforce the personalized-majority invariant on the realised final list.
                .map { it.copy(lane = RecommendationDiscoveryLane.LATEST_CATALOGUE) }
            if (additive.isEmpty()) return emptyList()

            try {
                memoryStore.upsertBatch(
                    sourceId = source.id,
                    querySignature = queryKey,
                    queryTags = topTags,
                    queryStrategy = RecommendationDiscoveryLane.LATEST_CATALOGUE.storageKey,
                    page = RecommendationCatalogueLanePolicy.LATEST_PAGE,
                    profileFingerprint = fingerprint,
                    recommendations = additive,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }
            try {
                progressStore.recordProgress(
                    sourceId = source.id,
                    querySignature = queryKey,
                    queryTags = topTags,
                    queryStrategy = RecommendationDiscoveryLane.LATEST_CATALOGUE.storageKey,
                    page = RecommendationCatalogueLanePolicy.LATEST_PAGE,
                    profileFingerprint = fingerprint,
                    rawCount = rawSMangas.size,
                    localizedCount = processed.localized.size,
                    scoredCount = processed.scoredCount,
                    visibleCount = additive.size,
                    filteredCount = rawSMangas.size - processed.localized.size,
                    status = RecommendationDiscoveryProgress.STATUS_SUCCESS,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }

            additive
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        } catch (e: Error) {
            // Same contract as tryLatestCatalogueLane/tryCatalogueFallback: only a recoverable
            // per-source failure is swallowed here; a fatal VM error propagates.
            rethrowIfFatal(e)
            emptyList()
        }
    }
    // KMK <--

    // KMK v0.8.13 -->
    /** Result of [processRawCandidates] -- the raw-manga-to-scored-recommendations pipeline. */
    private data class ProcessedRawCandidates(
        val localized: List<Manga>,
        val knownIds: Set<Long>,
        val scoredCount: Int,
        val recommendations: List<PersonalRecommendation>,
    )

    /**
     * Shared raw-manga-to-scored-recommendations pipeline: localize, batch known-manga/chapter-count
     * lookups, apply the shared visibility policy, enrich, and rank with the strict positive-taste-
     * evidence gate (default of [PersonalRecommendationScorer.rankCandidates]). Extracted from
     * `searchSource()`'s plan loop and catalogue fallback -- both previously duplicated this exact
     * sequence, contributing to `searchSource()` exceeding Android's compiler instruction limit on a
     * live device. No behavior changed by this extraction; the two call sites now also both log a
     * warning on a failed batched lookup (previously only the plan-loop copy did).
     */
    private suspend fun processRawCandidates(
        source: Source,
        rawSMangas: List<SManga>,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        seenKeys: Set<SeenMangaKey>,
        minChapterCount: Int,
        hideKnownManga: Boolean,
        enrichLimit: Int,
        displayLimit: Int,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        allowNeutralCandidates: Boolean = false,
    ): ProcessedRawCandidates {
        val smangaByUrl = rawSMangas.associateBy { it.url }
        val raw = rawSMangas.map { it.toDomainManga(source.id) }
        val rawLocalized = networkToLocalManga(raw)
        val chapterCounts = if (minChapterCount > 0 && rawLocalized.isNotEmpty()) {
            try {
                knownChapterCounts(rawLocalized.map { it.id })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "Chapter count lookup failed, skipping min-chapter filter" }
                emptyMap()
            }
        } else {
            emptyMap()
        }
        val knownIds = if (hideKnownManga) knownOrUnverifiedIds(rawLocalized.map { it.id }) else emptySet()
        val saved = filterVisibleCandidates(
            rawLocalized,
            tasteByKey,
            visibility,
            seenKeys,
            knownIds,
            minChapterCount,
            chapterCounts,
        )
        val enriched = enricher.enrich(source, saved, smangaByUrl, enrichLimit)
        // KMK v0.8.24: only present while looser matches are on
        currentCoroutineContext()[LooserCandidatePool]?.add(enriched)
        val scored = PersonalRecommendationScorer.rankCandidates(
            enriched,
            profile,
            aliasMap,
            displayLimit,
            allowNeutralCandidates = allowNeutralCandidates,
            focus = currentCoroutineContext()[RecommendationFocusPolicy.Discovery],
        )
        val recommendations = scored.map { sc ->
            PersonalRecommendation(sc.manga, sc.score, sc.matchedGroups, scoreSnapshot = ForYouWhyThis.snapshot(sc, aliasMap, profile))
        }
        return ProcessedRawCandidates(saved, knownIds, scored.size, recommendations)
    }

    /**
     * Shared remembered-plus-fresh candidate merge: batches chapter counts across both sets and
     * delegates to [RecommendationCandidateMemoryRanker.merge]. Extracted from `searchSource()`'s
     * plan loop and catalogue fallback -- both previously duplicated this exact sequence. No behavior
     * changed by this extraction; both call sites now also log a warning on a failed batched
     * chapter-count lookup (previously only the plan-loop copy did).
     */
    private suspend fun mergeFreshAndRememberedCandidates(
        remembered: List<RecommendationCandidateMemoryEntry>,
        newResults: List<PersonalRecommendation>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        seenKeys: Set<SeenMangaKey>,
        knownIds: Set<Long>,
        displayLimit: Int,
        minChapterCount: Int,
        hideKnownManga: Boolean,
        // Optional exposure-aware
        // reordering, forwarded to RecommendationCandidateMemoryRanker.merge. Defaults to a no-op.
        exposureContext: ExposureRerankContext = ExposureRerankContext.NONE,
        dataSaving: Boolean = false,
    ): List<PersonalRecommendation> {
        val resolvedMemory = resolveMemoryEntries(remembered)
        // KMK --> v0.8.24 B4: [knownIds] only covers this refresh's fresh page-one candidates, but the merge also
        // re-admits remembered candidates from earlier refreshes. A title the user has liked/rated or read since
        // it was remembered must be re-checked against the CURRENT known set, exactly as the cached path does.
        val mergeKnownIds = if (hideKnownManga && (newResults.isNotEmpty() || resolvedMemory.isNotEmpty())) {
            val allMangaIds = (newResults.map { it.manga.id } + resolvedMemory.map { it.first.id }).distinct()
            try {
                knownIds + getKnownMangaIds.await(allMangaIds)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Fresh results passed their page checks. Memory-only candidates remain unverified.
                knownIds + (resolvedMemory.map { it.first.id }.toSet() - newResults.map { it.manga.id })
            }
        } else {
            knownIds
        }
        // KMK <--
        val chapterCountsForMerge = if (minChapterCount > 0 && (newResults.isNotEmpty() || resolvedMemory.isNotEmpty())) {
            val allMangaIds = (newResults.map { it.manga.id } + resolvedMemory.map { it.first.id }).distinct()
            try {
                knownChapterCounts(allMangaIds)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "Live-merge chapter-count lookup failed, skipping min-chapter filter" }
                emptyMap()
            }
        } else {
            emptyMap()
        }
        // Always merge so extra-page/fallback candidates compete for display even when memory is empty.
        val latestSlots = latestDisplaySlots(displayLimit, dataSaving)
        val explorationSlots = explorationDisplaySlots(displayLimit, dataSaving)
        val placements = mutableMapOf<Long, ForYouSourcePlacement>()
        return RecommendationCandidateMemoryRanker.merge(
            resolvedMemory, newResults, profile, aliasMap,
            tasteByKey, visibility, seenKeys, mergeKnownIds, displayLimit,
            minChapterCount, chapterCountsForMerge,
            exposureContext.exposureByKey,
            exposureContext.interactions,
            exposureContext.now,
            exposureContext.windowDays,
            restSkipped = exposureContext.restSkipped,
            allowNeutralLatest = latestSlots > 0,
            allowNeutralExploration = explorationSlots > 0,
            latestSlots = latestSlots,
            explorationSlots = explorationSlots,
            onPlacement = { rec, placement -> placements[rec.manga.id] = placement },
            focus = currentCoroutineContext()[RecommendationFocusPolicy.Discovery],
        ).map { it.withPlacement(placements[it.manga.id]) }
    }

    private fun PersonalRecommendation.withPlacement(placement: ForYouSourcePlacement?): PersonalRecommendation =
        if (placement == null) this else copy(scoreSnapshot = placement.score, sourcePlacement = placement)

    // KMK v0.8.25 -->
    private suspend fun buildExplorationPlan(
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        dataSaving: Boolean,
        candidateSourceCount: Int,
    ): RecommendationExplorationPlanner.Plan {
        val attempts = RecommendationExplorationPlanner.attemptBudget(
            enabled = searchSettings().exploration,
            dataSaving = dataSaving,
            candidateSourceCount = candidateSourceCount,
        )
        if (attempts <= 0) return RecommendationExplorationPlanner.Plan.NONE
        return try {
            val inputs = getExplorationInputs.await()

            fun group(tag: String): String {
                val normalized = tag.normalizeTag()
                return aliasMap[normalized] ?: normalized
            }
            RecommendationExplorationPlanner.plan(
                lovedByRecency = inputs.lovedByRecency.map {
                    RecommendationExplorationPlanner.LovedTitle(it.title, it.tags.map(::group).toSet())
                },
                positiveTagSets = inputs.positiveTagSets.map { tags -> tags.map(::group).toSet() },
                learnedWeights = profile.learnedTagWeights,
                // a different loved title every ten minutes, so repeated refreshes do not ask for the same one
                rotation = (clock() / EXPLORATION_ROTATION_MS).toInt(),
                maxAttempts = attempts,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RecommendationExplorationPlanner.Plan.NONE
        }
    }

    /**
     * One bounded exploration search for this source, if the refresh still has one to give: a plain title search for a loved
     * title, or a text search for tags next to the favourites. Cards are tagged with their lane, deduplicated against the
     * rest of the row, filtered exactly like every other lane, and kept to a few. Any problem yields an empty list, so the
     * row is simply the same as before.
     */
    private suspend fun tryAdditiveExplorationAugmentation(
        source: Source,
        queryKey: String,
        fingerprint: String,
        topTags: List<String>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        seenKeys: Set<SeenMangaKey>,
        hideKnownManga: Boolean,
        minChapterCount: Int,
        enrichLimit: Int,
        displayLimit: Int,
        rawCap: Int,
        state: LatestExplorationBudgetState,
        excludeMangaIds: Set<Long>,
    ): List<PersonalRecommendation> {
        if (!currentCoroutineContext().isActive) return emptyList()
        if (state.exploration.attempts <= 0) return emptyList()
        val index = state.explorationAttemptsUsed.getAndIncrement()
        val request = state.exploration.requestFor(index) ?: return emptyList()
        val quota = RecommendationExplorationPlanner.slots(displayLimit)
        return try {
            val page = runObservedPersonalizedSearch(
                source,
                GenreFilterMapper.SearchParams(FilterList(), request.query),
                page = 1,
                request = null,
            )
            val rawSMangas = RecommendationRawCandidatePolicy.distinctWithinLimit(
                page.mangas.filter { RecommendationCatalogueLanePolicy.isUsableEntry(it.url, it.title) },
                rawCap,
            ) { it.url }
            if (rawSMangas.isEmpty()) return emptyList()
            val processed = processRawCandidates(
                source, rawSMangas, tasteByKey, visibility, seenKeys, minChapterCount,
                hideKnownManga, enrichLimit, displayLimit, profile, aliasMap,
                allowNeutralCandidates = true,
            )
            val additive = processed.recommendations
                .filter { it.manga.id == 0L || it.manga.id !in excludeMangaIds }
                .take(quota)
                .map { it.copy(lane = request.lane) }
            if (additive.isEmpty()) return emptyList()
            try {
                memoryStore.upsertBatch(
                    sourceId = source.id,
                    querySignature = queryKey,
                    queryTags = topTags,
                    queryStrategy = request.lane.storageKey,
                    page = 1,
                    profileFingerprint = fingerprint,
                    recommendations = additive,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }
            additive
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        } catch (e: Error) {
            rethrowIfFatal(e)
            emptyList()
        }
    }
    // KMK <--

    private suspend fun latestDisplaySlots(displayLimit: Int, dataSaving: Boolean): Int =
        RecommendationLatestBudgetPolicy.resolveAdditiveSlotsPerSource(
            enabled = !dataSaving && searchSettings().latest,
            displayLimit = displayLimit,
            configuredPercent = searchSettings().percent,
        )

    private suspend fun explorationDisplaySlots(displayLimit: Int, dataSaving: Boolean): Int =
        if (dataSaving || !searchSettings().exploration) {
            0
        } else {
            RecommendationExplorationPlanner.slots(displayLimit)
        }

    /** Bundles the optional exposure-reranking inputs for [mergeFreshAndRememberedCandidates]. */
    private data class ExposureRerankContext(
        val exposureByKey: Map<RecommendationDisplayReranker.ExposureKey, RecommendationDisplayReranker.ExposureSummary>,
        val interactions: RecommendationDisplayReranker.InteractionSignals,
        val now: Long,
        val windowDays: Int,
        val restSkipped: Boolean = false,
    ) {
        companion object {
            val NONE = ExposureRerankContext(
                emptyMap(),
                RecommendationDisplayReranker.InteractionSignals.NONE,
                0L,
                RecommendationExposurePolicy.DEFAULT_WINDOW_DAYS,
            )
        }
    }

    /**
     * Loads exposure history for [candidates]' `(sourceId, url)` keys and builds the reranking
     * context.
     *
     * ## The three positive-interaction exemptions
     *
     * - **Library**: [Manga.favorite], already loaded for this refresh.
     * - **Rated**: a taste row present in [tasteByKey], already loaded for this refresh.
     * - **Tracked**: a real batched [GetTracks] lookup over the candidates' local manga ids.
     *
     * All three are live signals rather than a stored copy of interaction, so none can go stale
     * independently of the rest of the app.
     *
     * ## Fail-open behavior
     *
     * the tracker check used to be omitted entirely
     * (hardcoded `isTracked = false`), which silently risked penalising a title the user actively
     * tracks. It is now a real lookup. [GetTracks.await] already swallows its own failures and
     * returns an empty map, and this call is additionally wrapped: on **any** failure the tracked set
     * is left empty. An empty tracked set only ever means "no tracker exemption was applied", which
     * can at worst leave a small ordering penalty in place -- it can never hide, exclude, or
     * negatively rate a candidate. Cancellation always propagates.
     */
    private suspend fun buildExposureRerankContext(
        sourceId: Long,
        candidates: List<PersonalRecommendation>,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
    ): ExposureRerankContext {
        val settings = searchSettings()
        if (candidates.isEmpty() || !settings.exposureEnabled) return ExposureRerankContext.NONE
        val keys = candidates.map { sourceId to it.manga.url }.distinct()
        val records = try {
            getRecommendationExposure.awaitBySourceUrls(keys)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        if (records.isEmpty()) return ExposureRerankContext.NONE

        val exposureByKey = records.associate {
            RecommendationDisplayReranker.ExposureKey(it.sourceId, it.url) to
                RecommendationDisplayReranker.ExposureSummary(it.lastExposedAt, it.exposureCount, null)
        }

        val libraryKeys = mutableSetOf<RecommendationDisplayReranker.ExposureKey>()
        val ratedKeys = mutableSetOf<RecommendationDisplayReranker.ExposureKey>()
        candidates.forEach { rec ->
            val key = RecommendationDisplayReranker.ExposureKey(sourceId, rec.manga.url)
            if (rec.manga.favorite) libraryKeys += key
            if (tasteByKey.containsKey(MangaTasteKey(rec.manga.source, rec.manga.url))) ratedKeys += key
        }

        val trackedState = resolveTrackedExposureKeys(sourceId, candidates)

        return ExposureRerankContext(
            exposureByKey,
            RecommendationDisplayReranker.InteractionSignals(libraryKeys, ratedKeys, trackedState),
            currentRefreshTimestamp,
            settings.exposureDays,
            settings.restSkipped,
        )
    }

    /**
     * One batched tracker lookup for this source's candidates, returning a **tri-state**.
     *
     * this previously returned a bare `Set`, collapsing
     * "the lookup failed" into "nothing is tracked". The reranker read that empty set as a positive
     * fact and could therefore demote a title the user actively tracks. It now returns
     * [RecommendationDisplayReranker.TrackedState.Unknown] on any failure, which the reranker treats
     * as "no candidate may be penalised".
     *
     * - Every candidate has an unresolved local id -> `Known(emptySet())`: nothing *can* be tracked,
     *   which is a fact, not an unknown.
     * - Lookup returns data -> `Known(<tracked keys>)`.
     * - Lookup fails -> [RecommendationDisplayReranker.TrackedState.Unknown].
     *
     * Cancellation always propagates. The failure log is a fixed string: no url, title, manga id,
     * tracker identifier, account detail, or exception object is recorded.
     */
    private suspend fun resolveTrackedExposureKeys(
        sourceId: Long,
        candidates: List<PersonalRecommendation>,
    ): RecommendationDisplayReranker.TrackedState {
        val idToUrl = candidates
            .filter { it.manga.id != 0L }
            .associate { it.manga.id to it.manga.url }
        // No candidate is resolvable locally, so none can carry a track row. This is a known-empty
        // result, not an unavailable one.
        if (idToUrl.isEmpty()) return RecommendationDisplayReranker.TrackedState.Known(emptySet())

        val tracksByMangaId = try {
            getTracks.awaitOrNull(idToUrl.keys.toList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (tracksByMangaId == null) {
            logcat(LogPriority.WARN) { "Exposure tracker lookup unavailable; exposure reordering skipped" }
            return RecommendationDisplayReranker.TrackedState.Unknown
        }

        val trackedKeys = tracksByMangaId
            .asSequence()
            .filter { it.value.isNotEmpty() }
            .mapNotNull { entry -> idToUrl[entry.key] }
            .map { RecommendationDisplayReranker.ExposureKey(sourceId, it) }
            .toSet()
        return RecommendationDisplayReranker.TrackedState.Known(trackedKeys)
    }
    // KMK <--

    /** Result of [tryCatalogueFallback]. */
    private data class CatalogueFallbackOutcome(
        val outcome: SourceSearchOutcome?,
        val hadRawResults: Boolean,
    )

    /**
     * Bounded catalogue fallback -- see [RecommendationCatalogueFallbackPolicy]'s KDoc for the
     * the false no-match investigation for an affected source (v0.8.12). Every tag-based search
     * attempt in `searchSource()`'s plan loop found zero raw results and no source error occurred, so
     * this gives the source's plain Popular catalogue one bounded, single-page chance before
     * reporting NoMatches -- reusing exactly the same visibility/enrichment/scoring/merge pipeline as
     * an ordinary successful attempt, so every existing filter (blocked/adult/known/rated/seen/
     * min-chapter/dedup) still applies unchanged. Extracted unchanged from `searchSource()` in
     * v0.8.13 (Phase G) other than reusing [processRawCandidates]/[mergeFreshAndRememberedCandidates].
     *
     * Returns [CatalogueFallbackOutcome.outcome] (non-null) only on a genuine success -- callers must
     * `return` it directly. On any other path (nothing found, filtered to nothing, or a recoverable
     * failure), returns null and the caller must use [CatalogueFallbackOutcome.hadRawResults] (which
     * may have become true even though outcome is null, exactly as the un-extracted code did) to
     * compute the final NoMatches/FilteredOut status.
     */
    private suspend fun tryCatalogueFallback(
        source: Source,
        queryKey: String,
        fingerprint: String,
        topTags: List<String>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        seenKeys: Set<SeenMangaKey>,
        hideKnownManga: Boolean,
        minChapterCount: Int,
        enrichLimit: Int,
        displayLimit: Int,
        rawCap: Int,
        remembered: List<RecommendationCandidateMemoryEntry>,
        hadRawResults: Boolean,
        lastError: Throwable?,
        allowAfterFilteredSearch: Boolean = false,
        dataSaving: Boolean = false,
    ): CatalogueFallbackOutcome {
        if (!RecommendationCatalogueFallbackPolicy.shouldAttempt(hadRawResults, lastError != null, allowAfterFilteredSearch) ||
            !currentCoroutineContext().isActive
        ) {
            return CatalogueFallbackOutcome(null, hadRawResults)
        }
        var rawFound = hadRawResults
        try {
            val page = SourceRuntime.run(source, SourceRuntimeOperation.Popular, coroutineDispatcher) {
                getPopularManga(1)
            }.getOrThrowSourceRuntimeException()
            val rawSMangas = RecommendationRawCandidatePolicy.distinctWithinLimit(page.mangas, rawCap) { it.url }
            if (rawSMangas.isEmpty()) return CatalogueFallbackOutcome(null, rawFound)
            rawFound = true

            val processed = processRawCandidates(
                source, rawSMangas, tasteByKey, visibility, seenKeys, minChapterCount,
                hideKnownManga, enrichLimit, displayLimit, profile, aliasMap,
            )
            if (processed.recommendations.isEmpty()) return CatalogueFallbackOutcome(null, rawFound)

            val fallbackResults = processed.recommendations.map { it.copy(lane = RecommendationDiscoveryLane.POPULAR_CATALOGUE) }
            val exposure = buildExposureRerankContext(source.id, fallbackResults, tasteByKey)
            val mergedRecommendations = mergeFreshAndRememberedCandidates(
                remembered, fallbackResults, profile, aliasMap, tasteByKey,
                visibility, seenKeys, processed.knownIds, displayLimit, minChapterCount, hideKnownManga, exposure,
                dataSaving = dataSaving,
            )
            if (mergedRecommendations.isEmpty()) return CatalogueFallbackOutcome(null, rawFound)

            val reason = mergedRecommendations.flatMap { it.matchedGroups }
                .distinct().take(MAX_REASON_TAGS).joinToString(", ").ifBlank { null }
            saveToCache(source.id, queryKey, fingerprint, mergedRecommendations.map { it.manga }, mergedRecommendations.map { it.score }, reason)
            // KMK v0.8.13: record the fallback in candidate memory/discovery progress under
            // RecommendationCatalogueFallbackPolicy.QUERY_STRATEGY, the same way an ordinary
            // successful plan records itself under plan.type.name -- so a future refresh's
            // remembered-candidate/progress evidence and diagnostics can tell a fallback result apart
            // from a real tag/text search strategy. Never written to
            // recommendationSourceStrategies() (successfulStrategy stays null below), so this cannot
            // be mistaken for a persisted RecommendationQueryStrategyType hint.
            try {
                memoryStore.upsertBatch(
                    sourceId = source.id,
                    querySignature = queryKey,
                    queryTags = topTags,
                    queryStrategy = RecommendationCatalogueFallbackPolicy.QUERY_STRATEGY,
                    page = 1,
                    profileFingerprint = fingerprint,
                    recommendations = fallbackResults,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }
            try {
                progressStore.recordProgress(
                    sourceId = source.id,
                    querySignature = queryKey,
                    queryTags = topTags,
                    queryStrategy = RecommendationCatalogueFallbackPolicy.QUERY_STRATEGY,
                    page = 1,
                    profileFingerprint = fingerprint,
                    rawCount = rawSMangas.size,
                    localizedCount = processed.localized.size,
                    scoredCount = processed.scoredCount,
                    visibleCount = mergedRecommendations.size,
                    filteredCount = rawSMangas.size - processed.localized.size,
                    status = RecommendationDiscoveryProgress.STATUS_SUCCESS,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
            }
            val status = RecommendationSourceRunStatus(
                sourceId = source.id,
                status = RecommendationSourceStatus.Shown,
                visibleCount = mergedRecommendations.size,
            )
            return CatalogueFallbackOutcome(
                SourceSearchOutcome(
                    source = source,
                    result = PersonalRecommendationResult.Success(mergedRecommendations),
                    // Not persisted as a "successful strategy" -- this is a bounded catalogue probe,
                    // not one of RecommendationQueryStrategyType's tag-search strategies, so it must
                    // never be locked in as one.
                    successfulStrategy = null,
                    status = status,
                    isUseful = true,
                ),
                rawFound,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failed fallback probe is not itself an error worth reporting -- the search attempts
            // above already established there's no source error; fall through to the normal
            // NoMatches/FilteredOut status exactly as if the fallback had not run.
            return CatalogueFallbackOutcome(null, rawFound)
        } catch (e: Error) {
            // KMK v0.8.12-fix1: same defect as the main attempt loop's catch(Error) -- this
            // previously swallowed every Error subtype unconditionally, so a fatal VM error thrown
            // anywhere in the fallback's enrichment/scoring/merge pipeline (not just the
            // SourceRuntime.run() call) would silently vanish instead of propagating. A fatal error
            // must never be treated as "the fallback simply found nothing." Only a recoverable
            // per-source failure (LinkageError and its subtypes) is swallowed here; everything else
            // is rethrown.
            rethrowIfFatal(e)
            return CatalogueFallbackOutcome(null, rawFound)
        }
    }

    /** Resolves a persisted strategy hint through [RecommendationStrategyRecoveryPolicy]. */
    private fun resolveEffectiveStrategy(
        lastStrategy: RecommendationQueryStrategyType?,
        progressRecords: List<RecommendationDiscoveryProgress>,
        rememberedCount: Int,
        lastRunStatus: RecommendationSourceRunStatus?,
    ): RecommendationQueryStrategyType? = RecommendationStrategyRecoveryPolicy.effectiveStartingStrategy(
        lastStrategy,
        progressRecords,
        rememberedCount,
        lastRunStatus,
    )

    /** Terminal [SourceSearchOutcome] once every attempt (including the catalogue fallback) found nothing. */
    private fun finalEmptyOutcome(
        source: Source,
        hadRawResults: Boolean,
        lastError: Throwable?,
    ): SourceSearchOutcome {
        val finalStatus = when {
            lastError != null -> RecommendationSourceRunStatus(source.id, RecommendationSourceStatus.Error)
            hadRawResults -> RecommendationSourceRunStatus(source.id, RecommendationSourceStatus.FilteredOut)
            else -> RecommendationSourceRunStatus(source.id, RecommendationSourceStatus.NoMatches)
        }
        val finalResult = if (lastError != null) {
            PersonalRecommendationResult.Error(lastError)
        } else {
            PersonalRecommendationResult.Success(emptyList())
        }
        return SourceSearchOutcome(source, finalResult, null, finalStatus, false)
    }
    // KMK <--

    // --- Cache helpers ---

    internal suspend fun loadFromCacheObserved(
        sourceId: Long,
        queryKey: String,
        fingerprint: String,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        hideKnownManga: Boolean,
        // KMK --> v0.6.20
        seenKeys: Set<SeenMangaKey> = emptySet(),
        // KMK <--
        // KMK --> v0.7.41: min-chapter context so cached results obey the same policy as live results
        minChapterCount: Int = 0,
        // KMK <--
        observationGeneration: Long? = null,
        alternateFingerprint: String? = null,
        offlinePersonal: Boolean = false,
    ): List<PersonalRecommendation>? {
        val cacheKey = cacheKey(sourceId, queryKey, fingerprint)
        val entry = if (offlinePersonal) {
            offlineCandidates(sourceId, queryKey, listOfNotNull(fingerprint, alternateFingerprint))
        } else {
            getRecommendationCache.await(cacheKey)?.takeIf {
                (it.profileFingerprint == fingerprint || it.profileFingerprint == alternateFingerprint) &&
                    (
                        !PERSONAL_FINGERPRINT.matches(it.profileFingerprint) ||
                            (it.sourceId == sourceId && it.cacheKey == cacheKey && it.queryKey == queryKey)
                        )
            }
        } ?: return null
        if (entry.expiresAt <= clock()) return null

        val ids = entry.resultMangaIds.split(",").mapNotNull { it.trim().toLongOrNull() }
        // KMK v0.8.24: an empty cached result is a miss, not a hit. Treating it as a hit kept a source whose search
        // once found nothing empty until the cache expired, without trying its searches or Popular fallback again.
        if (ids.isEmpty()) return null

        val scores = if (offlinePersonal) {
            emptyList()
        } else {
            entry.resultScores?.split(",").orEmpty().mapNotNull { it.trim().toDoubleOrNull() }
        }
        val cachedGroups = if (offlinePersonal) {
            emptyList()
        } else {
            entry.resultReasons?.split(", ").orEmpty().filter { it.isNotBlank() }
        }

        val mangaById = getMangaInteractor.await(ids).associateBy { it.id }
        val resolved = ids.mapIndexedNotNull { index, id ->
            val manga = mangaById[id] ?: return@mapIndexedNotNull null
            manga to scores.getOrElse(index) { 0.0 }
        }
        if (resolved.isEmpty()) return emptyList()

        // Let the load fail on a local privacy check error. A cache miss would start discovery.
        val knownIds = if (hideKnownManga) getKnownMangaIds.await(resolved.map { it.first.id }) else emptySet()

        // KMK --> v0.7.41: batched chapter counts only when the minimum is active; fail open on error
        val chapterCounts = if (minChapterCount > 0) {
            try {
                knownChapterCounts(resolved.map { it.first.id })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN) { "Cached chapter-count lookup failed, skipping min-chapter filter" }
                emptyMap()
            }
        } else {
            emptyMap()
        }
        // KMK <--

        // Single shared visibility contract for cached candidates (favorite/rated/seen/known/min-chapter).
        val cached = resolved.mapNotNull { (manga, score) ->
            val visible = RecommendationCandidateVisibilityPolicy.evaluate(
                manga = manga,
                tasteByKey = tasteByKey,
                visibility = visibility,
                seenKeys = seenKeys,
                knownIds = knownIds,
                minChapterCount = minChapterCount,
                chapterCounts = chapterCounts,
            ) == CandidateVisibility.VISIBLE
            if (!visible) null else PersonalRecommendation(manga, score, cachedGroups)
        }
        observationGeneration?.let { generation ->
            naturalObservation.cacheHit(generation, cacheKey, fingerprint, cached.size, entry)
        }
        return cached
    }

    private suspend fun saveToCache(
        sourceId: Long,
        queryKey: String,
        fingerprint: String,
        result: List<Manga>,
        scores: List<Double>,
        reason: String?,
    ): RecommendationCacheEntry {
        val now = clock()
        val entry = RecommendationCacheEntry(
            cacheKey = cacheKey(sourceId, queryKey, fingerprint),
            sourceId = sourceId,
            profileFingerprint = fingerprint,
            queryKey = queryKey,
            resultMangaIds = result.joinToString(",") { it.id.toString() },
            resultScores = scores.joinToString(","),
            resultReasons = reason,
            createdAt = now,
            expiresAt = now + CACHE_TTL_MS,
        )
        naturalObservation.forgetCache(entry.cacheKey)
        upsertRecommendationCache.await(entry)
        return entry
    }

    // Personal cache identity separates the fixed inputs, recent signal and full online fingerprint.
    // A changed signal can also change the derived search tags, so the offline address cannot use those tags.
    private fun cacheKey(sourceId: Long, queryKey: String, fingerprint: String): String =
        if (PERSONAL_FINGERPRINT.matches(fingerprint)) {
            "personal_v4:$sourceId:${fingerprint.substringBefore(':')}"
        } else {
            "personal_v3:$sourceId:$queryKey"
        }

    private suspend fun offlineCandidates(
        sourceId: Long,
        queryKey: String,
        fingerprints: List<String>,
    ): RecommendationCacheEntry? {
        var fallback: RecommendationCacheEntry? = null
        for (expected in fingerprints) {
            val key = cacheKey(sourceId, queryKey, expected)
            val row = getRecommendationCache.await(key) ?: continue
            if (row.cacheKey != key || row.sourceId != sourceId || row.expiresAt <= clock()) continue
            if (row.profileFingerprint == expected && row.queryKey == queryKey) return row
            if (!PERSONAL_FINGERPRINT.matches(row.profileFingerprint) || !PERSONAL_FINGERPRINT.matches(expected)) continue
            val saved = row.profileFingerprint.split(':')
            val current = expected.split(':')
            if (saved[0] != current[0] || saved[1] == current[1] || row.queryKey.startsWith("focus:")) continue
            if (fallback == null || row.createdAt > fallback.createdAt) fallback = row
        }
        if (fallback != null) return fallback

        // Older entries have no separate proof of the fixed inputs. Accept only the original exact match.
        val legacyKey = "personal_v3:$sourceId:$queryKey"
        return getRecommendationCache.await(legacyKey)?.takeIf { row ->
            row.cacheKey == legacyKey && row.sourceId == sourceId && row.queryKey == queryKey &&
                fingerprints.any { it.substringAfterLast(':') == row.profileFingerprint }
        }
    }

    private fun profileFingerprint(
        cacheInputs: String,
        topTags: List<String>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        disabledSourceIds: Set<Long>,
        storedOrder: List<Long>,
        languages: Set<String>,
        hideKnownManga: Boolean,
        // KMK --> v0.6.20: invalidate cache when seen set changes
        seenMangaCount: Int = 0,
        // KMK <--
        // KMK --> v0.7.26: invalidate cache when min chapter filter changes
        minChapterCount: Int = 0,
        // KMK <--
        // KMK --> v0.8.2: invalidate cache when the visible-card budget changes — a cache saved
        // under a smaller budget stores fewer rows than a larger budget needs, so it must never be
        // treated as complete/reusable for a later, larger setting.
        resultBudget: Int = ForYouResultBudgetPolicy.DEFAULT,
        hiddenKeys: Set<SeenMangaKey> = emptySet(),
        personalized: Boolean,
        // KMK <--
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun update(s: String) = digest.update(s.toByteArray())
        update("personal_v6:$cacheInputs")
        RecommendationSourceFilter.normalizeLanguages(languages).sorted().forEach { update("lang:$it") }
        topTags.sorted().forEach { update(it) }
        profile.explicitTagPreferences.entries.sortedBy { it.key }.forEach { update("${it.key}=${it.value}") }
        profile.learnedTagWeights.entries.sortedBy { it.key }.forEach { update("${it.key}=${it.value}") }
        // KMK --> v0.8.24: recent-reading weights are rounded and day-based, so this only changes when reading does
        profile.recentTagWeights.entries.sortedBy { it.key }.forEach { update("recent:${it.key}=${it.value}") }
        // KMK <--
        profile.blockedGroups.sorted().forEach { update(it) }
        // KMK v0.9.0: loved titles feed the close-to-loved boost
        profile.lovedTitles.map { "${it.title}:${it.groups.sorted()}" }.sorted().forEach { update("loved:$it") }
        profile.sourceAffinity.entries.sortedBy { it.key }.forEach { update("${it.key}=${it.value}") }
        aliasMap.entries.sortedBy { it.key }.forEach { update("${it.key}=${it.value}") }
        disabledSourceIds.sorted().forEach { update(it.toString()) }
        storedOrder.forEach { update(it.toString()) }
        update("hideKnown:$hideKnownManga")
        // KMK --> v0.6.20
        update("seenCount:$seenMangaCount")
        // KMK <--
        // KMK --> v0.7.26
        update("minChapter:$minChapterCount")
        // KMK <--
        // KMK --> v0.8.2
        update("resultBudget:${ForYouResultBudgetPolicy.validate(resultBudget)}")
        // KMK <--
        // A replacement Not interested entry must invalidate the cache even when the number of
        // hidden entries stays the same.
        update("hidden:${RecommendationHiddenTitleFingerprint.digest(hiddenKeys)}")
        fun finish() = digest.digest().joinToString("") { "%02x".format(it) }
        val full = finish()
        if (!personalized) return full

        // Length-frame each input, including collection sizes. The only omitted values are
        // recent weights and topTags (derived from those weights and the fixed profile).
        fun field(value: Any?) {
            val text = value.toString()
            update("${text.length}:$text")
        }
        fun fields(values: Collection<*>) {
            field(values.size)
            values.forEach(::field)
        }
        fun entries(values: Map<*, *>) {
            field(values.size)
            values.forEach { (key, value) ->
                field(key)
                field(value)
            }
        }
        field(cacheInputs)
        // cacheInputs already includes whether data saving is active on this connection.
        // Repeat history changes FeedSnapshot and reranks cached candidates at read time.
        // It does not change which titles the source returns.
        fields(RecommendationSourceFilter.normalizeLanguages(languages).sorted())
        entries(profile.explicitTagPreferences.toSortedMap())
        entries(profile.learnedTagWeights.toSortedMap())
        fields(profile.blockedGroups.sorted())
        field(profile.lovedTitles.size)
        profile.lovedTitles.forEach {
            field(it.title)
            fields(it.groups.sorted())
            field(it.recordKey?.source)
            field(it.recordKey?.url)
            field(it.mangaId)
        }
        entries(profile.sourceAffinity.toSortedMap())
        entries(profile.sourceReactions.toSortedMap())
        entries(aliasMap.toSortedMap())
        fields(disabledSourceIds.sorted())
        fields(storedOrder)
        field(hideKnownManga)
        field(seenMangaCount)
        field(minChapterCount)
        field(ForYouResultBudgetPolicy.validate(resultBudget))
        field(RecommendationHiddenTitleFingerprint.digest(hiddenKeys))
        val fixed = finish()
        entries(profile.recentTagWeights.toSortedMap())
        val recent = finish()
        return "$fixed:$recent:$full"
    }

    // --- Profile helpers ---

    private fun topSearchTags(profile: TasteProfile): List<String> {
        val scores = mutableMapOf<String, Double>()
        profile.explicitTagPreferences.filterValues { it > 0 }
            .forEach { (tag, _) -> scores.merge(tag, 3.0, Double::plus) }
        profile.learnedTagWeights.filterValues { it > 0 }
            .forEach { (tag, w) -> scores.merge(tag, w, Double::plus) }
        // KMK --> v0.8.24: what was read recently also decides which tags the sources are searched with; without
        // this the recent-reading profile could only re-rank titles fetched through the long-term tags.
        profile.recentTagWeights.filterValues { it > 0 }
            .forEach { (tag, w) -> scores.merge(tag, w, Double::plus) }
        // KMK <--
        return scores.entries.sortedByDescending { it.value }
            .take(MAX_SEARCH_TAGS)
            .map { it.key }
    }

    // KMK --> v0.7.43: Not Interested mild-negative signal
    /**
     * Returns [profile] with a small negative adjustment applied to [TasteProfile.learnedTagWeights]
     * for genre groups seen on manga the user marked Not Interested (`MangaRating.NOT_INTERESTED`).
     *
     * This is intentionally much weaker than a Dislike rating (-2.0 per genre occurrence, uncapped
     * per-source contribution): Not Interested contributes [NOT_INTERESTED_WEIGHT] per genre
     * occurrence and only affects in-memory scoring for this load — it never writes to the ratings
     * table, so it does not count toward the reassessment rating threshold or taste-profile
     * confidence. Only manga with an existing local DB row (already seen/localized once before)
     * contribute; this never triggers a network lookup. Bounded by
     * [NOT_INTERESTED_LOOKUP_CAP] to keep the cost predictable for large seen sets.
     */
    private suspend fun buildNotInterestedAdjustedProfile(
        profile: TasteProfile,
        seenKeys: Set<SeenMangaKey>,
        aliasMap: Map<String, String>,
    ): TasteProfile {
        if (seenKeys.isEmpty()) return profile

        val penalty = mutableMapOf<String, Double>()
        for (key in seenKeys.take(NOT_INTERESTED_LOOKUP_CAP)) {
            val manga = try {
                getMangaInteractor.await(key.url, key.sourceId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: continue
            val groups = manga.genre.orEmpty().mapNotNull { genre ->
                tachiyomi.domain.taste.interactor.resolveRecommendationTagGroup(genre, aliasMap)
            }.toSet()
            for (group in groups) {
                penalty[group] = (penalty[group] ?: 0.0) + NOT_INTERESTED_WEIGHT
            }
        }
        if (penalty.isEmpty()) return profile

        val adjustedWeights = profile.learnedTagWeights.toMutableMap()
        for ((group, delta) in penalty) {
            adjustedWeights[group] = ((adjustedWeights[group] ?: 0.0) + delta).coerceIn(-10.0, 10.0)
        }
        return profile.copy(learnedTagWeights = adjustedWeights)
    }
    // KMK <--

    private fun buildAliasCandidates(
        topTags: List<String>,
        groupToAliases: Map<String, List<String>>,
    ): Map<String, List<String>> = topTags.associate { tag ->
        val userAliases = groupToAliases[tag].orEmpty()
        val builtIn = GenreFilterMapper.BUILT_IN_SYNONYMS[tag].orEmpty()
        tag to (userAliases + builtIn).distinct()
    }

    // KMK --> v0.7.38: candidate memory helpers

    /** Exclude the unchecked batch if local history is unavailable, preserving other verified cards. */
    private suspend fun knownOrUnverifiedIds(ids: Collection<Long>): Set<Long> {
        if (ids.isEmpty()) return emptySet()
        return try {
            getKnownMangaIds.await(ids)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.WARN) { "Known-manga lookup failed, withholding unverified candidates" }
            ids.toSet()
        }
    }

    /** Resolve remembered memory entries to local Manga objects. Unresolvable entries are skipped. */
    private suspend fun resolveMemoryEntries(
        entries: List<RecommendationCandidateMemoryEntry>,
    ): List<Pair<Manga, RecommendationCandidateMemoryEntry>> =
        entries.mapNotNull { entry ->
            val manga = try {
                if (entry.mangaId != null) {
                    getMangaInteractor.await(entry.mangaId)
                } else {
                    getMangaInteractor.await(entry.url, entry.sourceId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (manga != null) manga to entry else null
        }

    /**
     * Probe the next unevaluated page for [source] using [searchParams] from the page-1 plan.
     * Returns (results, probed-page-number). Results may be empty if the page was empty/filtered.
     * Records progress in the discovery progress table regardless of outcome.
     * CancellationException is always rethrown.
     *
     * v0.7.39: uses full progress records from the progress table (not candidate memory
     * knownPages), so empty/filtered/error pages are tracked and not retried.
     * v0.7.41 follow-up: applies the same hide-known context ([hideKnownManga]) as live page-one,
     * cache, memory, and group recommendations, so localizedCount/filteredCount/scoredCount/
     * visibleCount/progressStatus/returned recommendations/candidate memory are all derived from
     * the fully filtered result — a known-only page is never recorded as successful/visible.
     */
    internal data class AdditionalPageResult(
        val recommendations: List<PersonalRecommendation>,
        val page: Int,
        val consumedCandidates: Int,
        val observation: ForYouNaturalRequestObservation.Contribution? = null,
        val mayAdvance: Boolean = true,
    )

    private suspend fun saveQualifiedSlate(
        sourceId: Long,
        queryKey: String,
        fingerprint: String,
        cards: List<PersonalRecommendation>,
        request: ForYouNaturalRequestObservation.Request?,
    ) {
        val reasons = cards.flatMap { it.matchedGroups }.distinct().take(MAX_REASON_TAGS).joinToString(", ").ifBlank { null }
        val cacheKey = cacheKey(sourceId, queryKey, fingerprint)
        try {
            val written = saveToCache(sourceId, queryKey, fingerprint, cards.map { it.manga }, cards.map { it.score }, reasons)
            if (request == null) {
                naturalObservation.forgetCache(cacheKey)
            } else {
                naturalObservation.rememberCache(cacheKey, fingerprint, request, written, written.expiresAt)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.WARN) { "Could not cache the For You source row" }
        }
    }

    private suspend fun runObservedPersonalizedSearch(
        source: Source,
        searchParams: GenreFilterMapper.SearchParams,
        page: Int,
        request: ForYouNaturalRequestObservation.Request?,
        bypassSuppression: Boolean = false,
    ): eu.kanade.tachiyomi.source.model.MangasPage {
        try {
            val runtimeResult = SourceRuntime.run(
                source,
                SourceRuntimeOperation.Search,
                coroutineDispatcher,
                bypassSuppression = bypassSuppression,
            ) {
                naturalObservation.providerStart(request)
                getSearchManga(page, searchParams.textQuery, searchParams.filters).also {
                    naturalObservation.providerReturn(request, it.mangas.size)
                }
            }
            val outcome = when {
                runtimeResult.isSuccess -> ForYouNaturalRequestObservation.Terminal.RETURNED
                runtimeResult.exceptionOrNull() is eu.kanade.tachiyomi.source.SourceTemporarilyUnavailableException &&
                    request?.invoked != true ->
                    ForYouNaturalRequestObservation.Terminal.SUPPRESSED
                else -> ForYouNaturalRequestObservation.Terminal.ERROR
            }
            naturalObservation.terminal(request, outcome)
            return runtimeResult.getOrThrowSourceRuntimeException()
        } catch (e: CancellationException) {
            naturalObservation.terminal(request, ForYouNaturalRequestObservation.Terminal.CANCELLED)
            throw e
        } catch (e: Throwable) {
            naturalObservation.terminal(request, ForYouNaturalRequestObservation.Terminal.ERROR)
            throw e
        }
    }

    internal suspend fun discoverAdditionalPageObserved(
        source: Source,
        // KMK --> v0.7.40: full progress records replace Set<Int> so planner can classify failures
        progressRecords: List<RecommendationDiscoveryProgress>,
        // KMK <--
        queryKey: String,
        topTags: List<String>,
        fingerprint: String,
        queryStrategy: String?,
        searchParams: GenreFilterMapper.SearchParams,
        tasteByKey: Map<MangaTasteKey, MangaTaste>,
        visibility: RatedMangaVisibility,
        seenKeys: Set<SeenMangaKey>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        minChapterCount: Int,
        // KMK --> v0.7.41 follow-up: hide-known context so extra-page candidates use the same
        // shared visibility policy as live page-one, cache, memory, and group recommendations
        hideKnownManga: Boolean,
        candidateBudget: Int,
        refreshGeneration: Long,
        observationQuery: String,
        enrichLimit: Int = 0,
        // KMK <--
    ): AdditionalPageResult {
        // KMK --> v0.7.40: planner now classifies retryable vs permanent failures
        val nowMs = clock()
        val nextPage = RecommendationDiscoveryPlanner.nextPageToProbe(progressRecords, nowMs)
            ?: return AdditionalPageResult(emptyList(), 0, 0)
        // KMK <--
        if (!currentCoroutineContext().isActive) return AdditionalPageResult(emptyList(), nextPage, 0)

        // KMK --> v0.7.40: carry forward attempt_count for the page being probed (for retry tracking)
        val existingRecord = progressRecords.find { it.page == nextPage }
        val baseAttemptCount = existingRecord?.attemptCount ?: 0
        // KMK <--

        var rawCount = 0
        var localizedCount = 0
        var scoredCount = 0
        var visibleCount = 0
        var filteredCount = 0
        var progressStatus = RecommendationDiscoveryProgress.STATUS_ERROR
        var errorMessage: String? = null
        // KMK --> v0.7.40: retry metadata defaults
        var failureKind: String? = null
        var nextRetryAt: Long? = null
        // KMK <--

        // KMK --> v0.7.40: bounded timeout on additional-page search only (not page-1)
        // v0.8.20: converted from runCatching to explicit try/catch -- the previous
        // runCatching { ... }.onFailure { if (e is CancellationException) throw e ... } looked safe,
        // but the two NESTED runCatching calls below (chapterCounts/knownIds) swallowed
        // CancellationException internally before it could ever reach this outer rethrow. Every
        // suspend boundary in this block now rethrows cancellation explicitly.
        val request = naturalObservation.requestStart(
            refreshGeneration,
            source.id,
            observationQuery,
            fingerprint,
            nextPage,
        )
        val result = try {
            run innerRun@{
                // KMK v0.8.10-fix7: routed through SourceRuntime instead of a raw call inside
                // withContext -- registers a recoverable failure (including an extension
                // LinkageError) in SourceRuntimeFailureRegistry. getOrThrowSourceRuntimeException()
                // converts a recoverable failure into RecoverableSourceRuntimeException (an
                // Exception) rather than rethrowing a raw Error. A genuinely fatal error or
                // CancellationException still propagates directly out of SourceRuntime.run() itself.
                val pageResult = withTimeoutOrNull(ADDITIONAL_PAGE_TIMEOUT_MS) {
                    runObservedPersonalizedSearch(source, searchParams, nextPage, request)
                } ?: run {
                    // Explicit local probe timeout — a transient, retryable failure.
                    progressStatus = RecommendationDiscoveryProgress.STATUS_ERROR
                    failureKind = RecommendationDiscoveryProgress.FAILURE_KIND_RETRYABLE
                    errorMessage = "Additional-page search timed out after ${ADDITIONAL_PAGE_TIMEOUT_MS}ms"
                    return@innerRun AdditionalPageResult(emptyList(), nextPage, 0)
                }
                // KMK <--
                val rawSMangas = RecommendationRawCandidatePolicy.distinctWithinLimit(
                    pageResult.mangas,
                    candidateBudget.coerceAtMost(RecommendationDiscoveryPlanner.MAX_NEW_CANDIDATES_PER_DISCOVERY_PAGE),
                ) { it.url }

                rawCount = rawSMangas.size
                if (rawSMangas.isEmpty()) {
                    progressStatus = if (pageResult.hasNextPage) {
                        RecommendationDiscoveryProgress.STATUS_EMPTY
                    } else {
                        RecommendationDiscoveryProgress.STATUS_LAST_PAGE
                    }
                    return@innerRun AdditionalPageResult(emptyList(), nextPage, 0, mayAdvance = pageResult.hasNextPage)
                }

                val raw = rawSMangas.map { it.toDomainManga(source.id) }
                // KMK --> v0.7.40 Deliverable D: use shared visibility policy in extra-page path
                val allLocalized = networkToLocalManga(raw)
                val chapterCounts = if (minChapterCount > 0 && allLocalized.isNotEmpty()) {
                    try {
                        knownChapterCounts(allLocalized.map { it.id })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyMap()
                    }
                } else {
                    emptyMap()
                }
                val knownIds = if (hideKnownManga) knownOrUnverifiedIds(allLocalized.map { it.id }) else emptySet()
                val localized = filterVisibleCandidates(
                    allLocalized,
                    tasteByKey,
                    visibility,
                    seenKeys,
                    knownIds,
                    minChapterCount,
                    chapterCounts,
                )
                // KMK <--

                localizedCount = localized.size
                filteredCount = rawCount - localizedCount

                val enriched = enricher.enrich(source, localized, rawSMangas.associateBy { it.url }, enrichLimit)
                val scored = PersonalRecommendationScorer.rankCandidates(
                    enriched,
                    profile,
                    aliasMap,
                    rawSMangas.size,
                    focus = currentCoroutineContext()[RecommendationFocusPolicy.Discovery],
                )
                scoredCount = scored.size

                val results = scored.map {
                    PersonalRecommendation(it.manga, it.score, it.matchedGroups, scoreSnapshot = ForYouWhyThis.snapshot(it, aliasMap, profile))
                }
                visibleCount = results.size
                progressStatus = when {
                    !pageResult.hasNextPage -> RecommendationDiscoveryProgress.STATUS_LAST_PAGE
                    results.isNotEmpty() -> RecommendationDiscoveryProgress.STATUS_SUCCESS
                    rawCount > 0 -> RecommendationDiscoveryProgress.STATUS_FILTERED
                    else -> RecommendationDiscoveryProgress.STATUS_EMPTY
                }
                AdditionalPageResult(results, nextPage, rawSMangas.size, mayAdvance = pageResult.hasNextPage)
            }
        } catch (e: CancellationException) {
            // Cancellation is never recorded as a failed retry — rethrow before any progress write.
            throw e
        } catch (e: Exception) {
            // KMK --> v0.7.40: classify failure kind for retry policy
            progressStatus = RecommendationDiscoveryProgress.STATUS_ERROR
            errorMessage = RecommendationErrorClassifier.classifyToStorageKey(e)
            failureKind = RecommendationRetryClassifier.classify(e)
            // KMK <--
            AdditionalPageResult(emptyList(), nextPage, 0)
        }

        // KMK --> v0.7.41: compute the terminal retry state after the probe resolves.
        // A retryable failure that just used its final allowed attempt persists as STATUS_EXHAUSTED
        // (terminal, retained diagnostic, nextRetryAt = null). Earlier retryable failures schedule a
        // backoff; permanent failures never retry.
        var attemptCount = baseAttemptCount
        if (progressStatus == RecommendationDiscoveryProgress.STATUS_ERROR) {
            attemptCount = (baseAttemptCount + 1).coerceAtMost(RecommendationRetryClassifier.MAX_ATTEMPTS)
            if (failureKind == RecommendationDiscoveryProgress.FAILURE_KIND_RETRYABLE) {
                if (attemptCount >= RecommendationRetryClassifier.MAX_ATTEMPTS) {
                    progressStatus = RecommendationDiscoveryProgress.STATUS_EXHAUSTED
                    nextRetryAt = null
                } else {
                    nextRetryAt = RecommendationRetryClassifier.nextRetryAt(baseAttemptCount, nowMs)
                }
            } else {
                // Permanent failure — no retry scheduled.
                nextRetryAt = null
            }
        }

        // Record progress with the resolved retry metadata.
        currentCoroutineContext().ensureActive()
        try {
            progressStore.recordProgress(
                sourceId = source.id,
                querySignature = queryKey,
                queryTags = topTags,
                queryStrategy = queryStrategy,
                page = nextPage,
                profileFingerprint = fingerprint,
                rawCount = rawCount,
                localizedCount = localizedCount,
                scoredCount = scoredCount,
                visibleCount = visibleCount,
                filteredCount = filteredCount,
                status = progressStatus,
                errorMessage = errorMessage,
                attemptCount = attemptCount,
                nextRetryAt = nextRetryAt,
                failureKind = failureKind,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
        }
        // KMK <--

        return result.copy(
            observation = request?.let {
                ForYouNaturalRequestObservation.Contribution(
                    it,
                    result.recommendations.map { recommendation -> recommendation.manga.source to recommendation.manga.url }.toSet(),
                )
            },
        )
    }

    // KMK <--

    @Composable
    fun getManga(initialManga: Manga, generation: Long): androidx.compose.runtime.State<Manga> =
        forYouCardState(initialManga, generation, ::onCardShown, getMangaInteractor::subscribe)

    // KMK v0.8.16 -->
    /**
     * Bulk rate: reuses the same exclusive-rating write path as manga detail/Rated Manga screens.
     *
     * KMK v0.8.17-fix1: now suspends and returns a [BulkTasteActionOutcome] instead of firing-and-
     * forgetting inside `screenModelScope.launch` with a swallowing `runCatching` -- the caller (the
     * Tab) awaits this in its own coroutine scope and shows real success/failure feedback.
     * Each committed rating contributes to the result and Action History, including when a later
     * write in the selection fails.
     */
    suspend fun rateSelected(manga: List<Manga>, rating: tachiyomi.domain.taste.model.MangaRating): BulkTasteOutcome {
        var succeeded = 0
        val recordWrite = exh.util.EvaluationModeJournalRecorder.recordRatingWrites(rating, manga.size)
        try {
            setMangaTasteBatch.awaitWithUndo(manga, rating) { receipt ->
                succeeded++
                recordWrite(receipt)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.WARN) { "Could not save every selected rating" }
        }
        // The batch reports each committed write in input order, including before a later write fails.
        propagateConfirmedLocalTracking(manga.take(succeeded))
        return BulkTasteOutcome(manga.size, succeeded, manga.size - succeeded)
    }

    /** Leaves these manga out of For You. No rating, no effect on tags. Returns the ones that were not hidden before, for Undo. */
    internal fun hideSelected(manga: List<Manga>): Set<MangaTasteKey> =
        hiddenManga.hide(manga.map { MangaTasteKey(it.source, it.url) }, clock())

    internal fun showHiddenAgain(keys: Set<MangaTasteKey>) = hiddenManga.show(keys)

    suspend fun markSelectedNotInterested(manga: List<Manga>): BulkTasteOutcome {
        val rating = tachiyomi.domain.taste.model.MangaRating.NOT_INTERESTED
        val recordWrite = exh.util.EvaluationModeJournalRecorder.recordRatingWrites(rating, manga.size)
        var succeeded = 0
        try {
            setMangaTasteBatch.awaitWithUndo(manga, rating) { receipt ->
                succeeded++
                recordWrite(receipt)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return BulkTasteOutcome(manga.size, succeeded, manga.size - succeeded)
        }
        return BulkTasteOutcome(manga.size, succeeded, manga.size - succeeded)
    }

    // Use the source and URL because a recommendation may carry a temporary manga ID.
    // Each database write returns the exact rating removed, for both Undo and Action history.
    suspend fun clearSelectedRatings(manga: List<Manga>): Pair<BulkTasteOutcome, List<Pair<MangaTasteClearReceipt, String>>> {
        val deleted = mutableListOf<MangaTasteClearReceipt>()
        var failures = 0
        val journalEntries: List<exh.util.EvaluationJournalEntry>
        try {
            for (target in manga) {
                try {
                    clearMangaTaste.awaitWithUndo(target.source, target.url)?.let(deleted::add)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failures++
                }
            }
        } finally {
            journalEntries = exh.util.EvaluationModeJournalRecorder.buildRatingChangeFromTaste(
                deleted.map { it.deleted },
                null,
                exh.util.EvaluationJournalActionType.CLEAR_RATING,
            ).zip(deleted) { entry, receipt -> entry.copy(ratingClear = receipt) }
            exh.util.EvaluationModeJournalRecorder.commit(journalEntries)
        }
        val cleared = deleted.zip(journalEntries.map { it.id })
        return BulkTasteOutcome(manga.size, deleted.size, failures) to cleared
    }

    suspend fun restoreClearedRatings(snapshot: List<Pair<MangaTasteClearReceipt, String>>): BulkTasteOutcome {
        var restored = 0
        for ((receipt, journalId) in snapshot) {
            try {
                if (clearMangaTaste.undo(receipt)) {
                    restored++
                    exh.util.EvaluationModeUndoJournal.removeById(journalId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
        }
        return BulkTasteOutcome(snapshot.size, restored, snapshot.size - restored)
    }

    private suspend fun propagateConfirmedLocalTracking(manga: List<Manga>) {
        manga.distinctBy { it.source to it.url }.forEach { origin ->
            try {
                confirmedGroupLocalTrackingPropagator.ensureTrackedForRating(
                    confirmedMangaGroupTargets.await(origin),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                logcat(LogPriority.WARN) { "Could not start local tracking for a rated manga" }
            }
        }
    }
    // KMK <--

    // KMK --> v0.8.24
    /** Chapter counts known for [ids]: the local chapter rows first, then counts For You checked earlier. */
    private val chapterCountChecker by lazy {
        RecommendationChapterCountChecker(sourceManager, sourcePreferences, coroutineDispatcher)
    }

    private suspend fun knownChapterCounts(ids: Collection<Long>): Map<Long, Long> =
        chapterCountChecker.knownCounts(ids, getChapterCounts.await(ids))

    /**
     * Loads the chapter lists of a few shown picks whose chapter count is unknown (see [ForYouChapterCountCheck]),
     * remembers the counts and removes picks below [minChapterCount] from this refresh's rows and Top Picks. Only touches
     * the refresh that showed them; any failure leaves the pick as it is.
     */
    private suspend fun checkShownChapterCounts(refreshGeneration: Long, minChapterCount: Int, limit: Int) {
        val shown = mutableState.value
        if (shown.resultGeneration != refreshGeneration) return
        val rows = shown.sourceOrder.mapNotNull { source ->
            (shown.items[source] as? PersonalRecommendationResult.Success)?.result?.map { it.manga }
        }
        // KMK v0.9.0: only the first cards of each row now; the rest are checked as they are scrolled into view
        val first = ForYouChapterCountCheck.firstCards(rows)
        shownChapterCounts.check(refreshGeneration, minChapterCount, first, limit)
    }

    private val shownChapterCounts by lazy {
        ForYouShownChapterCounts(
            checker = chapterCountChecker,
            localCounts = getChapterCounts::await,
            currentGeneration = { mutableState.value.resultGeneration },
            savingData = {
                ForYouDataSavingPolicy.isActive(
                    ForYouDataSaving.resolve(sourcePreferences.recommendationDataSaving().get()),
                    isNetworkConstrained(),
                )
            },
            removeTooShort = ::removeTooShort,
        )
    }

    private data class ShownCard(val manga: Manga, val generation: Long)

    private val shownCards = Channel<ShownCard>(Channel.UNLIMITED)
    private val shownCardWorker by lazy {
        screenModelScope.launch(effectiveSearchDispatcher) {
            while (isActive) {
                val batch = mutableListOf(shownCards.receive())
                kotlinx.coroutines.delay(ForYouChapterCountCheck.SHOWN_CARD_BATCH_MS)
                ForYouVisibility.process.awaitVisible()
                while (true) batch += shownCards.tryReceive().getOrNull() ?: break
                val generation = mutableState.value.resultGeneration
                val cards = batch.filter { it.generation == generation }.map { it.manga }
                try {
                    shownChapterCounts.check(generation, minChapterCount(), listOf(cards), cards.size, viewport = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.WARN) { "KMK For You: chapter count check for shown cards failed" }
                }
            }
        }
    }

    private fun onCardShown(manga: Manga, generation: Long) {
        val state = mutableState.value
        if (state.isOffline || state.checkingEligibility || manga.id <= 0 || minChapterCount() <= 0) return
        shownCardWorker
        shownCards.trySend(ShownCard(manga, generation))
    }
    // KMK <--

    private fun removeTooShort(refreshGeneration: Long, minChapterCount: Int, counts: Map<Long, Long>) {
        val tooShort = counts.filterValues { it < minChapterCount }.keys
        if (tooShort.isEmpty()) return
        fun PersonalRecommendationResult?.without(): PersonalRecommendationResult? =
            if (this is PersonalRecommendationResult.Success) copy(result = result.filterNot { it.manga.id in tooShort }) else this
        mutableState.update { state ->
            if (state.resultGeneration != refreshGeneration) return@update state
            state.copy(
                items = state.items.mutate { map ->
                    val affected = map.filterValues { value ->
                        value is PersonalRecommendationResult.Success && value.result.any { it.manga.id in tooShort }
                    }.keys
                    affected.forEach { source -> map[source] = map[source].without()!! }
                },
                combinedResult = state.combinedResult.without(),
                combinedDetailResult = state.combinedDetailResult.without(),
            )
        }
    }

    /** A source past its limit (see [ForYouSourceDeadlinePolicy]) ends as an error row; its late result is dropped. */
    private object ForYouSourceDeadline {
        fun timedOut(
            running: kotlinx.coroutines.Deferred<SourceSearchOutcome>,
            source: Source,
            limitMs: Long,
        ): SourceSearchOutcome {
            running.cancel()
            return SourceSearchOutcome(
                source = source,
                result = PersonalRecommendationResult.Error(ForYouSourceTimeoutException(limitMs / 1000)),
                successfulStrategy = null,
                status = RecommendationSourceRunStatus(source.id, RecommendationSourceStatus.Error),
                isUseful = false,
            )
        }
    }
    // KMK <--

    // KMK --> v0.8.24
    /**
     * Every way a source's search can end goes through here: when it ended "Filtered out" (results came back, none matched
     * the taste) with an empty row and looser matches are on, the row shows a few looser matches from this search's own
     * candidates (see [ForYouLooserMatchPolicy]). Status, usefulness and strategy are unchanged.
     */
    private suspend fun withLooserMatches(
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        search: suspend () -> SourceSearchOutcome,
    ): SourceSearchOutcome {
        val outcome = search()
        val pool = currentCoroutineContext()[LooserCandidatePool] ?: return outcome
        val result = outcome.result as? PersonalRecommendationResult.Success ?: return outcome
        if (!result.isEmpty || outcome.status.status != RecommendationSourceStatus.FilteredOut) return outcome
        val looser = ForYouLooserMatchPolicy.pick(pool.snapshot(), profile, aliasMap)
        return if (looser.isEmpty()) outcome else outcome.copy(result = PersonalRecommendationResult.Success(looser))
    }

    /** A resting source answered again. */
    private fun endRest(refreshGeneration: Long, source: Source) {
        mutableState.update { state ->
            if (state.resultGeneration != refreshGeneration) state else state.copy(resting = state.resting.remove(source))
        }
    }

    /**
     * Removes the Loading rows of [sourceIds] that were stopped once enough rows were useful. Only touches the refresh
     * that owns them: a newer refresh's rows are never changed. Finished rows are left as they are.
     */
    private fun stopUnfinishedSources(
        refreshGeneration: Long,
        sourceIds: Set<Long>,
        priorErrors: Map<Long, PersonalRecommendationResult.Error>,
    ) {
        mutableState.update { state ->
            if (state.resultGeneration != refreshGeneration) return@update state
            val stopped = state.items.filter { (source, result) ->
                source.id in sourceIds && result is PersonalRecommendationResult.Loading
            }.keys
            if (stopped.isEmpty()) return@update state
            state.copy(
                items = state.items.mutate { rows ->
                    for (source in stopped) {
                        val error = priorErrors[source.id]
                        if (error == null) rows.remove(source) else rows[source] = error
                    }
                },
            )
        }
    }
    // KMK <--

    private fun updateItem(
        refreshGeneration: Long,
        source: Source,
        result: PersonalRecommendationResult,
        status: RecommendationSourceRunStatus? = null,
        completedSourceResults: MutableMap<Long, Pair<Source, List<PersonalRecommendation>>>,
        sourcePriority: Map<Long, Int>,
        observation: List<ForYouNaturalRequestObservation.Contribution> = emptyList(),
    ) {
        if (naturalObservationEnabled() && observation.isNotEmpty()) {
            synchronized(loadLaunchLock) {
                if (refreshGeneration != activeRefreshGeneration.get() ||
                    refreshGeneration != mutableState.value.resultGeneration
                ) {
                    ForYouRefreshTelemetry.staleResultRejected(refreshGeneration, activeRefreshGeneration.get(), source.id)
                    naturalObservation.dropped(observation)
                    return
                }
                // Lock order: loadLaunchLock -> accumulatorLock -> pure event publication.
                val (rowResult, detailResult) = synchronized(accumulatorLock) {
                    // KMK v0.8.24: looser matches stay in their own row, never in Top Picks
                    val topPicksEligible = (result as? PersonalRecommendationResult.Success)?.result?.filterNot { it.looser }.orEmpty()
                    if (topPicksEligible.isNotEmpty()) {
                        completedSourceResults[source.id] = source to topPicksEligible
                    } else {
                        completedSourceResults.remove(source.id)
                    }
                    combinedAccumulator.clear()
                    completedSourceResults.entries.withIndex()
                        .sortedWith(compareBy({ sourcePriority[it.value.key] ?: Int.MAX_VALUE }, { it.index }))
                        .forEach { (_, entry) -> combinedAccumulator.add(entry.value.second, entry.key) }
                    val detailRanked = combinedAccumulator.rankForDisplay(currentBoostedSourceIds, TOP_PICKS_DETAIL_CAP, currentLikedSourceIds)
                    val rowRanked = detailRanked.take(TOP_PICKS_ROW_CAP)
                    Pair(
                        if (rowRanked.isEmpty()) null else PersonalRecommendationResult.Success(rowRanked),
                        if (detailRanked.isEmpty()) null else PersonalRecommendationResult.Success(detailRanked),
                    )
                }
                while (true) {
                    val state = mutableState.value
                    if (refreshGeneration != activeRefreshGeneration.get() || state.resultGeneration != refreshGeneration) {
                        ForYouRefreshTelemetry.staleResultRejected(refreshGeneration, activeRefreshGeneration.get(), source.id)
                        naturalObservation.dropped(observation)
                        return
                    }
                    val next = state.copy(
                        items = state.items.mutate { it[source] = result },
                        combinedResult = rowResult,
                        combinedDetailResult = detailResult,
                        sourceStatuses = if (status != null) {
                            state.sourceStatuses.mutate { it[source.id] = status }
                        } else {
                            state.sourceStatuses
                        },
                    )
                    if (mutableState.compareAndSet(state, next)) {
                        val retained = (result as? PersonalRecommendationResult.Success)?.result.orEmpty()
                            .map { it.manga.source to it.manga.url }.toSet()
                        naturalObservation.committed(observation, retained)
                        ForYouRefreshTelemetry.resultPublished(refreshGeneration, source.id, retained.size)
                        if (result is PersonalRecommendationResult.Success && result.result.isNotEmpty()) {
                            ForYouRefreshTelemetry.firstResult(refreshGeneration, result.result.size)
                            ForYouStartupTrace.mark("first_row_published")
                        }
                        return
                    }
                }
            }
        }
        if (!RecommendationRefreshGenerationPolicy.shouldAccept(
                candidateGeneration = refreshGeneration,
                activeGeneration = activeRefreshGeneration.get(),
            )
        ) {
            ForYouRefreshTelemetry.staleResultRejected(refreshGeneration, activeRefreshGeneration.get(), source.id)
            return
        }

        val (rowResult, detailResult) = synchronized(accumulatorLock) {
            if (!RecommendationRefreshGenerationPolicy.shouldAccept(
                    candidateGeneration = refreshGeneration,
                    activeGeneration = activeRefreshGeneration.get(),
                )
            ) {
                ForYouRefreshTelemetry.staleResultRejected(refreshGeneration, activeRefreshGeneration.get(), source.id)
                return
            }
            // KMK v0.8.24: looser matches stay in their own row, never in Top Picks
            val topPicksEligible = (result as? PersonalRecommendationResult.Success)?.result?.filterNot { it.looser }.orEmpty()
            if (topPicksEligible.isNotEmpty()) {
                completedSourceResults[source.id] = source to topPicksEligible
            } else {
                completedSourceResults.remove(source.id)
            }
            // Searches complete independently, but merge representatives and ties must remain
            // deterministic in the user's source-priority order rather than network completion order.
            combinedAccumulator.clear()
            completedSourceResults.entries
                .withIndex()
                .sortedWith(compareBy({ sourcePriority[it.value.key] ?: Int.MAX_VALUE }, { it.index }))
                .forEach { (_, entry) -> combinedAccumulator.add(entry.value.second, entry.key) }
            val detailRanked = combinedAccumulator.rankForDisplay(currentBoostedSourceIds, TOP_PICKS_DETAIL_CAP, currentLikedSourceIds)
            val rowRanked = detailRanked.take(TOP_PICKS_ROW_CAP)
            Pair(
                if (rowRanked.isEmpty()) null else PersonalRecommendationResult.Success(rowRanked),
                if (detailRanked.isEmpty()) null else PersonalRecommendationResult.Success(detailRanked),
            )
        }
        if (result is PersonalRecommendationResult.Success && result.result.isNotEmpty()) {
            ForYouRefreshTelemetry.firstResult(refreshGeneration, result.result.size)
        }
        var committed = false
        mutableState.update { state ->
            if (!RecommendationRefreshGenerationPolicy.shouldAccept(
                    candidateGeneration = refreshGeneration,
                    activeGeneration = activeRefreshGeneration.get(),
                )
            ) {
                committed = false
                return@update state
            }
            committed = true
            state.copy(
                items = state.items.mutate { it[source] = result },
                combinedResult = rowResult,
                combinedDetailResult = detailResult,
                sourceStatuses = if (status != null) {
                    state.sourceStatuses.mutate { it[source.id] = status }
                } else {
                    state.sourceStatuses
                },
            )
        }
        if (committed) {
            ForYouRefreshTelemetry.resultPublished(
                refreshGeneration,
                source.id,
                (result as? PersonalRecommendationResult.Success)?.result?.size ?: 0,
            )
        } else {
            ForYouRefreshTelemetry.staleResultRejected(refreshGeneration, activeRefreshGeneration.get(), source.id)
        }
    }

    // KMK v0.8.14-fix1 -->
    /**
     * Builds and persists a read-only preview snapshot for Recommendation Settings' "For You sources"
     * screen -- Top Picks first (if visible), then each visible source row in priority order, each
     * capped defensively. Only persists when at least one row has visible manga, so a run that ended
     * with nothing to show never overwrites a previous good snapshot with an empty one. Never touches a
     * source, the network, or install/update logic -- this runs after the real fetch already completed.
     */
    private fun persistForYouPreviewSnapshot(dedupedMap: PersistentMap<Source, PersonalRecommendationResult>) {
        val rows = mutableListOf<RecommendationForYouPreviewRow>()

        (mutableState.value.combinedResult as? PersonalRecommendationResult.Success)?.let { topPicks ->
            if (topPicks.result.isNotEmpty()) {
                rows += RecommendationForYouPreviewRow(
                    rowKey = "top_picks",
                    rowType = RecommendationForYouPreviewRowType.TOP_PICKS,
                    title = "",
                    subtitle = "",
                    mangas = topPicks.result.map { it.toPreviewManga() },
                )
            }
        }

        for (source in mutableState.value.forYouSourceDisplayOrder(dedupedMap, settled = true)) {
            val result = dedupedMap[source] as? PersonalRecommendationResult.Success ?: continue
            if (result.isEmpty) continue
            rows += RecommendationForYouPreviewRow(
                rowKey = source.id.toString(),
                rowType = RecommendationForYouPreviewRowType.SOURCE,
                // KMK --> v0.8.19: evaluation mode source-name obfuscation
                title = if (sourcePreferences.evaluationMode().get()) {
                    EvaluationModeFormatter.sourceLabel(source.id)
                } else {
                    source.name
                },
                // KMK <--
                subtitle = "",
                mangas = result.result.map { it.toPreviewManga() },
            )
        }

        if (rows.isEmpty()) return

        sourcePreferences.recommendationForYouPreviewSnapshot().set(
            RecommendationForYouPreviewSnapshotStore.serialize(
                RecommendationForYouPreviewSnapshot(capturedAt = clock(), rows = rows),
            ),
        )
    }

    private fun PersonalRecommendation.toPreviewManga() = RecommendationForYouPreviewManga(
        mangaId = manga.id,
        sourceId = manga.source,
        url = manga.url,
        title = manga.title,
        thumbnailUrl = manga.thumbnailUrl,
    )
    // KMK <--

    @Immutable
    data class State(
        val items: PersistentMap<Source, PersonalRecommendationResult> = persistentMapOf(),
        val refreshRows: Map<Source, PersonalRecommendationResult> = emptyMap(),
        val searchContexts: PersistentMap<Long, RecommendationSearchContext> = persistentMapOf(),
        // KMK -->
        /** Sources with rows from the active search. */
        val sourceOrder: PersistentList<Source> = persistentListOf(),
        /** Current priority can change as evidence arrives, without fetching these rows again. */
        val configuredSourceOrder: PersistentList<Long> = persistentListOf(),
        val automaticSourceOrder: Boolean = false,
        val pinnedSourceIds: Set<Long> = emptySet(),
        val inFlightSourceOrder: List<Long>? = null,
        val sourceOrderQuality: Map<Long, Double> = emptyMap(),
        val sourceOrderPreferenceBonuses: Map<Long, Double> = emptyMap(),
        /** Top Picks row — up to [TOP_PICKS_ROW_CAP] results derived from all fetched source results. */
        val combinedResult: PersonalRecommendationResult? = null,
        /** Full Top Picks detail — up to [TOP_PICKS_DETAIL_CAP] results for the drill-down screen. */
        val combinedDetailResult: PersonalRecommendationResult? = null,
        /** Per-source last-run statuses — updated as each source completes. */
        val sourceStatuses: PersistentMap<Long, RecommendationSourceRunStatus> = persistentMapOf(),
        // KMK <--
        // KMK v0.8.24: results of "Check source" on failing rows, by source id
        val sourceChecks: PersistentMap<Long, ForYouSourceFailurePolicy.Check> = persistentMapOf(),
        /** Sources that kept failing. They have no row; see [restingSources]. */
        val resting: PersistentMap<Source, ForYouSourceFailurePolicy.Cause> = persistentMapOf(),
        val queuedRetrySourceIds: Set<Long> = emptySet(),
        val activeRetrySourceIds: Set<Long> = emptySet(),
        val waitingRetrySourceIds: Set<Long> = emptySet(),
        val isLoading: Boolean = true,
        val loadFailed: Boolean = false,
        val profileIsEmpty: Boolean = false,
        // KMK --> v0.7.25: true when device has no internet at load time
        val isOffline: Boolean = false,
        // KMK <--
        // bumped exactly once per
        // load()/refresh() call, at the same point `items` is reset to empty. The Tab keys its
        // exposure-recording LaunchedEffect on this value (plus "every source finished") so a stale
        // in-flight recording coroutine from a superseded refresh is cancelled, and recomposition
        // alone (no generation change) never re-records.
        val resultGeneration: Long = 0,
        val automaticRetryParent: Long? = null,
        val serverWaitDeadlines: Map<Long, Long> = emptyMap(),
        val retryDisplayParent: Long? = null,
        // Shared focus-criteria alias map (see
        // buildFocusAliasMap) and the known-group universe (see buildFocusKnownGroups), both
        // computed once per refresh() from GetTagAliases -- not limited to whatever genres happen
        // to be in the currently-loaded result set. Threaded into every production
        // RecommendationFocusPresentationPolicy.apply call so alias-aware focus filtering is
        // actually exercised in Top Picks and every source lane, not just in isolated policy tests.
        val focusAliasMap: Map<String, String> = emptyMap(),
        val focusKnownGroups: Set<String> = emptySet(),
        // KMK v0.8.24: the user's strongest liked tags, listed first in Focus
        val focusPreferredGroups: Set<String> = emptySet(),
        // Snapshot for retained offline rows. Unchanged weights preserve exposure and lane ordering.
        val recentWeights: Map<String, Double> = emptyMap(),
        val versionSeparations: ForYouVersionSeparations = ForYouVersionSeparations(),
        val boostedSources: Set<Long> = emptySet(),
        // KMK
        val likedSources: Set<Long> = emptySet(),
        val checkingEligibility: Boolean = false,
    ) {
        /** Resting sources without a row. One that is being retried by hand shows as a row instead. */
        internal val restingSources: List<Source>
            get() = resting.keys.filter { it !in items }.sortedBy { source ->
                inFlightSourceOrder.orEmpty().indexOf(source.id).takeIf { it >= 0 } ?: Int.MAX_VALUE
            }

        internal fun waitingForServer(now: Long): Set<Long> = serverWaitDeadlines.filterValues { it > now }.keys

        internal fun restoreInterruptedRows(): State {
            if (refreshRows.isEmpty()) return this
            val completed = items.filterValues { it is PersonalRecommendationResult.Success }
            val ids = completed.keys.mapTo(HashSet()) { it.id }
            val restore = refreshRows.filterKeys { it.id !in ids }
            return copy(
                items = (restore + completed).toPersistentMap(),
                sourceOrder = (sourceOrder + restore.keys).distinctBy { it.id }
                    .sortedBy { inFlightSourceOrder.orEmpty().indexOf(it.id) }.toPersistentList(),
                refreshRows = emptyMap(),
                checkingEligibility = true,
            )
        }

        internal fun settled(): State = copy(
            refreshRows = emptyMap(),
            checkingEligibility = false,
            isLoading = false,
            queuedRetrySourceIds = emptySet(),
            activeRetrySourceIds = emptySet(),
            waitingRetrySourceIds = emptySet(),
        )

        // Keep the same rendered feed while individual rows retry. Network writes still use resultGeneration.
        val displayGeneration: Long get() = retryDisplayParent ?: resultGeneration

        internal fun withoutLoadingRows(): State =
            withoutSourceRows(items.filterValues { it is PersonalRecommendationResult.Loading }.keys.mapTo(HashSet()) { it.id })

        internal fun withoutSourceRows(sourceIds: Set<Long>): State {
            if (sourceIds.isEmpty()) return this
            return copy(
                items = items.mutate { rows -> rows.keys.filter { it.id in sourceIds }.forEach(rows::remove) },
                sourceOrder = sourceOrder.filterNot { it.id in sourceIds }.toPersistentList(),
                sourceStatuses = sourceStatuses.mutate { statuses -> sourceIds.forEach(statuses::remove) },
                searchContexts = searchContexts.mutate { contexts -> sourceIds.forEach(contexts::remove) },
            )
        }

        val progress: Int = items.count { it.value !is PersonalRecommendationResult.Loading }
        val total: Int = items.size

        internal fun focusedTopPicks(
            focus: RecommendationFocusPolicy.FocusCriteria,
            detail: Boolean = false,
        ): PersonalRecommendationResult.Success? {
            val accumulator = CombinedPicksAccumulator(versionSeparations::canMerge)
            sourceOrder.forEach { source ->
                val filtered = RecommendationFocusPresentationPolicy.apply(items[source], focus, focusAliasMap).filtered
                if (filtered is PersonalRecommendationResult.Success) accumulator.add(filtered.result, source.id)
            }
            val cap = if (detail) TOP_PICKS_DETAIL_CAP else TOP_PICKS_ROW_CAP
            return PersonalRecommendationResult.Success(accumulator.rankForDisplay(boostedSources, cap, likedSources))
        }

        internal fun dedupedItems(
            focus: RecommendationFocusPolicy.FocusCriteria = RecommendationFocusPolicy.FocusCriteria.EMPTY,
        ): PersistentMap<Source, PersonalRecommendationResult> {
            val eligibleRows = items.mapValues { (_, result) ->
                RecommendationFocusPresentationPolicy.apply(result, focus, focusAliasMap).filtered ?: result
            }
            val candidates = eligibleRows.values.filterIsInstance<PersonalRecommendationResult.Success>()
                .flatMap { it.result }
            val selectedBySource = mutableMapOf<Pair<Long, String>, PersonalRecommendation>()
            val selectedWorks = mutableMapOf<String, MutableList<Manga>>()
            candidates.sortedWith { a, b ->
                val aRetrying = a.manga.source in activeRetrySourceIds
                val bRetrying = b.manga.source in activeRetrySourceIds
                when {
                    // Keep visible copies usable until a targeted retry finishes.
                    aRetrying != bRetrying -> aRetrying.compareTo(bRetrying)
                    a.looser != b.looser -> a.looser.compareTo(b.looser)
                    isBetterRec(a, b) -> -1
                    isBetterRec(b, a) -> 1
                    else -> 0
                }
            }.forEach { rec ->
                val sourceKey = rec.manga.source to rec.manga.url
                val workKeys = CombinedPicksAccumulator.conservativeWorkKeys(rec.manga)
                val duplicates = workKeys.any { key ->
                    selectedWorks[key].orEmpty().any { versionSeparations.canMerge(rec.manga, it) }
                }
                if (!duplicates && sourceKey !in selectedBySource) {
                    selectedBySource[sourceKey] = rec
                    workKeys.forEach { selectedWorks.getOrPut(it, ::mutableListOf).add(rec.manga) }
                }
            }
            val emitted = mutableSetOf<Pair<Long, String>>()
            return eligibleRows.mapValues { (_, result) ->
                if (result is PersonalRecommendationResult.Success) {
                    PersonalRecommendationResult.Success(
                        result.result.filter { rec ->
                            val key = rec.manga.source to rec.manga.url
                            selectedBySource[key] === rec && emitted.add(key)
                        },
                    )
                } else {
                    result
                }
            }.toPersistentMap()
        }
    }

    companion object {
        private val PERSONAL_FINGERPRINT = Regex("[0-9a-f]{64}:[0-9a-f]{64}:[0-9a-f]{64}")

        private const val MAX_VISIBLE_SOURCE_ROWS = 20
        private const val MAX_SOURCE_ATTEMPTS = 40

        /** Resting sources tried after one load, one at a time. */
        private const val MAX_QUIET_CHECKS = 4

        /** KMK v0.8.25: how long the same loved title stays the one the exploration search asks about. */
        private const val EXPLORATION_ROTATION_MS = 10L * 60 * 1000
        private const val SOURCE_BATCH_SIZE = 5
        // KMK v0.8.2: replaced by ForYouResultBudgetPolicy.resolve(configuredValue, isBoosted) —
        // the visible-card budget per row is now user-configurable (SourcePreferences
        // .recommendationResultBudget()), with the boosted floor (formerly BOOSTED_RESULTS_PER_SOURCE
        // = 20) preserved as ForYouResultBudgetPolicy.BOOSTED_MINIMUM.
        private const val NORMAL_ENRICHMENT_LIMIT = 5
        private const val BOOSTED_ENRICHMENT_LIMIT = 10
        private const val RAW_CANDIDATE_MULTIPLIER = 3
        private const val MAX_SEARCH_TAGS = 5
        private const val MAX_REASON_TAGS = 4
        private const val CACHE_TTL_MS = 24 * 60 * 60 * 1000L // 24 hours
        // KMK --> v0.7.43: Not Interested mild-negative signal — much weaker than Dislike (-2.0)
        private const val NOT_INTERESTED_WEIGHT = -0.3
        private const val NOT_INTERESTED_LOOKUP_CAP = 150
        // KMK <--
        // KMK -->
        /** Maximum recommendations shown in the inline Top Picks row. */
        private const val TOP_PICKS_ROW_CAP = 20
        /** Maximum recommendations shown in the Top Picks drill-down screen. */
        private const val TOP_PICKS_DETAIL_CAP = 50
        // KMK --> v0.7.40: bounded timeout for additional-page discovery only
        private const val ADDITIONAL_PAGE_TIMEOUT_MS = 20_000L
        // KMK <--

        /** Deterministic tie-break: higher score > more genres > lower manga id. */
        private fun isBetterRec(a: PersonalRecommendation, b: PersonalRecommendation): Boolean {
            if (a.score != b.score) return a.score > b.score
            val aGenres = a.manga.genre?.size ?: 0
            val bGenres = b.manga.genre?.size ?: 0
            if (aGenres != bGenres) return aGenres > bGenres
            return a.manga.id < b.manga.id
        }
    }
}
// KMK <--
