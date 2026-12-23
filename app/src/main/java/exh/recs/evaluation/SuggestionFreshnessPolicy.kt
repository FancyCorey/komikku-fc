package exh.recs.evaluation

import eu.kanade.domain.source.service.SourcePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal object SuggestionFreshnessPolicy {
    const val RESET_BASELINE = -1

    fun observeBaseline(preferences: SourcePreferences): Flow<Int?> =
        preferences.sourceEvaluationSuggestionRatingBaseline().changes().map { stored ->
            if (stored != -2) {
                stored.takeIf { it >= 0 }
            } else {
                baseline(
                    stored,
                    preferences.sourceEvaluationLastReassessmentRatingCount().get(),
                    preferences.sourceEvaluationLastReassessmentAt().get(),
                    preferences.sourceEvaluationLastRunRatingCount().get(),
                )
            }
        }

    // Round one fifth up so a fractional rating never crosses the threshold early.
    fun threshold(ratedAtEvaluation: Int): Int =
        ((ratedAtEvaluation.toLong() + 4) / 5).toInt().coerceAtLeast(1)

    fun baseline(stored: Int, ratedAtReassessment: Int, reassessedAt: Long, ratedAtEvaluation: Int): Int? =
        when {
            stored != -2 -> stored
            reassessedAt > 0 -> ratedAtReassessment
            else -> ratedAtEvaluation
        }.takeIf { it >= 0 }

    fun completedBaseline(status: SourceEvaluationQueueState.Status?, ratedAtStart: Int?): Int? =
        ratedAtStart?.takeIf { status == SourceEvaluationQueueState.Status.Completed }

    fun needsReevaluation(ratedNow: Int, ratedAtEvaluation: Int): Boolean =
        changeCount(ratedNow, ratedAtEvaluation) >= threshold(ratedAtEvaluation)

    /** Net rating changes since the baseline, shown next to the threshold. */
    fun changeCount(ratedNow: Int, ratedAtEvaluation: Int): Int =
        kotlin.math.abs(ratedNow.toLong() - ratedAtEvaluation).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}
