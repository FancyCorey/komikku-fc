package exh.recs.evaluation

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker.Result
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.isRunning
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.model.SourceEvaluationVerdict
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->

/**
 * Narrow test seam over [SourceEvaluationNotifier] -- covers only the methods
 * [runSourceEvaluationWork] actually calls, so a fake can be substituted in a JVM unit test
 * without constructing a real [android.content.Context] or [androidx.work.CoroutineWorker].
 * [SourceEvaluationNotifier] implements this unchanged; production callers are unaffected.
 */
internal interface SourceEvaluationWorkerNotifier {
    fun updateProgress(queueState: SourceEvaluationQueueState)
    fun dismissProgress()
    fun showComplete(strongFitCount: Int)
}

private class StoppedSourceEvaluation(
    val snapshot: SourceEvaluationQueueState,
    cause: CancellationException,
) : CancellationException(cause.message) {
    init {
        initCause(cause)
    }
}

/**
 * The exact cancellation/failure/success control flow of [SourceEvaluationJob.doWork] (once
 * candidates/options are resolved), extracted so it can be exercised directly in a JVM unit test
 * (see `SourceEvaluationJobCancellationTest`) without a real [androidx.work.CoroutineWorker]
 * instance. Keeping this narrow seam makes cancellation and failure cleanup deterministic while
 * WorkManager persistence remains covered by dedicated test-database tests.
 * [SourceEvaluationJob.doWork] calls this with the real [SourceEvaluationRunner] and
 * [SourceEvaluationJobState] wiring, so production behavior is unchanged.
 */
internal suspend fun runSourceEvaluationWork(
    collectUntilTerminal: suspend (onState: (SourceEvaluationQueueState) -> Unit) -> Unit,
    notifier: SourceEvaluationWorkerNotifier,
    getState: () -> SourceEvaluationQueueState?,
    setState: (SourceEvaluationQueueState?) -> Unit,
    cancelRunner: suspend () -> Unit,
    finallyCleanup: () -> Unit,
    logUnexpectedError: (Throwable) -> Unit,
): Result {
    return try {
        collectUntilTerminal { queueState ->
            setState(queueState)
            notifier.updateProgress(queueState)
        }

        val finalState = getState()
        Unit.logcat(LogPriority.INFO) {
            "KMK SourceEvaluationJob: domain terminal status=${finalState?.status ?: "missing"} " +
                "completed=${finalState?.completedCount ?: 0}/${finalState?.totalCount ?: 0} " +
                "error=${finalState?.errorMessage ?: "none"}"
        }
        if (finalState?.status == SourceEvaluationQueueState.Status.Completed && !finalState.hasWarnings) {
            notifier.showComplete(finalState.strongFitCount)
        } else {
            notifier.dismissProgress()
        }
        Result.success()
    } catch (e: CancellationException) {
        // KMK: previously caught here and converted into Result.success() ("assume success
        // although cancelled"), which reported a cancelled run as succeeded to WorkManager and
        // any external observer of this work's WorkInfo. Rethrowing after the same cleanup lets
        // CoroutineWorker's own cancellation handling report the run as actually cancelled; the
        // finally block below still runs cleanup either way.
        val stoppedState = if (e is StoppedSourceEvaluation) {
            e.snapshot
        } else {
            withContext(NonCancellable) { cancelRunner() }
            getState()
        }
        setState(stoppedState?.copy(status = SourceEvaluationQueueState.Status.Cancelled))
        notifier.dismissProgress()
        throw e
    } catch (e: Exception) {
        logUnexpectedError(e)
        setState(getState()?.copy(status = SourceEvaluationQueueState.Status.Failed, errorMessage = SourceEvaluationProbeErrorClassifier.classifyToStorageKey(e)))
        notifier.dismissProgress()
        Result.failure()
    } finally {
        finallyCleanup()
    }
}

// Pure decision
// extracted so the debug/release gating logic is directly unit-testable without WorkManager or a
// real Context. The fixture path activates only when BOTH conditions hold -- BuildConfig.DEBUG is
// a compile-time-per-variant constant that folds to `false` for every non-debug build type
// (release, releaseTest, foss, preview, benchmark all derive from release; see app/build.gradle.kts),
// so this branch is unreachable and dead-code-eliminable outside a debug build regardless of the
// preference value. Neither condition alone activates the fixture.
internal fun selectSourceEvaluationRunner(
    isDebugBuild: Boolean,
    fixtureMode: SourceEvaluationDebugFixtureMode,
    realRunnerProvider: () -> SourceEvaluationRunnerContract,
    fixtureRunnerProvider: (SourceEvaluationDebugFixtureMode) -> SourceEvaluationRunnerContract,
): SourceEvaluationRunnerContract =
    if (isDebugBuild && fixtureMode != SourceEvaluationDebugFixtureMode.OFF) {
        fixtureRunnerProvider(fixtureMode)
    } else {
        realRunnerProvider()
    }

/** Run a finite snapshot through the existing serial runner, one configured batch at a time. */
internal suspend fun collectSourceEvaluationBatches(
    candidates: List<EvaluationCandidate>,
    options: SourceEvaluationOptions,
    runner: SourceEvaluationRunnerContract,
    completedKeys: MutableSet<String>,
    eligibleBatch: suspend (List<EvaluationCandidate>) -> List<EvaluationCandidate> = { it },
    onState: (SourceEvaluationQueueState) -> Unit,
) {
    if (!options.runInBatches) {
        runner.start(candidates, options)
        runner.state.onEach { onState(it) }.first { it.isTerminal }
        completedKeys += runner.completedCandidateKeys
        return
    }

    val results = mutableListOf<SourceEvaluationQueueState.EvaluationResult>()
    val reassessesSavedResults = candidates.any { it.savedSourceIds != null }
    var previous = SourceEvaluationQueueState(
        totalCount = candidates.size,
        installerMode = options.installerMode,
        batchSize = options.batchSize,
    )
    fun withProgress(state: SourceEvaluationQueueState) = state.copy(
        totalCount = candidates.size,
        completedCount = previous.completedCount + state.completedCount,
        failedCount = previous.failedCount + state.failedCount,
        skippedCount = previous.skippedCount + state.skippedCount,
        reconciliationFailedCount = previous.reconciliationFailedCount + state.reconciliationFailedCount,
        runInBatches = true,
        reassessesSavedResults = reassessesSavedResults,
    )

    var batchActive = false
    try {
        for (slice in candidates.asSequence().chunked(options.batchSize.coerceIn(1, 100))) {
            currentCoroutineContext().ensureActive()
            val batch = eligibleBatch(slice)
            previous = previous.copy(skippedCount = previous.skippedCount + slice.size - batch.size)
            if (batch.isEmpty()) continue
            runner.start(batch, options)
            batchActive = true
            val precedingWarnings = results.filter {
                it.verdict == SourceEvaluationVerdict.ERROR ||
                    it.errorMessage != null ||
                    it.cleanupStatus == SourceEvaluationQueueState.CleanupStatus.PromptRequired ||
                    it.cleanupStatus == SourceEvaluationQueueState.CleanupStatus.Failed
            }
            val terminal = runner.state.onEach {
                if (!it.isTerminal) onState(withProgress(it).copy(results = precedingWarnings + it.results))
            }.first { it.isTerminal }
            runner.awaitStopped()
            completedKeys += runner.completedCandidateKeys
            results += terminal.results
            previous = withProgress(terminal)
            batchActive = false
            if (terminal.status != SourceEvaluationQueueState.Status.Completed &&
                terminal.status != SourceEvaluationQueueState.Status.NoActionableWork
            ) {
                onState(previous.copy(results = results.toList()))
                return
            }
        }
    } catch (e: CancellationException) {
        if (batchActive) {
            withContext(NonCancellable) {
                runner.cancel()
                runner.awaitStopped()
            }
            val stopped = runner.state.value
            completedKeys += runner.completedCandidateKeys
            results += stopped.results
            previous = withProgress(stopped)
        }
        throw StoppedSourceEvaluation(
            previous.copy(
                results = results.toList(),
                runInBatches = true,
                reassessesSavedResults = reassessesSavedResults,
            ),
            e,
        )
    }
    onState(
        previous.copy(
            status = SourceEvaluationRunCompletionPolicy.resolveStatus(candidates.size, completedKeys.size),
            results = results.toList(),
            runInBatches = true,
            reassessesSavedResults = reassessesSavedResults,
        ),
    )
}

class SourceEvaluationJob(
    private val context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    private var activeKind: SourceEvaluationRunKind? = null
    private val notifier = SourceEvaluationNotifier(context, notificationTarget = {
        SourceCheckNotificationTarget.forRun(activeKind ?: SourceEvaluationJobState.pendingRunKind)
    })

    override suspend fun doWork(): Result {
        val pendingRun = SourceEvaluationJobState.claimPendingRun()

        if (pendingRun == null || pendingRun.candidates.isEmpty()) {
            logcat(LogPriority.WARN) {
                "KMK SourceEvaluationJob: no pending candidates/options (process may have restarted)"
            }
            // KMK --> v0.7.11: use KMR string
            SourceEvaluationJobState.activeQueueState.value = SourceEvaluationQueueState(
                status = SourceEvaluationQueueState.Status.Failed,
                errorMessage = context.stringResource(KMR.strings.source_evaluation_state_lost_error),
            )
            // KMK <--
            return Result.failure()
        }

        activeKind = pendingRun.kind
        val candidates = pendingRun.candidates
        val options = pendingRun.options

        val runner = selectSourceEvaluationRunner(
            isDebugBuild = BuildConfig.DEBUG,
            fixtureMode = SourceEvaluationDebugFixtureMode.fromPrefValue(
                Injekt.get<SourcePreferences>().evaluationFixtureFailureMode().get(),
            ),
            realRunnerProvider = { SourceEvaluationRunner(context) },
            fixtureRunnerProvider = { mode -> SourceEvaluationDebugFixtureRunner(mode) },
        )
        val completedKeys = mutableSetOf<String>()
        var ratedAtStart: Int? = null
        return runSourceEvaluationWork(
            collectUntilTerminal = { onState ->
                setForegroundSafely()
                if (runner !is SourceEvaluationDebugFixtureRunner) {
                    try {
                        ratedAtStart = Injekt.get<GetMangaTaste>().awaitAll().size
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN) { "KMK SourceEvaluationJob: could not read rating baseline" }
                    }
                }
                collectSourceEvaluationBatches(
                    candidates = candidates,
                    options = options,
                    runner = runner,
                    completedKeys = completedKeys,
                    eligibleBatch = { batch ->
                        if (runner is SourceEvaluationDebugFixtureRunner) batch else currentEligibleBatch(batch, options)
                    },
                    onState = onState,
                )
            },
            notifier = notifier,
            getState = { SourceEvaluationJobState.stateFor(pendingRun.generation) },
            setState = { queueState ->
                if (queueState?.isTerminal == true) {
                    SourceEvaluationJobState.finish(pendingRun.generation, completedKeys + runner.completedCandidateKeys)
                }
                SourceEvaluationJobState.publish(pendingRun.generation, queueState) {
                    SuggestionFreshnessPolicy.completedBaseline(queueState?.status, ratedAtStart)?.let { count ->
                        try {
                            Injekt.get<SourcePreferences>().sourceEvaluationSuggestionRatingBaseline().set(count)
                        } catch (e: Exception) {
                            logcat(LogPriority.WARN) { "KMK SourceEvaluationJob: could not save rating baseline" }
                        }
                    }
                }
            },
            cancelRunner = {
                runner.cancel()
                runner.awaitStopped()
            },
            finallyCleanup = {
                // KMK: snapshot only what SourceEvaluationScreenModel actually needs (see
                // SourceEvaluationJobState.lastCompletedCandidateKeys) instead of publishing the
                // whole runner object.
                SourceEvaluationJobState.finish(pendingRun.generation, completedKeys + runner.completedCandidateKeys)
            },
            logUnexpectedError = { logcat(LogPriority.ERROR) { "KMK SourceEvaluationJob: unexpected error" } },
        )
    }

    private suspend fun currentEligibleBatch(
        batch: List<EvaluationCandidate>,
        options: SourceEvaluationOptions,
    ): List<EvaluationCandidate> {
        val pool = Injekt.get<GetSourceEvaluationCandidates>().subscribe().first()
        val eligible = SourceEvaluationCandidateFilter.applyOptions(
            pool = pool,
            includeExplicit = options.includeExplicitCandidates,
            skipAlreadyEvaluated = options.skipAlreadyEvaluated && batch.none { it.savedSourceIds != null },
            reEvaluateStale = options.reEvaluateStale,
            now = System.currentTimeMillis(),
        ).candidates.associateBy(SourceEvaluationContinuationPolicy::candidateKey)
        return batch.filter { candidate ->
            val current = eligible[SourceEvaluationContinuationPolicy.candidateKey(candidate)]?.extension
            current != null && current.versionCode == candidate.extension.versionCode && current.apkUrl == candidate.extension.apkUrl
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val currentState = SourceEvaluationJobState.activeQueueState.value
            ?: SourceEvaluationQueueState(status = SourceEvaluationQueueState.Status.Running)
        return ForegroundInfo(
            Notifications.ID_SOURCE_EVALUATION_PROGRESS,
            notifier.buildProgressNotification(currentState).build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    companion object {
        private const val TAG_JOB = "SourceEvaluationJob"
        internal const val UNIQUE_WORK_NAME = "SourceEvaluationJob:active"

        fun isRunning(context: Context): Boolean =
            SourceEvaluationJobState.activeQueueState.value?.isIdle == false || context.workManager.isRunning(TAG_JOB)

        fun start(context: Context) {
            val request = OneTimeWorkRequestBuilder<SourceEvaluationJob>()
                .addTag(TAG_JOB)
                .build()
            context.workManager.enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        fun cancel(context: Context) {
            context.workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
// KMK <--
