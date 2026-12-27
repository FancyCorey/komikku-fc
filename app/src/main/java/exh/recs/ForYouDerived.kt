package exh.recs

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import eu.kanade.tachiyomi.source.Source
import kotlinx.collections.immutable.PersistentMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext

// KMK v0.9.0 -->
/**
 * Everything For You derives from its results for display: the Focus tag lists, the rows after cross-source dedupe (with and
 * without Focus) and Top Picks under Focus. Building these walks every card and normalizes every tag, and results arrive one
 * source at a time, so it runs off the main thread once per update instead of in composition (tablet lag report 2026-12-01).
 */
internal class ForYouDerived(
    val state: BrowsePersonalRecommendationsScreenModel.State,
    val focus: RecommendationFocusPolicy.FocusCriteria,
    val focusOptions: List<String>,
    val focusShownNow: Set<String>,
    val originalDeduped: PersistentMap<Source, PersonalRecommendationResult>,
    val orderedSources: List<Source>,
    val focusedDeduped: PersistentMap<Source, PersonalRecommendationResult>,
    val focusedOrder: List<Source>,
    val focusedTopPicks: PersonalRecommendationResult?,
    private val originalMatchScores: Map<Long, Double>,
    private val focusedMatchScores: Map<Long, Double>,
) {
    private val visibleOriginalOrder = visibleOrder(originalDeduped, orderedSources)
    private val visibleFocusedOrder = if (focus.isActive) visibleOrder(focusedDeduped, focusedOrder) else visibleOriginalOrder

    fun visibleSourceOrder(useFocusedResults: Boolean): List<Source> =
        if (useFocusedResults) visibleFocusedOrder else visibleOriginalOrder

    fun sourceOrderSnapshot(useFocusedResults: Boolean): ForYouSourceOrderSnapshot {
        val visibleIds = visibleSourceOrder(useFocusedResults).map { it.id }
        val statuses = state.sourceStatuses
        return ForYouSourceOrderSnapshot(
            visibleIds = visibleIds.toSet(),
            baseOrder = state.sourceOrder.map { it.id },
            matchScores = if (useFocusedResults) focusedMatchScores else originalMatchScores,
            unhealthyIds = visibleIds.filterTo(mutableSetOf()) { id ->
                RecommendationSourceOrdering.hasUnhealthyStatus(statuses[id])
            },
            focus = focus,
        )
    }

    internal fun retainEligibleCards(
        previousExclusions: Set<MangaTasteKey>?,
        currentExclusions: Set<MangaTasteKey>?,
    ): ForYouDerived {
        val newlyExcluded = currentExclusions.orEmpty() - previousExclusions.orEmpty()
        if (newlyExcluded.isEmpty()) return this

        val original = originalDeduped.withoutExcluded(newlyExcluded)
        val focused = if (focusedDeduped === originalDeduped) {
            original
        } else {
            focusedDeduped.withoutExcluded(newlyExcluded)
        }
        return ForYouDerived(
            state = state.forYouDisplayState(newlyExcluded),
            focus = focus,
            focusOptions = focusOptions,
            focusShownNow = focusShownNow,
            originalDeduped = original,
            orderedSources = orderedSources,
            focusedDeduped = focused,
            focusedOrder = focusedOrder,
            focusedTopPicks = focusedTopPicks?.withoutExcluded(newlyExcluded),
            originalMatchScores = originalMatchScores,
            focusedMatchScores = focusedMatchScores,
        )
    }

    private fun visibleOrder(rows: Map<Source, PersonalRecommendationResult>, order: List<Source>): List<Source> {
        return RecommendationSourceOrdering.prioritizeHealthySources(
            orderedSources = order.filter { source ->
                val effective = rows[source] ?: return@filter false
                val original = originalDeduped[source]
                effective !is PersonalRecommendationResult.Success || !effective.isEmpty ||
                    (original is PersonalRecommendationResult.Success && !original.isEmpty)
            },
            statuses = state.sourceStatuses,
        )
    }

    companion object {
        fun build(
            state: BrowsePersonalRecommendationsScreenModel.State,
            focus: RecommendationFocusPolicy.FocusCriteria,
        ): ForYouDerived {
            val aliases = state.focusAliasMap
            val shownNow = state.items.values.asSequence()
                .filterIsInstance<PersonalRecommendationResult.Success>()
                .flatMap { it.result.asSequence() }
                .flatMap { it.manga.genre.orEmpty().asSequence() }
                .map { canonicalFocusGroup(it, aliases) }
                .toSet()
            val options = (shownNow.asSequence() + state.focusKnownGroups.asSequence().map { canonicalFocusGroup(it, aliases) })
                .filter { it.isNotBlank() }
                .toSortedSet()
                .toList()
            val original = state.dedupedItems()
            val needsScores = (!state.isLoading && state.progress == state.total) ||
                (state.automaticSourceOrder && state.activeRetrySourceIds.isNotEmpty())
            val originalScores = if (needsScores) SourceAutoArrange.matchScores(original) else emptyMap()
            val originalOrder = state.forYouSourceDisplayOrder(original, matchScores = originalScores)
            val focused = if (focus.isActive) state.dedupedItems(focus) else original
            val focusedScores = if (focus.isActive && needsScores) SourceAutoArrange.matchScores(focused) else originalScores
            return ForYouDerived(
                state = state,
                focus = focus,
                focusOptions = options,
                focusShownNow = shownNow,
                originalDeduped = original,
                orderedSources = originalOrder,
                focusedDeduped = focused,
                focusedOrder = if (focus.isActive) state.forYouSourceDisplayOrder(focused, matchScores = focusedScores) else originalOrder,
                focusedTopPicks = if (focus.isActive) state.focusedTopPicks(focus) else state.combinedResult,
                originalMatchScores = originalScores,
                focusedMatchScores = focusedScores,
            )
        }
    }
}

internal fun BrowsePersonalRecommendationsScreenModel.State.forYouSourceDisplayOrder(
    rows: Map<Source, PersonalRecommendationResult>,
    settled: Boolean = !isLoading && progress == total,
    matchScores: Map<Long, Double> = SourceAutoArrange.matchScores(rows),
): List<Source> {
    val retrying = !settled && activeRetrySourceIds.isNotEmpty()
    val loadingNewRows = automaticSourceOrder && !settled && !retrying
    val order = if (loadingNewRows) inFlightSourceOrder ?: configuredSourceOrder else configuredSourceOrder
    val configuredOrder = RecommendationSourceOrdering.applyAll(sourceOrder, order)
    return if (automaticSourceOrder && !loadingNewRows) {
        // A targeted retry keeps the healthy rows ranked by their existing evidence until it settles.
        val rankingScores = if (retrying) matchScores.filterKeys { it !in activeRetrySourceIds } else matchScores
        SourceAutoArrange.arrangeVisibleRows(
            configuredOrder,
            rankingScores,
            pinnedSourceIds,
            sourceOrderQuality,
            sourceOrderPreferenceBonuses,
        )
    } else {
        configuredOrder
    }
}

/** Retain one display across navigation, guarded by the original input and current exclusions. */
internal class ForYouDisplayCache {
    private var input: BrowsePersonalRecommendationsScreenModel.State? = null
    private var hidden: Set<MangaTasteKey>? = null
    private var rows: ForYouDerived? = null

    fun read(state: BrowsePersonalRecommendationsScreenModel.State, focus: RecommendationFocusPolicy.FocusCriteria, exclusions: Set<MangaTasteKey>?) =
        rows?.takeIf { input === state && hidden === exclusions && exclusions != null && it.focus == focus }

    fun save(state: BrowsePersonalRecommendationsScreenModel.State, exclusions: Set<MangaTasteKey>?, value: ForYouDerived) {
        input = state
        hidden = exclusions
        rows = value
    }
}

/**
 * The feed as the page draws it. Sources can answer several times a second, and drawing every answer froze the page while it
 * loaded, so once there are rows to look at, answers are drawn together every [intervalMillis]. Anything else is drawn at once.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<BrowsePersonalRecommendationsScreenModel.State>.drawnTogetherWhileLoading(
    intervalMillis: Long = 500,
    now: () -> Long = SystemClock::elapsedRealtime,
): Flow<BrowsePersonalRecommendationsScreenModel.State> = flow {
    var drawn: BrowsePersonalRecommendationsScreenModel.State? = null
    var drawnAt = 0L
    emitAll(
        transformLatest { next ->
            if (drawn?.let(next::onlyAddsAnswersTo) == true) delay(drawnAt + intervalMillis - now())
            drawn = next
            drawnAt = now()
            emit(next)
        },
    )
}

private fun BrowsePersonalRecommendationsScreenModel.State.onlyAddsAnswersTo(
    drawn: BrowsePersonalRecommendationsScreenModel.State,
): Boolean = progress < total && total == drawn.total &&
    drawn.items.values.any { it is PersonalRecommendationResult.Success && !it.isEmpty } &&
    drawn == copy(
        items = drawn.items,
        combinedResult = drawn.combinedResult,
        combinedDetailResult = drawn.combinedDetailResult,
        sourceStatuses = drawn.sourceStatuses,
        searchContexts = drawn.searchContexts,
    )

@Composable
internal fun rememberForYouDerived(
    state: BrowsePersonalRecommendationsScreenModel.State,
    focus: RecommendationFocusPolicy.FocusCriteria,
    exclusions: Set<MangaTasteKey>? = null,
    cache: ForYouDisplayCache? = null,
    raw: BrowsePersonalRecommendationsScreenModel.State = state,
): State<ForYouDerived?> {
    // Publish the rows and their exclusion set together. Link writes can change the set
    // repeatedly within one generation, so keep the existing feed during derivation.
    val retained = cache?.read(raw, focus, exclusions)
    val snapshot = produceState<Pair<Set<MangaTasteKey>?, ForYouDerived>?>(
        retained?.let { exclusions to it },
        IdentityKey(state),
        focus,
        IdentityKey(exclusions),
    ) {
        val next = if (retained?.state === state) {
            retained
        } else {
            withContext(Dispatchers.Default) { ForYouDerived.build(state, focus) }
        }
        cache?.save(raw, exclusions, next)
        value = exclusions to next
    }
    val published = snapshot.value
    val display = androidx.compose.runtime.remember(published, IdentityKey(exclusions)) {
        published?.let { (previousExclusions, derived) ->
            derived.retainEligibleCards(previousExclusions, exclusions)
        }
    }
    return androidx.compose.runtime.rememberUpdatedState(display)
}
/** Equal only to itself, so a Compose key never compares large values structurally. */
internal class IdentityKey(private val value: Any?) {
    override fun equals(other: Any?): Boolean = other is IdentityKey && other.value === value
    override fun hashCode(): Int = System.identityHashCode(value)
}
// KMK <--
