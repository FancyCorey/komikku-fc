package exh.recs.discovery

import exh.recs.evaluation.SourceAutoRecheckPolicy
import exh.recs.evaluation.SourceEvaluationDisplayPolicy
import exh.recs.evaluation.SourceRecommendationFitEligibility
import tachiyomi.domain.taste.model.SourceEvaluation
import tachiyomi.domain.taste.model.SourceEvaluationVerdict
import tachiyomi.domain.taste.model.SourceRecommendationFit

// KMK -->
/** Chooses one persisted evidence row when an old database contains duplicate keys. */
internal object SourceEvidenceSelectionPolicy {
    fun installedDiscoveryScores(
        installed: Map<Long, SourceAutoRecheckPolicy.InstalledSourceIdentity>,
        evaluations: List<SourceEvaluation>,
        fits: List<SourceRecommendationFit>,
        now: Long = System.currentTimeMillis(),
    ): Map<Long, Double> {
        val catalogue = evaluations.filter { row ->
            val identity = row.sourceId?.let(installed::get)
            identity != null && row.extensionPkgName == identity.pkgName && row.signatureHash == identity.signatureHash &&
                row.extensionVersionCode == identity.versionCode && !SourceEvaluationDisplayPolicy.isStaleForRanking(row, now)
        }.groupBy { it.sourceId }.mapValues { (_, rows) -> rows.maxBy { it.evaluatedAt } }
        val search = fits.filter { row ->
            val identity = row.sourceId?.let(installed::get)
            identity != null && row.extensionPkgName == identity.pkgName && row.signatureHash == identity.signatureHash &&
                SourceAutoRecheckPolicy.testedExtensionVersion(row) == identity.versionCode &&
                SourceRecommendationFitEligibility.isFitCurrent(row, now)
        }.groupBy { it.sourceId }.mapValues { (_, rows) -> rows.maxBy { it.evaluatedAt } }
        return installed.keys.mapNotNull { id ->
            val evaluation = catalogue[id]
            val fit = search[id]
            val hasNewMatches = (evaluation?.newMatchCount ?: 0) > 0 || (fit?.newMatchCount ?: 0) > 0
            if (!hasNewMatches || evaluation?.verdict in setOf(
                    SourceEvaluationVerdict.REJECTED,
                    SourceEvaluationVerdict.EXPLICIT_HEAVY,
                    SourceEvaluationVerdict.ECCHI_HEAVY,
                )
            ) {
                return@mapNotNull null
            }
            val score = SourcesToTryRankingPolicy.usefulnessScore(SourcesToTryRankingPolicy.evidence(evaluation, fit))
            if (score > 0.0) id to score else null
        }.toMap()
    }

    fun latestEvaluations(rows: List<SourceEvaluation>): Map<String, SourceEvaluation> =
        rows.groupBy { it.evaluationKey }
            .mapValues { (_, candidates) ->
                candidates.maxWithOrNull(
                    compareBy<SourceEvaluation> { it.evaluationVersion }
                        .thenBy { it.evaluatedAt }
                        .thenBy { it.extensionVersionCode ?: Long.MIN_VALUE }
                        .thenBy { it.sourceName }
                        .thenBy { it.toString() },
                )!!
            }

    fun latestFits(rows: List<SourceRecommendationFit>): Map<String, SourceRecommendationFit> =
        rows.groupBy { it.evaluationKey }
            .mapValues { (_, candidates) ->
                candidates.maxWithOrNull(
                    compareBy<SourceRecommendationFit> { it.evaluationVersion }
                        .thenBy { it.evaluatedAt }
                        .thenBy { it.fitKey }
                        .thenBy { it.toString() },
                )!!
            }
}
// KMK <--
