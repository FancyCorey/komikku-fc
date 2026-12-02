package exh.recs

import tachiyomi.domain.taste.interactor.resolveRecommendationTagGroup
import tachiyomi.domain.taste.model.TagPreference
import tachiyomi.domain.taste.model.TasteProfile

// KMK v0.9.0 -->
data class ForYouScoreSnapshot(
    val score: Double,
    val matchedGroups: List<String>,
    val canonicalTagCount: Int,
    val tagCountFactor: Double,
    val closeToLoved: String?,
    val loweredBy: List<String>,
    val blocked: Boolean,
)

data class ForYouSourcePlacement(
    val score: ForYouScoreSnapshot,
    val scorePosition: Int,
    val exposurePosition: Int,
    val rowPosition: Int,
)

/** Captures the score that placed the selected card. */
internal object ForYouWhyThis {
    /** Build from the exact scoring result and alias map used to place the card. */
    fun snapshot(
        scored: PersonalRecommendationScorer.ScoredCandidate,
        aliasMap: Map<String, String>,
        profile: TasteProfile,
    ): ForYouScoreSnapshot {
        val canonicalTagCount = scored.manga.genre.orEmpty()
            .mapNotNull { resolveRecommendationTagGroup(it, aliasMap) }
            .toSet()
            .size
        fun explicitContribution(group: String): Double = when (profile.explicitTagPreferences[group]) {
            TagPreference.PREFER.value -> 3.0
            TagPreference.DISLIKE.value -> -2.0
            else -> 0.0
        }
        val loweredBy = scored.loweredBy.filter { group ->
            val learned = profile.learnedTagWeights[group] ?: 0.0
            val recent = profile.recentTagWeights[group] ?: 0.0
            val recentIncrement = if (recent > 0.0 && profile.explicitTagPreferences[group] != TagPreference.DISLIKE.value) {
                PersonalRecommendationScorer.recentContribution(learned, recent)
            } else {
                0.0
            }
            explicitContribution(group) + learned + recentIncrement < 0.0
        }
        return ForYouScoreSnapshot(
            score = scored.score,
            matchedGroups = scored.matchedGroups,
            canonicalTagCount = canonicalTagCount,
            tagCountFactor = scored.tagCountFactor,
            closeToLoved = scored.closeToLoved,
            loweredBy = loweredBy,
            blocked = scored.blocked,
        )
    }
}
// KMK <--
