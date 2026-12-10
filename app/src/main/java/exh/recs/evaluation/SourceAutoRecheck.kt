package exh.recs.evaluation

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.guava.await
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

// KMK v0.8.24 -->
/**
 * Schedules the optional automatic source re-check. Off by default; [sync] enqueues or cancels the periodic work to match
 * the current preferences and is called whenever one of them changes.
 */
object SourceAutoRecheckScheduler {
    private const val UNIQUE_WORK_NAME = "SourceAutoRecheck"
    private const val TAG = "SourceAutoRecheck"

    fun sync(context: Context, preferences: SourcePreferences = Injekt.get()) {
        val workManager = context.workManager
        if (!preferences.recommendationAutoRecheckEnabled().get()) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            // A check the schedule already started stops too; a manual check is left alone.
            SourceRecommendationQualityJob.cancelAutomatic(context)
            return
        }
        enqueue(context, preferences, ExistingPeriodicWorkPolicy.UPDATE)
    }

    internal fun ensureScheduled(context: Context, preferences: SourcePreferences) {
        if (preferences.recommendationAutoRecheckEnabled().get()) {
            enqueue(context, preferences, ExistingPeriodicWorkPolicy.KEEP)
        }
    }

    private fun enqueue(context: Context, preferences: SourcePreferences, policy: ExistingPeriodicWorkPolicy) {
        val days = SourceAutoRecheckPolicy.coerceIntervalDays(preferences.recommendationAutoRecheckIntervalDays().get())
        val constraints = constraints(preferences)
        val request = PeriodicWorkRequestBuilder<SourceAutoRecheckWorker>(days.toLong(), TimeUnit.DAYS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
            .addTag(TAG)
            .build()
        context.workManager.enqueueUniquePeriodicWork(UNIQUE_WORK_NAME, policy, request)
    }

    internal data class Schedule(
        val nextMillis: Long? = null,
        val running: Boolean = false,
        val pendingCheck: Boolean = false,
    ) {
        fun isDue(nowMillis: Long): Boolean = pendingCheck || (nextMillis != null && nextMillis <= nowMillis)
    }

    internal fun observeSchedule(context: Context): Flow<Schedule> {
        val workManager = context.workManager
        return combine(
            workManager.getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_NAME),
            workManager.getWorkInfosByTagFlow(SourceRecommendationQualityJob.TAG_AUTOMATIC),
        ) { periodicWork, automaticChecks ->
            val periodic = periodicWork.firstOrNull { !it.state.isFinished }
            val activeChecks = automaticChecks.filterNot { it.state.isFinished }
            Schedule(
                nextMillis = periodic?.nextScheduleTimeMillis?.takeUnless { it == Long.MAX_VALUE },
                running = periodic?.state == WorkInfo.State.RUNNING ||
                    activeChecks.any { it.state == WorkInfo.State.RUNNING },
                pendingCheck = activeChecks.isNotEmpty(),
            )
        }
    }

    /** The Wi-Fi and battery requirements, applied both to the schedule and to the check it starts. */
    fun constraints(preferences: SourcePreferences): Constraints = Constraints.Builder()
        .setRequiredNetworkType(
            if (preferences.recommendationAutoRecheckUnmeteredOnly().get()) NetworkType.UNMETERED else NetworkType.CONNECTED,
        )
        .setRequiresBatteryNotLow(preferences.recommendationAutoRecheckBatteryGuard().get())
        .build()
}

/** Enqueues a constrained compatibility worker, which resolves its installed targets when it runs. */
class SourceAutoRecheckWorker(
    private val context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result = runScheduledCheck(Injekt.get())

    internal suspend fun runScheduledCheck(preferences: SourcePreferences): Result {
        if (!preferences.recommendationAutoRecheckEnabled().get()) return Result.success()
        return try {
            val manualEvaluationPending = context.workManager.getWorkInfosForUniqueWork(SourceEvaluationJob.UNIQUE_WORK_NAME)
                .await().any { !it.state.isFinished }
            if (SourceEvaluationJob.isRunning(context) || manualEvaluationPending) return Result.retry()
            val accepted = SourceRecommendationQualityJob.enqueueAutomatic(context, SourceAutoRecheckScheduler.constraints(preferences))
            if (accepted) Result.success() else Result.retry()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "KMK SourceAutoRecheck: run failed, will retry" }
            Result.retry()
        }
    }
}
// KMK <--
