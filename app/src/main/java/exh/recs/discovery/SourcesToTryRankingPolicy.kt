package exh.recs.discovery

import tachiyomi.domain.taste.model.SourceEvaluation
import tachiyomi.domain.taste.model.SourceEvaluationMetadataConfidence
import tachiyomi.domain.taste.model.SourceRecommendationFit

/** Orders Sources To Try by observed usefulness before metadata similarity. */
object SourcesToTryRankingPolicy {
    fun evidence(
        evaluation: SourceEvaluation?,
        fit: SourceRecommendationFit?,
    ): SourcesToTryRankingEvidence = SourcesToTryRankingEvidence(
        catalogueSampleCount = evaluation?.sampleCount ?: 0,
        catalogueFitScore = evaluation?.recommendationFitScore?.coerceIn(0.0, 1.0) ?: 0.0,
        visibleCandidateCount = fit?.visibleCandidateCount ?: 0,
        filteredOutCount = fit?.filteredOutCount ?: 0,
        matchedGroupCount = fit?.matchedGroupCount ?: 0,
        topPicksContribution = fit?.topPicksContribution ?: 0,
        recommendationQualityScore = fit?.recommendationQualityScore ?: 0.0,
        catalogueMetadataConfidence = evaluation?.catalogueMetadataConfidence
            ?: SourceEvaluationMetadataConfidence.UNKNOWN,
        catalogueMetadataCandidateCount = evaluation?.metadataCandidateCount ?: 0,
        catalogueNewMatchCount = evaluation?.newMatchCount,
        catalogueKnownCandidateCount = evaluation?.knownCandidateCount,
        compatibilitySampleCount = fit?.rawResultCount ?: 0,
        compatibilityMetadataCandidateCount = fit?.metadataCandidateCount,
        compatibilityNewMatchCount = fit?.newMatchCount,
        compatibilityKnownCandidateCount = fit?.knownCandidateCount,
    )

    fun usefulnessScore(evidence: SourcesToTryRankingEvidence): Double {
        val catalogueYield = evidence.catalogueNewMatchCount?.let { newMatches ->
            sourceDiscoveryYield(newMatches, evidence.catalogueMetadataCandidateCount, CATALOGUE_DISCOVERY_SAMPLE_BUDGET)
        }
        val searchYield = evidence.compatibilityNewMatchCount?.let {
            evidence.recommendationQualityScore.coerceIn(0.0, 1.0)
        }
        // Both lanes may contain the same work. Use the stronger observation instead of adding them.
        if (catalogueYield != null || searchYield != null) {
            return maxOf(catalogueYield ?: 0.0, searchYield ?: 0.0)
        }

        // Preserve a bounded fallback for older observations without inferring any new-match count.
        val sampleCoverage = (evidence.catalogueSampleCount.toDouble() / CATALOGUE_DISCOVERY_SAMPLE_BUDGET)
            .coerceIn(0.0, 1.0)
        val confidence = when (evidence.catalogueMetadataConfidence) {
            SourceEvaluationMetadataConfidence.HIGH -> 1.0
            SourceEvaluationMetadataConfidence.MODERATE -> 0.7
            SourceEvaluationMetadataConfidence.LOW -> 0.3
            SourceEvaluationMetadataConfidence.UNKNOWN -> 0.0
        }
        return sampleCoverage * confidence * 0.10 +
            maxOf(evidence.catalogueFitScore, evidence.recommendationQualityScore).coerceIn(0.0, 1.0) * 0.05
    }
}
