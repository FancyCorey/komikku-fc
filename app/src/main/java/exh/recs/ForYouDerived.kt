package exh.recs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import eu.kanade.tachiyomi.source.Source
import kotlinx.collections.immutable.PersistentMap
import kotlinx.coroutines.Dispatchers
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
) {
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
            val originalOrder = state.forYouSourceDisplayOrder(original)
            val focused = if (focus.isActive) state.dedupedItems(focus) else original
            return ForYouDerived(
                state = state,
                focus = focus,
                focusOptions = options,
                focusShownNow = shownNow,
                originalDeduped = original,
                orderedSources = originalOrder,
                focusedDeduped = focused,
                focusedOrder = if (focus.isActive) state.forYouSourceDisplayOrder(focused) else originalOrder,
                focusedTopPicks = if (focus.isActive) state.focusedTopPicks(focus) else state.combinedResult,
            )
        }
    }
}

internal fun BrowsePersonalRecommendationsScreenModel.State.forYouSourceDisplayOrder(
    rows: Map<Source, PersonalRecommendationResult>,
    settled: Boolean = !isLoading && progress == total,
): List<Source> {
    val retrying = !settled && activeRetrySourceIds.isNotEmpty()
    val loadingNewRows = automaticSourceOrder && !settled && !retrying
    val order = if (loadingNewRows) inFlightSourceOrder ?: configuredSourceOrder else configuredSourceOrder
    val configuredOrder = RecommendationSourceOrdering.applyAll(sourceOrder, order)
    return if (automaticSourceOrder && !loadingNewRows) {
        // A targeted retry keeps the healthy rows ranked by their existing evidence until it settles.
        val rankingRows = if (retrying) rows.filterKeys { it.id !in activeRetrySourceIds } else rows
        SourceAutoArrange.arrangeVisibleRows(
            configuredOrder,
            rankingRows,
            pinnedSourceIds,
            sourceOrderQuality,
            sourceOrderPreferenceBonuses,
        )
    } else {
        configuredOrder
    }
}

/**
 * The derived display for [state] and [focus], rebuilt on a background thread whenever either changes. A newer update
 * cancels a build still running. The first composition builds once synchronously so a returning tab never shows empty rows.
 */
@Composable
internal fun rememberForYouDerived(
    state: BrowsePersonalRecommendationsScreenModel.State,
    focus: RecommendationFocusPolicy.FocusCriteria,
): State<ForYouDerived> {
    val initial = remember { ForYouDerived.build(state, focus) }
    // Keyed by identity: comparing two states structurally walks every card on the main thread.
    return produceState(initial, IdentityKey(state), focus) {
        if (value.state !== state || value.focus != focus) {
            value = withContext(Dispatchers.Default) { ForYouDerived.build(state, focus) }
        }
    }
}
/** Equal only to itself, so a Compose key never compares large values structurally. */
internal class IdentityKey(private val value: Any?) {
    override fun equals(other: Any?): Boolean = other is IdentityKey && other.value === value
    override fun hashCode(): Int = System.identityHashCode(value)
}
// KMK <--
