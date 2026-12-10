package exh.recs.evaluation

import android.content.Context
import kotlinx.coroutines.flow.StateFlow

data class SourceEvaluationContinuationMetadata(
    val fingerprint: String,
    val allCandidates: List<EvaluationCandidate>,
    val isStaleRun: Boolean,
    val advancesCursor: Boolean = true,
    // KMK v0.9.2: which kind of check this run is, for Retry
    val runKind: SourceEvaluationRunKind = SourceEvaluationRunKind.NEW_SOURCES,
)

interface SourceEvaluationJobGateway {
    val queueState: StateFlow<SourceEvaluationQueueState?>
    val lastCompletedCandidateKeys: Set<String>
    val continuationMetadata: SourceEvaluationContinuationMetadata?

    /** KMK v0.9.2: the kind of the last run started in this process, or null when there is none. */
    val lastRunKind: SourceEvaluationRunKind?

    fun start(
        candidates: List<EvaluationCandidate>,
        options: SourceEvaluationOptions,
        continuationMetadata: SourceEvaluationContinuationMetadata,
    )

    fun cancel()
    fun isRunning(): Boolean
    fun reset()
}

class WorkManagerSourceEvaluationJobGateway(
    private val context: Context,
) : SourceEvaluationJobGateway {
    override val queueState: StateFlow<SourceEvaluationQueueState?>
        get() = SourceEvaluationJobState.activeQueueState

    override val lastCompletedCandidateKeys: Set<String>
        get() = SourceEvaluationJobState.lastCompletedCandidateKeys

    override val continuationMetadata: SourceEvaluationContinuationMetadata?
        get() {
            val fingerprint = SourceEvaluationJobState.pendingCursorFingerprint ?: return null
            val allCandidates = SourceEvaluationJobState.pendingAllCandidates ?: return null
            return SourceEvaluationContinuationMetadata(
                fingerprint = fingerprint,
                allCandidates = allCandidates,
                isStaleRun = SourceEvaluationJobState.pendingIsStaleRun,
            )
        }

    override val lastRunKind: SourceEvaluationRunKind?
        get() = SourceEvaluationJobState.pendingRunKind

    override fun start(
        candidates: List<EvaluationCandidate>,
        options: SourceEvaluationOptions,
        continuationMetadata: SourceEvaluationContinuationMetadata,
    ) {
        SourceEvaluationJobState.beginRun(candidates, options, continuationMetadata)
        SourceEvaluationJob.start(context)
    }

    override fun cancel() {
        SourceEvaluationJobState.requestCancellation()
        SourceEvaluationJob.cancel(context)
    }

    override fun isRunning(): Boolean = SourceEvaluationJob.isRunning(context)

    override fun reset() {
        SourceEvaluationJobState.reset()
    }
}
