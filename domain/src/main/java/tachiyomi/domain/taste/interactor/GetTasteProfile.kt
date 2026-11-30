package tachiyomi.domain.taste.interactor

import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.model.LovedTitle
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.SourceReactions
import tachiyomi.domain.taste.model.TagPreference
import tachiyomi.domain.taste.model.TasteProfile
import tachiyomi.domain.taste.model.normalizeTag
import tachiyomi.domain.taste.repository.TasteRepository

// KMK -->
class GetTasteProfile(
    private val tasteRepository: TasteRepository,
    private val mangaRepository: MangaRepository,
    // KMK v0.8.25: injectable so rating age can be tested
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    /**
     * Builds a [TasteProfile] from:
     * - all manga taste ratings + their stored genres;
     * - all explicit tag preferences;
     * - all tag aliases (for group-key resolution).
     *
     * Learned tag weights come from [TasteWeighting] (v0.8.25): rarity-scaled, aged, smoothly saturating toward
     * -10..+10 instead of a hard clip, and a single Dislike on a tag counts for half.
     */
    suspend fun await(): TasteProfile {
        val tastes = tasteRepository.getAllMangaTastes()
        val tagTastes = tasteRepository.getAllTagTastes()
        val aliases = tasteRepository.getAllTagAliases()

        // normalizedAlias -> groupKey fast lookup
        val aliasToGroup: Map<String, String> = aliases.associate { it.normalizedAlias to it.groupKey }

        fun String.toGroupKey(): String {
            val normalized = normalizeTag()
            return aliasToGroup[normalized] ?: normalized
        }

        // Collect the rated titles with their tag groups; the arithmetic lives in TasteWeighting
        val ratedTitles = mutableListOf<TasteWeighting.RatedTitle>()
        val sourcePositive = mutableMapOf<Long, Int>()
        val sourceNegative = mutableMapOf<Long, Int>()
        // KMK v0.8.25: reaction points per source for the source match, Not interested included
        val reactionPositive = mutableMapOf<Long, Int>()
        val reactionNegative = mutableMapOf<Long, Int>()
        // KMK v0.9.0
        val lovedTitles = mutableListOf<LovedTitle>()

        // KMK v0.8.24: one batched read instead of one query per rated manga
        val genresById = mangaRepository.genresByMangaId(tastes.map { it.mangaId })
        for (taste in tastes) {
            when (taste.rating) {
                MangaRating.LOVE.value -> reactionPositive.merge(taste.source, 2, Int::plus)
                MangaRating.LIKE.value -> reactionPositive.merge(taste.source, 1, Int::plus)
                MangaRating.DISLIKE.value -> reactionNegative.merge(taste.source, 2, Int::plus)
                MangaRating.NOT_INTERESTED.value -> reactionNegative.merge(taste.source, 1, Int::plus)
            }
            val weight = when (taste.rating) {
                MangaRating.LOVE.value -> 2.0
                MangaRating.LIKE.value -> 1.0
                MangaRating.DISLIKE.value -> -2.0
                else -> continue
            }

            if (weight > 0) {
                sourcePositive[taste.source] = (sourcePositive[taste.source] ?: 0) + 1
            } else {
                sourceNegative[taste.source] = (sourceNegative[taste.source] ?: 0) + 1
            }

            // Fetch manga genres; skip if manga row was purged
            val genres = genresById[taste.mangaId] ?: continue

            val groups = genres.map { it.toGroupKey() }.toSet()
            ratedTitles += TasteWeighting.RatedTitle(
                ratingWeight = weight,
                ratedAtMillis = taste.updatedAt,
                groups = groups,
            )
            if (taste.rating == MangaRating.LOVE.value && groups.size >= LOVED_TITLE_MIN_TAGS) {
                lovedTitles += LovedTitle(taste.title.trim(), groups)
            }
        }

        val learnedTagWeights = TasteWeighting.learnedWeights(ratedTitles, nowMillis())

        // Explicit tag preferences (from tag_taste table)
        val explicitTagPreferences: Map<String, Int> = tagTastes.associate { tt ->
            tt.normalizedTag.toGroupKey() to tt.preference
        }

        // Source affinity: weak signal (+0.1 per net positive rating)
        val allSourceIds = (sourcePositive.keys + sourceNegative.keys)
        val sourceAffinity: Map<Long, Double> = allSourceIds.associateWith { sid ->
            ((sourcePositive[sid] ?: 0) - (sourceNegative[sid] ?: 0)).toDouble() * 0.1
        }

        // Blocked groups: explicit tag preference == BLOCK (-2)
        val blockedGroups: Set<String> = tagTastes
            .filter { it.preference == TagPreference.BLOCK.value }
            .map { it.normalizedTag.toGroupKey() }
            .toSet()

        return TasteProfile(
            learnedTagWeights = learnedTagWeights,
            explicitTagPreferences = explicitTagPreferences,
            sourceAffinity = sourceAffinity,
            blockedGroups = blockedGroups,
            sourceReactions = (reactionPositive.keys + reactionNegative.keys).associateWith { sid ->
                SourceReactions(reactionPositive[sid] ?: 0, reactionNegative[sid] ?: 0)
            },
            lovedTitles = lovedTitles,
        )
    }

    companion object {
        /** KMK v0.9.0: a loved title needs this many tags before closeness to it means anything. */
        const val LOVED_TITLE_MIN_TAGS = 3
    }
}
// KMK <--
