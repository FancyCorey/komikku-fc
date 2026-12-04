package exh.recs

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.sourceprefs.RecommendationSourcePreferenceStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import tachiyomi.domain.source.model.Pin
import tachiyomi.domain.source.model.Source
import tachiyomi.domain.taste.interactor.GetTasteProfile
import tachiyomi.domain.taste.model.SourceReactions
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->

/**
 * The installed sources For You rates best, for the Sources tab. A source qualifies only once For You has rated it a
 * Great or Good fit, using the same labels as Recommendation settings, and only while it isn't disliked.
 */
class SuggestedSources(
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val getTasteProfile: GetTasteProfile = Injekt.get(),
) {
    /** Qualifying source ids, best first, with the label each row shows. */
    fun ranked(): Flow<List<Pair<Long, SourceFitLabel>>> = combine(
        sourcePreferences.recommendationSourceFitStats().changes(),
        sourcePreferences.dislikedRecommendationSourceKeys().changes(),
        sourcePreferences.dislikedSourceQualityKeys().changes(),
        reactions(),
    ) { stats, disliked, qualityDisliked, reactions ->
        val excluded = RecommendationSourcePreferenceStore.installedSourceIds(RecommendationSourcePreferenceStore.parse(disliked)) +
            RecommendationSourcePreferenceStore.installedSourceIds(RecommendationSourcePreferenceStore.parse(qualityDisliked))
        rank(SourceFitStatsStore.parse(stats), reactions, excluded)
    }.distinctUntilChanged()

    // Reactions come from the whole taste profile, so they are read once; until then the labels use For You runs alone.
    private fun reactions(): Flow<Map<Long, SourceReactions>> = flow {
        emit(emptyMap())
        if (sourcePreferences.recommendationSourceFitStats().get().isNotBlank()) {
            emit(runCatching { getTasteProfile.await().sourceReactions }.getOrDefault(emptyMap()))
        }
    }

    companion object {
        const val MAX = 5

        fun rank(
            stats: Map<Long, SourceFitStats>,
            reactions: Map<Long, SourceReactions>,
            excluded: Set<Long>,
        ): List<Pair<Long, SourceFitLabel>> = stats.values
            .asSequence()
            .filter { it.sourceId !in excluded }
            .map { it.copy(reactions = reactions[it.sourceId]) }
            .map { it to it.fitLabel }
            .filter { (_, label) -> label == SourceFitLabel.GreatFit || label == SourceFitLabel.GoodFit }
            .sortedWith(
                compareByDescending<Pair<SourceFitStats, SourceFitLabel>> { it.second.fitScore }
                    .thenByDescending { (s) -> s.shownCount.toDouble() / maxOf(1, s.runCount) }
                    .thenByDescending { (s) -> s.topPicksContributionCount }
                    .thenBy { (s) -> s.sourceId },
            )
            .map { (s, label) -> s.sourceId to label }
            .toList()

        /**
         * Up to [MAX] rows from [sources], best first. Sources already shown as last used or pinned are skipped, and
         * only a source's plain language-group entry is used.
         */
        fun pick(sources: List<Source>, ranked: List<Pair<Long, SourceFitLabel>>): List<Pair<Source, SourceFitLabel>> {
            val shownAbove = sources.filter { it.isUsedLast || Pin.Actual in it.pin }.mapTo(mutableSetOf()) { it.id }
            val plain = sources.filter { !it.isUsedLast && it.category == null }.associateBy { it.id }
            return ranked.asSequence()
                .filter { (id) -> id !in shownAbove }
                .mapNotNull { (id, label) -> plain[id]?.let { it to label } }
                .take(MAX)
                .toList()
        }
    }
}

// KMK <--
