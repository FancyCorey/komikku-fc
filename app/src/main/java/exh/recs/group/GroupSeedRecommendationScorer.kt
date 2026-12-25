package exh.recs.group

// KMK -->
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.resolveRecommendationTagGroup

/** Corroboration by linked editions is a bounded bonus in the similarity ranker. */
object GroupSeedRecommendationScorer {

    // The builder gives aliases the same edition count. Use that support once per aspect.
    internal fun weights(seed: GroupRecommendationSeed, aliasMap: Map<String, String>): Map<String, Double> =
        buildMap {
            for (tag in seed.seedTags) {
                val key = resolveRecommendationTagGroup(tag.name, aliasMap) ?: continue
                val contribution = tag.weight * if (tag.memberCount >= 2) 1.0 else 0.3
                put(key, maxOf(get(key) ?: 0.0, contribution))
            }
        }

    fun score(candidate: Manga, seed: GroupRecommendationSeed, aliasMap: Map<String, String>): Double {
        val weights = weights(seed, aliasMap)
        return candidate.genre.orEmpty()
            .mapNotNull { resolveRecommendationTagGroup(it, aliasMap) }
            .toSet()
            .sumOf { weights[it] ?: 0.0 }
    }
}
// KMK <--
