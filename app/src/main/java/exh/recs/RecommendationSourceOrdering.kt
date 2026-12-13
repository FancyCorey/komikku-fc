package exh.recs

// KMK -->
import eu.kanade.tachiyomi.source.Source

/**
 * Manages manual priority ordering of recommendation sources.
 *
 * Stored order is a comma-separated list of source ids. Sources not in the stored order
 * are appended in their default visible order. Disabled sources are always excluded from
 * the enabled result, but remain in the stored list so their position is preserved on re-enable.
 */
internal object RecommendationSourceOrdering {

    const val BOOSTED_SOURCE_COUNT = 3

    fun parse(value: String): List<Long> =
        if (value.isBlank()) {
            emptyList()
        } else {
            value.split(",").mapNotNull { it.trim().toLongOrNull() }.distinct()
        }

    fun serialize(ids: List<Long>): String = ids.joinToString(",")

    /**
     * Returns all visible sources in stored priority order, with sources not yet in the order
     * appended at the end. Disabled source ids are excluded.
     */
    fun apply(
        visibleSources: List<Source>,
        storedOrder: List<Long>,
        disabledSourceIds: Set<Long>,
    ): List<Source> {
        val visibleById = visibleSources.associateBy { it.id }
        val enabledSources = visibleSources.filter { it.id !in disabledSourceIds }
        if (storedOrder.isEmpty()) return enabledSources
        val storedEnabled = storedOrder.mapNotNull { id ->
            visibleById[id]?.takeIf { it.id !in disabledSourceIds }
        }
        val alreadyOrdered = storedEnabled.map { it.id }.toSet()
        val appended = enabledSources.filter { it.id !in alreadyOrdered }
        return storedEnabled + appended
    }

    /**
     * Returns all visible sources in stored priority order (including disabled) for display in
     * the priority settings screen.
     */
    fun applyAll(
        visibleSources: List<Source>,
        storedOrder: List<Long>,
    ): List<Source> {
        if (storedOrder.isEmpty()) return visibleSources
        val visibleById = visibleSources.associateBy { it.id }
        val ordered = storedOrder.mapNotNull { visibleById[it] }
        val alreadyOrdered = ordered.map { it.id }.toSet()
        val appended = visibleSources.filter { it.id !in alreadyOrdered }
        return ordered + appended
    }

    /** Refill eligible positions only. Stable sorting preserves the reader's order within ties. */
    fun suggest(
        orderedIds: List<Long>,
        eligibleIds: Set<Long>,
        measuredScores: Map<Long, Double>,
        history: Map<Long, SourceFitStats>,
    ): List<Long> {
        val sorted = orderedIds.filter { it in eligibleIds }.sortedWith(
            compareByDescending<Long> { measuredScores[it] ?: 0.0 }
                .thenByDescending { id ->
                    if ((measuredScores[id] ?: 0.0) > 0.0) 0 else history[id]?.fitLabel?.fitScore ?: -1
                },
        ).iterator()
        return orderedIds.map { if (it in eligibleIds) sorted.next() else it }
    }

    /**
     * Keep unavailable sources editable while showing loaded sources in the order used by the feed.
     * Pinned sources keep their configured slot. The feed can move a source with no matches below the others.
     */
    fun alignWithFeed(configured: List<Source>, displayedIds: List<Long>, pinnedIds: Set<Long> = emptySet()): List<Source> {
        val configuredById = configured.associateBy { it.id }
        val shown = displayedIds.distinct().filterNot { it in pinnedIds }.mapNotNull(configuredById::get)
        val shownIds = shown.mapTo(hashSetOf()) { it.id }
        val ordered = shown.iterator()
        return configured.map { if (it.id in shownIds) ordered.next() else it }
    }

    /** Returns the ids of the first [BOOSTED_SOURCE_COUNT] sources (the boosted set). */
    fun boostedSourceIds(orderedEnabledSources: List<Source>): Set<Long> =
        orderedEnabledSources.take(BOOSTED_SOURCE_COUNT).map { it.id }.toSet()

    /**
     * Keeps configured source priority within each group while moving error lanes after usable
     * content. Sources without a recorded status retain the healthy position for progressive
     * rendering and are not treated as failures.
     */
    fun prioritizeHealthySources(
        orderedSources: List<Source>,
        statuses: Map<Long, RecommendationSourceRunStatus>,
    ): List<Source> = orderedSources.sortedBy { source -> hasUnhealthyStatus(statuses[source.id]) }

    internal fun hasUnhealthyStatus(status: RecommendationSourceRunStatus?): Boolean =
        when (status?.status) {
            RecommendationSourceStatus.NoMatches,
            RecommendationSourceStatus.FilteredOut,
            RecommendationSourceStatus.Error,
            -> true
            else -> false
        }

    /**
     * Merges a reordered visible-language subset back into the full stored order, preserving
     * ids for hidden-language sources in their relative positions.
     *
     * The resulting order is: [visibleOrderedIds] followed by any ids from [existingStoredOrder]
     * that are not in [allVisibleSourceIds] (i.e. hidden-language sources, preserved as-is).
     * Duplicate ids are removed.
     */
    fun mergeVisibleOrder(
        existingStoredOrder: List<Long>,
        visibleOrderedIds: List<Long>,
        allVisibleSourceIds: Set<Long>,
    ): List<Long> {
        val hiddenIds = existingStoredOrder.filter { it !in allVisibleSourceIds }
        return (visibleOrderedIds + hiddenIds).distinct()
    }
}

/** Ranking inputs for the last settled page, without retaining any cards. */
internal data class ForYouSourceOrderSnapshot(
    val visibleIds: Set<Long>,
    val baseOrder: List<Long>,
    val matchScores: Map<Long, Double>,
    val unhealthyIds: Set<Long>,
    val focus: RecommendationFocusPolicy.FocusCriteria = RecommendationFocusPolicy.FocusCriteria.EMPTY,
) {
    fun settingsOrder(
        configured: List<Source>,
        storedOrder: List<Long>,
        pinned: Set<Long>,
        excluded: Set<Long>,
        quality: Map<Long, Double>,
        preferenceBonuses: Map<Long, Double>,
    ): List<Source> {
        val (shown, other) = configured.partition { it.id in visibleIds && it.id !in excluded }
        val feedBase = RecommendationSourceOrdering.applyAll(RecommendationSourceOrdering.applyAll(shown, baseOrder), storedOrder)
        return SourceAutoArrange.arrangeVisibleRows(feedBase, matchScores, pinned, quality, preferenceBonuses)
            .sortedBy { it.id in unhealthyIds } + other
    }
}
// KMK <--
