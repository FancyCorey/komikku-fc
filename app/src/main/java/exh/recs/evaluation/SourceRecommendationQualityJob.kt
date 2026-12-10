package exh.recs.evaluation

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker.Result
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.util.system.isRunning
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.guava.await
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.GetSourceEvaluations
import tachiyomi.domain.taste.interactor.GetSourceRecommendationFit
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK --> v0.7.43

/**
 * Narrow test seam over [SourceRecommendationQualityNotifier] -- covers only the methods
 * [runSourceRecommendationQualityWork] actually calls, so a fake can be substituted in a JVM unit
 * test without constructing a real [android.content.Context] or [androidx.work.CoroutineWorker].
 * [SourceRecommendationQualityNotifier] implements this unchanged; production callers are
 * unaffected.
 */
internal interface SourceRecommendationQualityWorkerNotifier {
    fun updateProgress(queueState: SourceRecommendationQualityQueueState)
    fun dismissProgress()
    fun showComplete(checkedCount: Int)
}

/**
 * The exact cancellation/failure/success control flow of [SourceRecommendationQualityJob.doWork]
 * (once targets are resolved), extracted so it can be exercised directly in a JVM unit test (see
 * `SourceRecommendationQualityJobCancellationTest`) without a real [androidx.work.CoroutineWorker]
 * instance. Keeping this narrow seam makes cancellation and failure cleanup deterministic while
 * WorkManager persistence remains covered by dedicated test-database tests.
 * [SourceRecommendationQualityJob.doWork] calls this with the real [SourceRecommendationQualityRunner]
 * and [SourceRecommendationQualityJobState] wiring, so production behavior is unchanged.
 */
internal suspend fun runSourceRecommendationQualityWork(
    collectUntilTerminal: suspend (onState: (SourceRecommendationQualityQueueState) -> Unit) -> Unit,
    notifier: SourceRecommendationQualityWorkerNotifier,
    getState: () -> SourceRecommendationQualityQueueState?,
    setState: (SourceRecommendationQualityQueueState?) -> Unit,
    cancelRunner: () -> Unit,
    finallyCleanup: () -> Unit,
    logUnexpectedError: (Throwable) -> Unit,
): Result {
    return try {
        collectUntilTerminal { queueState ->
            setState(queueState)
            notifier.updateProgress(queueState)
        }

        val finalState = getState()
        if (finalState?.status == SourceRecommendationQualityQueueState.Status.Completed) {
            notifier.showComplete(finalState.completedCount)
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
        cancelRunner()
        setState(getState()?.copy(status = SourceRecommendationQualityQueueState.Status.Cancelled))
        notifier.dismissProgress()
        throw e
    } catch (e: Exception) {
        cancelRunner()
        logUnexpectedError(e)
        setState(getState()?.copy(status = SourceRecommendationQualityQueueState.Status.Failed, errorMessage = SourceEvaluationProbeErrorClassifier.classifyToStorageKey(e)))
        notifier.dismissProgress()
        Result.failure()
    } finally {
        finallyCleanup()
    }
}

internal fun shouldRecordAutomaticCheck(ratedCount: Int, state: SourceRecommendationQualityQueueState): Boolean =
    ratedCount >= 0 &&
        state.status == SourceRecommendationQualityQueueState.Status.Completed &&
        state.completedCount > state.nonInstalledSkippedCount

/**
 * Background WorkManager job for For You search compatibility checks.
 *
 * Mirrors [SourceEvaluationJob]'s shape exactly, but is a distinct worker with its own tag/unique
 * work name so it never competes with, or is cancelled by, the full Source Evaluation job. This is
 * what lets a manual "check missing/outdated/all promising sources" action keep running after the
 * user leaves the Source Evaluation screen.
 */
class SourceRecommendationQualityJob(
    private val context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    private val notifier = SourceRecommendationQualityNotifier(context)

    override suspend fun doWork(): Result {
        val automatic = inputData.getBoolean(KEY_AUTOMATIC, false)
        val preferences = if (automatic) Injekt.get<SourcePreferences>() else null
        val enabled = preferences?.recommendationAutoRecheckEnabled()
        var ratedCount = -1
        val targets = if (preferences != null && enabled != null) {
            if (!enabled.get()) return Result.success()
            if (SourceEvaluationJob.isRunning(context)) return Result.retry()
            try {
                val manager = Injekt.get<ExtensionManager>()
                val evaluations = Injekt.get<GetSourceEvaluations>().awaitAll()
                val fits = Injekt.get<GetSourceRecommendationFit>().awaitAll()
                ratedCount = Injekt.get<GetMangaTaste>().awaitAll().size
                val tasteChanged = SourceAutoRecheckPolicy.tasteChanged(
                    ratedNow = ratedCount,
                    ratedAtLastCheck = preferences.recommendationAutoRecheckRatedCount().get(),
                )
                SourceAutoRecheckPolicy.automaticTargets(
                    evaluations,
                    fits,
                    manager.installedExtensionsForSourceRegistration.first(),
                    tasteChanged,
                    System.currentTimeMillis(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                logcat(LogPriority.WARN) { "KMK SourceRecommendationQualityJob: automatic target resolution failed" }
                return Result.retry()
            }
        } else {
            SourceRecommendationQualityJobState.pendingTargets
        }
        if (automatic && (targets.isNullOrEmpty() || enabled?.get() != true)) return Result.success()

        if (targets.isNullOrEmpty()) {
            logcat(LogPriority.WARN) {
                "KMK SourceRecommendationQualityJob: no pending targets (process may have restarted)"
            }
            SourceRecommendationQualityJobState.activeQueueState.value = SourceRecommendationQualityQueueState(
                status = SourceRecommendationQualityQueueState.Status.Failed,
                errorMessage = context.stringResource(KMR.strings.source_evaluation_state_lost_error),
            )
            return Result.failure()
        }

        setForegroundSafely()
        if (automatic && enabled?.get() != true) return Result.success()

        val runner = SourceRecommendationQualityRunner(context)
        runner.start(targets, installerModeFromInputData(), installedOnly = automatic)

        val result = runSourceRecommendationQualityWork(
            collectUntilTerminal = { onState ->
                runner.state
                    .onEach { onState(it) }
                    .first { it.isTerminal }
            },
            notifier = notifier,
            getState = { SourceRecommendationQualityJobState.activeQueueState.value },
            setState = { SourceRecommendationQualityJobState.activeQueueState.value = it },
            cancelRunner = { runner.cancel() },
            finallyCleanup = {
                if (!automatic) SourceRecommendationQualityJobState.pendingTargets = null
            },
            logUnexpectedError = {
                logcat(LogPriority.ERROR) { "KMK SourceRecommendationQualityJob: unexpected error" }
            },
        )
        if (preferences != null && enabled?.get() == true && runner.recordedProbeCount > 0 &&
            shouldRecordAutomaticCheck(ratedCount, runner.state.value)
        ) {
            preferences.recommendationAutoRecheckLastRunMillis().set(System.currentTimeMillis())
            preferences.recommendationAutoRecheckRatedCount().set(ratedCount)
        }
        return result
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val currentState = SourceRecommendationQualityJobState.activeQueueState.value
            ?: SourceRecommendationQualityQueueState(status = SourceRecommendationQualityQueueState.Status.Running)
        return ForegroundInfo(
            Notifications.ID_SOURCE_RECOMMENDATION_QUALITY_PROGRESS,
            notifier.buildProgressNotification(currentState).build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    private fun installerModeFromInputData(): SourceEvaluationInstallerPolicy.InstallerMode {
        val name = inputData.getString(KEY_INSTALLER_MODE)
        return SourceEvaluationInstallerPolicy.InstallerMode.entries.find { it.name == name }
            ?: SourceEvaluationInstallerPolicy.InstallerMode.PRIVATE
    }

    companion object {
        private const val TAG_JOB = "SourceRecommendationQualityJob"
        private const val UNIQUE_WORK_NAME = "SourceRecommendationQualityJob:active"
        private const val KEY_INSTALLER_MODE = "installer_mode"

        // KMK --> v0.8.24: marks a check started by the automatic schedule, so it can be cancelled on its own
        internal const val TAG_AUTOMATIC = "SourceRecommendationQualityJob:automatic"
        internal const val KEY_AUTOMATIC = "automatic"
        // KMK <--

        fun isRunning(context: Context): Boolean =
            context.workManager.isRunning(TAG_JOB)

        /**
         * @param automaticConstraints set only by the automatic schedule: the check then carries the schedule's Wi-Fi and
         * battery requirements while it runs (WorkManager stops it when they stop being met) and is tagged so that turning
         * the automatic check off cancels it. A manual check passes null and is never affected by either.
         */
        fun start(
            context: Context,
            installerMode: SourceEvaluationInstallerPolicy.InstallerMode,
            // KMK v0.8.24
            automaticConstraints: Constraints? = null,
        ) {
            val request = buildRequest(installerMode, automaticConstraints)
            context.workManager.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }

        internal suspend fun enqueueAutomatic(context: Context, constraints: Constraints): Boolean {
            val workManager = context.workManager
            val request = buildRequest(SourceEvaluationInstallerPolicy.InstallerMode.CURRENT, constraints)
            workManager.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request).result.await()
            // KEEP may have retained a manual check. Advancing the interval then would skip this run.
            return workManager.getWorkInfoById(request.id).await() != null ||
                workManager.getWorkInfosByTag(TAG_AUTOMATIC).await().any { !it.state.isFinished }
        }

        private fun buildRequest(
            installerMode: SourceEvaluationInstallerPolicy.InstallerMode,
            automaticConstraints: Constraints?,
        ) = OneTimeWorkRequestBuilder<SourceRecommendationQualityJob>()
            .addTag(TAG_JOB)
            .setInputData(
                androidx.work.Data.Builder()
                    .putString(KEY_INSTALLER_MODE, installerMode.name)
                    // KMK v0.8.24
                    .putBoolean(KEY_AUTOMATIC, automaticConstraints != null)
                    .build(),
            )
            // KMK --> v0.8.24
            .apply {
                automaticConstraints?.let {
                    addTag(TAG_AUTOMATIC)
                    setConstraints(it)
                }
            }
            // KMK <--
            .build()

        fun cancel(context: Context) {
            context.workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
        }

        // KMK --> v0.8.24: cancels only a check started by the automatic schedule, never a manual one
        fun cancelAutomatic(context: Context) {
            context.workManager.cancelAllWorkByTag(TAG_AUTOMATIC)
        }
        // KMK <--
    }
}
// KMK <--
