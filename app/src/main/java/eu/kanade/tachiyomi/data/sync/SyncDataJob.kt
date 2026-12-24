package eu.kanade.tachiyomi.data.sync

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkQuery
import androidx.work.WorkerParameters
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.SyncStatus
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.sync.service.DriveFailure
import eu.kanade.tachiyomi.data.sync.service.DriveIssue
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveAuthorizationRequired
import eu.kanade.tachiyomi.util.system.isOnline
import eu.kanade.tachiyomi.util.system.isRunning
import eu.kanade.tachiyomi.util.system.setForegroundSafely
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

class SyncDataJob(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    private val notifier = SyncNotifier(context)

    // KMK -->
    private val syncStatus: SyncStatus = Injekt.get()
    // KMK <--

    override suspend fun doWork(): Result {
        if (tags.contains(TAG_AUTO)) {
            if (!context.isOnline()) {
                return Result.retry()
            }
            // Find a running manual worker. If exists, try again later
            if (context.workManager.isRunning(TAG_MANUAL)) {
                return Result.retry()
            }
        }

        // KMK -->
        syncStatus.start()
        // KMK <--

        return try {
            setForegroundSafely()
            SyncManager(context).syncData()
            Result.success()
        } catch (e: GoogleDriveAuthorizationRequired) {
            currentCoroutineContext().ensureActive()
            val message = when {
                e.servicesAvailable -> R.string.kmk_google_drive_reconnect
                else -> R.string.kmk_google_drive_sign_in_unavailable
            }
            notifier.showSyncError(context.getString(message))
            resultAfterFailure(authorizationRequired = true)
        } catch (e: DriveFailure) {
            currentCoroutineContext().ensureActive()
            notifier.showSyncError(context.getString(e.issue.messageRes))
            resultAfterFailure(
                authorizationRequired = e.issue !in setOf(DriveIssue.BUSY, DriveIssue.NETWORK, DriveIssue.CONFLICT),
            )
        } catch (e: CancellationException) {
            // KMK: previously caught here and converted into Result.success() -- see
            // LibraryUpdateJob.doWork() for the identical fix and its full rationale. Rethrowing
            // lets CoroutineWorker report the run as actually cancelled instead of succeeded.
            throw e
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            notifier.showSyncError(context.getString(R.string.sync_error))
            resultAfterFailure()
        } finally {
            // KMK -->
            syncStatus.stop()
            // KMK <--
        }
    }

    private fun resultAfterFailure(authorizationRequired: Boolean = false): Result {
        return when (
            SyncDataJobResultPolicy.classify(
                runAttemptCount,
                MAX_RUN_ATTEMPTS,
                beforeLibraryRefresh = TAG_BEFORE_LIBRARY_REFRESH in tags,
                authorizationRequired = authorizationRequired,
            )
        ) {
            // Complete the prerequisite after reporting the sync error so chapter refresh can proceed.
            SyncDataJobResultPolicy.Outcome.ContinueLibraryRefresh -> {
                logcat(LogPriority.WARN) { "Pre-sync failed; continuing with library refresh" }
                Result.success()
            }
            SyncDataJobResultPolicy.Outcome.Retry -> {
                logcat(LogPriority.ERROR) { "Sync failed; retrying with WorkManager backoff" }
                Result.retry()
            }
            SyncDataJobResultPolicy.Outcome.Failure -> {
                if (!authorizationRequired) logcat(LogPriority.ERROR) { "Sync failed after retry limit" }
                Result.failure()
            }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        return ForegroundInfo(
            Notifications.ID_SYNC_PROGRESS,
            notifier.showSyncProgress().build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    companion object {
        // Bounds a transient sync failure without preventing the next periodic run.
        const val MAX_RUN_ATTEMPTS = 3

        private const val TAG_JOB = "SyncDataJob"
        private const val TAG_AUTO = "$TAG_JOB:auto"
        const val TAG_MANUAL = "$TAG_JOB:manual"
        internal const val TAG_BEFORE_LIBRARY_REFRESH = "$TAG_JOB:beforeLibraryRefresh"

        internal fun beforeLibraryRefresh() = OneTimeWorkRequestBuilder<SyncDataJob>()
            .addTag(TAG_JOB)
            .addTag(TAG_MANUAL)
            .addTag(TAG_BEFORE_LIBRARY_REFRESH)

        fun isRunning(context: Context): Boolean {
            return context.workManager.isRunning(TAG_JOB)
        }

        fun setupTask(context: Context, prefInterval: Int? = null) {
            val syncPreferences = Injekt.get<SyncPreferences>()
            val interval = prefInterval ?: syncPreferences.syncInterval.get()

            if (interval > 0) {
                val request = PeriodicWorkRequestBuilder<SyncDataJob>(
                    interval.toLong(),
                    TimeUnit.MINUTES,
                    10,
                    TimeUnit.MINUTES,
                )
                    .addTag(TAG_JOB)
                    .addTag(TAG_AUTO)
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
                    .build()

                context.workManager.enqueueUniquePeriodicWork(TAG_AUTO, ExistingPeriodicWorkPolicy.UPDATE, request)
            } else {
                context.workManager.cancelUniqueWork(TAG_AUTO)
            }
        }

        fun startNow(context: Context, manual: Boolean = false) {
            val wm = context.workManager
            if (wm.isRunning(TAG_JOB)) {
                // Already running either as a scheduled or manual job
                return
            }
            val tag = if (manual) TAG_MANUAL else TAG_AUTO
            val request = OneTimeWorkRequestBuilder<SyncDataJob>()
                .addTag(TAG_JOB)
                .addTag(tag)
                .build()
            context.workManager.enqueueUniqueWork(tag, ExistingWorkPolicy.KEEP, request)
        }

        fun stop(context: Context) {
            // KMK -->
            val syncPreferences = Injekt.get<SyncPreferences>()
            val syncEnabled = syncPreferences.isSyncEnabled()
            // KMK <--
            val wm = context.workManager
            val workQuery = WorkQuery.Builder.fromTags(listOf(TAG_JOB, TAG_AUTO, TAG_MANUAL))
                .addStates(listOf(WorkInfo.State.RUNNING))
                .build()
            wm.getWorkInfos(workQuery).get()
                // Should only return one work but just in case
                .forEach {
                    wm.cancelWorkById(it.id)
                    // KMK -->
                    val syncStatus: SyncStatus = Injekt.get()
                    runBlocking { syncStatus.stop() }
                    // KMK <--

                    // Re-enqueue cancelled scheduled work
                    if (/* KMK --> */ syncEnabled /* KMK <-- */ && it.tags.contains(TAG_AUTO)) {
                        setupTask(context)
                    }
                }
        }
    }
}
