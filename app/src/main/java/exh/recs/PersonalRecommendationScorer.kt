package exh.recs

import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.resolveRecommendationTagGroup
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.model.LovedTitle
import tachiyomi.domain.taste.model.TagPreference
import tachiyomi.domain.taste.model.TasteProfile

// KMK -->
/**
 * Scores a candidate manga against a user's [TasteProfile].
 *
 * Hard filter:
 * - If any candidate tag resolves to a group in [TasteProfile.blockedGroups], the candidate is
 *   rejected before scoring (score = 0, blocked = true).
 *
 * Soft score (summed, all components are additive):
 * - Explicit tag preference: +3 per preferred tag group, -2 per disliked tag group.
 * - Learned tag weight: contribution from [TasteProfile.learnedTagWeights] per matched group.
 * - Recent reading (v0.8.24): positive contribution from [TasteProfile.recentTagWeights] per matched group. It is
 *   additive and never negative; a Block still rejects before any scoring and explicit tag Dislike groups never
 *   carry a recent weight (see GetRecentReadingTagWeights).
 * - Source affinity: [TasteProfile.sourceAffinity] value for the candidate's source (weak signal).
 *
 * - Tag count (v0.8.25): the three tag components are scaled by [tagCountFactor], so a title carrying many tags cannot
 *   outscore a focused one just by matching more of them. Titles with up to [TAG_COUNT_REFERENCE] tags are unchanged;
 *   source affinity is not scaled.
 * - Close to a loved title (v0.9.0): when a manga shares at least [CLOSE_TO_LOVED_MIN_SIMILARITY] of its tags with a title
 *   rated Love, its score is raised to at least neutral and gets up to [CLOSE_TO_LOVED_BOOST], unless one of its tags is
 *   avoided on purpose. Adding up tags alone can rank such a near-twin low when one of its tags carries Dislike evidence.
 *
 * The score is not normalized to [0,1]; the Browse Recommendations tab uses it only for
 * ordering within a single source row.
 */
internal object PersonalRecommendationScorer {

    /**
     * KMK v0.8.25: when a tag you rated well was also read lately, its older weight counts for this share of itself, so that
     * enough recent reading can outrank it. A little recent reading never lowers it: see [recentContribution].
     */
    const val RECENT_LEARNED_SHARE = 0.5

    /** KMK v0.8.25: recent-reading weight multiplier, so the latest reading outranks old ratings. */
    const val RECENT_BOOST = 3.0

    /**
     * What a tag's recent weight adds on top of its older [learnedWeight]. The tag as a whole counts for the larger of its older
     * weight and (its older weight times [RECENT_LEARNED_SHARE] plus the boosted recent weight), so reading more can only raise
     * it: a strong older weight of 10 with a recent weight of 0.5 stays 10, and with a recent weight of 4 becomes 17.
     */
    fun recentContribution(learnedWeight: Double, recentWeight: Double): Double {
        val boosted = recentWeight * RECENT_BOOST
        return if (learnedWeight > 0.0) maxOf(boosted - learnedWeight * (1.0 - RECENT_LEARNED_SHARE), 0.0) else boosted
    }

    /** A title with this many tags or fewer keeps its full tag score. */
    const val TAG_COUNT_REFERENCE = 5

    /** 1.0 up to [TAG_COUNT_REFERENCE] tags, then 1/sqrt(tags / reference): 10 tags -> 0.71, 20 tags -> 0.5. */
    fun tagCountFactor(tagCount: Int): Double =
        if (tagCount <= TAG_COUNT_REFERENCE) 1.0 else 1.0 / kotlin.math.sqrt(tagCount.toDouble() / TAG_COUNT_REFERENCE)

    data class ScoredCandidate(
        val manga: Manga,
        val score: Double,
        val blocked: Boolean,
        val matchedGroups: List<String>,
        val reasons: List<String>,
        val hasNegativeTasteEvidence: Boolean = false,
        // KMK v0.9.0: what pulled the score down, and the loved title it is close to, for "Why this?"
        val loweredBy: List<String> = emptyList(),
        val closeToLoved: String? = null,
        val tagCountFactor: Double = 1.0,
    )

    /** KMK v0.9.0: how similar (shared tags over all tags) a manga must be to a loved title to count as close to it. */
    const val CLOSE_TO_LOVED_MIN_SIMILARITY = 0.6

    /** KMK v0.9.0: the boost at full similarity; about what two strongly liked tags add. */
    const val CLOSE_TO_LOVED_BOOST = 8.0

    /**
     * KMK v0.9.0: the loved title with the highest Jaccard similarity to [own], with that share, when it reaches
     * [CLOSE_TO_LOVED_MIN_SIMILARITY]. Exclude the candidate itself before comparing overlap.
     */
    private fun closestLoved(own: Set<String>, candidate: Manga, profile: TasteProfile): Pair<LovedTitle, Double>? {
        if (own.size < 3 || profile.lovedTitles.isEmpty()) return null
        val ownTitle = candidate.title.trim()
        val ownKey = candidate.url.takeIf { candidate.source != -1L && it.isNotBlank() }
            ?.let { CrossSourceRecordKey(candidate.source, it) }
        val ownId = candidate.id.takeIf { it > 0L }
        return profile.lovedTitles.asSequence()
            .filterNot { loved ->
                val comparableKey = ownKey != null && loved.recordKey != null
                val comparableId = ownId != null && loved.mangaId != null
                when {
                    comparableKey && ownKey == loved.recordKey -> true
                    comparableId && ownId == loved.mangaId -> true
                    comparableKey || comparableId -> false
                    else -> ownTitle.isNotEmpty() && loved.title.trim().equals(ownTitle, ignoreCase = true)
                }
            }
            .map { loved ->
                val shared = loved.groups.count { it in own }
                loved to shared.toDouble() / (loved.groups.size + own.size - shared)
            }
            .filter { it.second >= CLOSE_TO_LOVED_MIN_SIMILARITY }
            .maxByOrNull { it.second }
    }

    fun score(candidate: Manga, profile: TasteProfile, aliasMap: Map<String, String>): ScoredCandidate {
        val candidateGroups = candidate.genre.orEmpty()
            .mapNotNull { resolveRecommendationTagGroup(it, aliasMap) }
            .toSet()

        // Hard block: if any group is blocked, reject immediately
        val blockedGroup = candidateGroups.firstOrNull { it in profile.blockedGroups }
        if (blockedGroup != null) {
            return ScoredCandidate(
                manga = candidate,
                score = 0.0,
                blocked = true,
                matchedGroups = listOf(blockedGroup),
                reasons = listOf("Blocked: $blockedGroup"),
            )
        }

        // Explicit tag preferences (+3 prefer, -2 dislike)
        var explicitScore = 0.0
        val explicitMatches = mutableListOf<String>()
        for (group in candidateGroups) {
            when (profile.explicitTagPreferences[group]) {
                TagPreference.PREFER.value -> {
                    explicitScore += 3.0
                    explicitMatches.add(group)
                }
                TagPreference.DISLIKE.value -> {
                    explicitScore -= 2.0
                }
            }
        }

        // Learned tag weights (from manga ratings)
        var learnedScore = 0.0
        val learnedMatches = mutableListOf<String>()
        for (group in candidateGroups) {
            val weight = profile.learnedTagWeights[group] ?: 0.0
            if (weight != 0.0) {
                learnedScore += weight
                if (weight > 0.0) learnedMatches.add(group)
            }
        }

        // KMK --> v0.8.24: recent-reading weights (positive only; each tag group counted once per candidate)
        var recentScore = 0.0
        val recentMatches = mutableListOf<String>()
        for (group in candidateGroups) {
            if (profile.explicitTagPreferences[group] == TagPreference.DISLIKE.value) continue
            val weight = profile.recentTagWeights[group] ?: 0.0
            if (weight > 0.0) {
                val increment = recentContribution(profile.learnedTagWeights[group] ?: 0.0, weight)
                if (increment > 0.0) {
                    recentScore += increment
                    recentMatches.add(group)
                }
            }
        }
        // KMK <--

        // Source affinity (weak)
        val sourceAffinityScore = profile.sourceAffinity[candidate.source] ?: 0.0

        val factor = tagCountFactor(candidateGroups.size)
        var totalScore = (explicitScore + learnedScore + recentScore) * factor + sourceAffinityScore

        // KMK v0.9.0: a manga very close to one you loved is never ranked below neutral, unless you avoid one of its tags
        val explicitlyAvoided = candidateGroups.any { profile.explicitTagPreferences[it] == TagPreference.DISLIKE.value }
        val close = if (explicitlyAvoided) null else closestLoved(candidateGroups, candidate, profile)
        if (close != null) {
            totalScore = totalScore.coerceAtLeast(0.0) + CLOSE_TO_LOVED_BOOST * close.second
        }
        val loweredBy = candidateGroups.filter {
            profile.explicitTagPreferences[it] == TagPreference.DISLIKE.value || (profile.learnedTagWeights[it] ?: 0.0) < 0.0
        }

        // Build human-readable reason strings
        val reasons = buildList {
            if (explicitMatches.isNotEmpty()) add("Preferred tags: ${explicitMatches.joinToString()}")
            if (learnedMatches.isNotEmpty()) add("Liked tags: ${learnedMatches.joinToString()}")
            if (recentMatches.isNotEmpty()) add("Recently read tags: ${recentMatches.joinToString()}")
            if (close != null) add("Close to a title you loved: ${close.first.title}")
        }
        val closeShared = close?.first?.groups?.filter { it in candidateGroups }.orEmpty()

        return ScoredCandidate(
            manga = candidate,
            score = totalScore,
            blocked = false,
            matchedGroups = (explicitMatches + learnedMatches + recentMatches + closeShared).distinct(),
            reasons = reasons,
            hasNegativeTasteEvidence = candidateGroups.any {
                profile.explicitTagPreferences[it] == TagPreference.DISLIKE.value ||
                    (profile.learnedTagWeights[it] ?: 0.0) < 0.0
            },
            loweredBy = loweredBy,
            closeToLoved = close?.first?.title,
            tagCountFactor = factor,
        )
    }

    /**
     * Filters blocked candidates and returns the rest sorted by score descending.
     * [limit] caps the result list.
     *
     * [requirePositiveTasteEvidence] requires a positive net score and at least one matched group.
     * [allowNeutralCandidates] also admits nonnegative scores without negative taste evidence in the
     * bounded Latest lane. Hard Blocks apply to every lane.
     */
    fun rankCandidates(
        candidates: List<Manga>,
        profile: TasteProfile,
        aliasMap: Map<String, String>,
        limit: Int = 10,
        requirePositiveTasteEvidence: Boolean = true,
        allowNeutralCandidates: Boolean = false,
        focus: RecommendationFocusPolicy.Discovery? = null,
    ): List<ScoredCandidate> {
        return candidates
            .mapNotNull { if (focus == null) score(it, profile, aliasMap) else focus.score(it, profile, aliasMap) }
            .filter { !it.blocked }
            .filter {
                !requirePositiveTasteEvidence ||
                    (it.score > 0.0 && it.matchedGroups.isNotEmpty()) ||
                    (allowNeutralCandidates && it.score >= 0.0 && !it.hasNegativeTasteEvidence)
            }
            .sortedByDescending { it.score }
            .take(limit)
    }
}
// KMK <--
