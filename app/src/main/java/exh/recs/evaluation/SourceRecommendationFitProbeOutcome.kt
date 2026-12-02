package exh.recs.evaluation

// KMK -->
data class SourceRecommendationFitProbeOutcome(
    val queryCount: Int = 0,
    val querySuccessCount: Int = 0,
    val rawResultCount: Int = 0,
    val visibleCandidateCount: Int = 0,
    val filteredOutCount: Int = 0,
    val blockedTagCandidateCount: Int = 0,
    val matchedGroupCount: Int = 0,
    val topPicksContribution: Int = 0,
    val noMatchesCount: Int = 0,
    val errorCount: Int = 0,
    val avgCandidateScore: Double = 0.0,
    val reasons: List<String> = emptyList(),
    // KMK --> v0.7.13: enrichment diagnostics
    /** How many raw candidates had getMangaDetails called to fill in missing genre metadata. */
    val enrichedCandidateCount: Int = 0,
    /** How many candidates still had no genre after enrichment — limits probe scoring accuracy. */
    val weakMetadataCandidateCount: Int = 0,
    val newMatchCount: Int? = null,
    val knownCandidateCount: Int? = null,
    val metadataCandidateCount: Int? = null,
    // KMK <--
) {

    private companion object {
        const val MIN_RESULTS_TO_JUDGE_TAGS = 3
        const val NO_TAGS_SHARE_TENTHS = 6
    }

    /** Convert to the scorer's Outcome model. */
    fun toScorerOutcome(): SourceRecommendationFitScorer.Outcome = SourceRecommendationFitScorer.Outcome(
        visibleCandidateCount = visibleCandidateCount,
        filteredOutCount = filteredOutCount,
        blockedTagCandidateCount = blockedTagCandidateCount,
        matchedGroupCount = matchedGroupCount,
        topPicksContribution = topPicksContribution,
        noMatchesCount = noMatchesCount,
        errorCount = errorCount,
        avgCandidateScore = avgCandidateScore,
        newMatchCount = newMatchCount,
        metadataCandidateCount = metadataCandidateCount,
        queryCount = queryCount,
        querySuccessCount = querySuccessCount,
    )

    /**
     * KMK v0.8.25: most of what the search returned still had no genre after enrichment, so the probe could not tell
     * whether the source matches the user's taste. That is a statement about the source's metadata, not about taste.
     */
    val resultsCarryNoTags: Boolean
        get() = rawResultCount >= MIN_RESULTS_TO_JUDGE_TAGS &&
            weakMetadataCandidateCount * 10 >= rawResultCount * NO_TAGS_SHARE_TENTHS

    internal fun readerReason(label: RecommendationQualityLabel): String? = when (label) {
        RecommendationQualityLabel.ERROR -> {
            if (reasons.isNotEmpty()) reasons.take(2).joinToString("; ").take(200) else null
        }
        RecommendationQualityLabel.NO_MATCHES -> "Search returned no results for taste profile tags"
        RecommendationQualityLabel.NO_TAGS ->
            "Search works, but $weakMetadataCandidateCount of $rawResultCount results carry no genres, " +
                "so taste cannot be judged"

        RecommendationQualityLabel.WEAK -> {
            if (knownCandidateCount == rawResultCount) {
                null
            } else {
                buildString {
                    if (weakMetadataCandidateCount > 0) {
                        append("$weakMetadataCandidateCount result(s) had no genre even after enrichment")
                    }
                    if (blockedTagCandidateCount > 0) {
                        if (isNotEmpty()) append("; ")
                        append("$blockedTagCandidateCount blocked by tag filter")
                    }
                    if (isEmpty() && (newMatchCount ?: 0) == 0) append("Results did not match taste profile tags")
                }.take(200).takeIf { it.isNotEmpty() }
            }
        }
        else -> null
    }

    /**
     * Derive a human-readable label for display in Source Evaluation results.
     *
     * Labels (from best to worst):
     * - Great: score >= 0.80
     * - Good: score >= 0.55
     * - Mixed: score >= 0.30
     * - Weak: score > 0 but < 0.30
     * - No matches: no raw results at all
     * - Error: only errors, no successes
     * - Too little evidence: not enough probes ran
     */
    fun label(): RecommendationQualityLabel {
        if (queryCount == 0) return RecommendationQualityLabel.TOO_LITTLE_EVIDENCE
        if (errorCount > 0 && querySuccessCount == 0) return RecommendationQualityLabel.ERROR
        if (rawResultCount == 0) {
            return if (noMatchesCount > 0) {
                RecommendationQualityLabel.NO_MATCHES
            } else {
                RecommendationQualityLabel.TOO_LITTLE_EVIDENCE
            }
        }
        val score = SourceRecommendationFitScorer.score(toScorerOutcome())
        if (resultsCarryNoTags && score < 0.55) return RecommendationQualityLabel.NO_TAGS
        if (metadataCandidateCount == 0 || (metadataCandidateCount != null && newMatchCount == null)) {
            return RecommendationQualityLabel.TOO_LITTLE_EVIDENCE
        }
        return when {
            score >= 0.80 -> RecommendationQualityLabel.GREAT
            score >= 0.55 -> RecommendationQualityLabel.GOOD
            score >= 0.30 -> RecommendationQualityLabel.MIXED
            else -> RecommendationQualityLabel.WEAK
        }
    }
}

enum class RecommendationQualityLabel {
    NO_TAGS,
    GREAT,
    GOOD,
    MIXED,
    WEAK,
    NO_MATCHES,
    ERROR,
    TOO_LITTLE_EVIDENCE,
}
// KMK <--
