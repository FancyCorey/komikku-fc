package exh.recs.evaluation

import android.content.Context
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import tachiyomi.core.common.i18n.pluralStringResource
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->
internal class SourceEvaluationNotifier(
    private val context: Context,
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val notificationTarget: () -> SourceCheckNotificationTarget = { SourceCheckNotificationTarget.EVALUATION },
) : SourceEvaluationWorkerNotifier {

    private val progressBuilder = context.notificationBuilder(
        Notifications.CHANNEL_SOURCE_EVALUATION,
    ) {
        setSmallIcon(R.drawable.ic_launcher_fc_monochrome)
        setColor(ContextCompat.getColor(context, R.color.ic_launcher))
        setLargeIcon(BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher_fc_full))
        setAutoCancel(false)
        setOngoing(true)
        setOnlyAlertOnce(true)
        setContentTitle(context.stringResource(KMR.strings.source_evaluation_job_notification_title))
    }

    fun buildProgressNotification(queueState: SourceEvaluationQueueState): NotificationCompat.Builder {
        val currentName = queueState.currentExtensionName?.let {
            SourceEvaluationProgressLabelPolicy.extensionLabel(it, sourcePreferences.evaluationMode().get())
        }
            ?: context.stringResource(KMR.strings.source_evaluation_starting)
        return progressBuilder.apply {
            setContentText(currentName)
            setContentIntent(notificationTarget().pendingIntent(context))
            if (queueState.totalCount > 0) {
                setProgress(queueState.totalCount, queueState.completedCount, false)
            } else {
                setProgress(0, 0, true)
            }
        }
    }

    override fun updateProgress(queueState: SourceEvaluationQueueState) {
        context.notify(
            Notifications.ID_SOURCE_EVALUATION_PROGRESS,
            buildProgressNotification(queueState).build(),
        )
    }

    override fun dismissProgress() {
        context.cancelNotification(Notifications.ID_SOURCE_EVALUATION_PROGRESS)
    }

    override fun showComplete(strongFitCount: Int) {
        context.cancelNotification(Notifications.ID_SOURCE_EVALUATION_PROGRESS)
        context.notify(Notifications.ID_SOURCE_EVALUATION_COMPLETE, Notifications.CHANNEL_SOURCE_EVALUATION) {
            setSmallIcon(R.drawable.ic_launcher_fc_monochrome)
            setColor(ContextCompat.getColor(context, R.color.ic_launcher))
            setAutoCancel(true)
            setContentTitle(context.stringResource(KMR.strings.source_evaluation_completed))
            setContentIntent(notificationTarget().pendingIntent(context))
            if (strongFitCount > 0) {
                setContentText(
                    context.pluralStringResource(KMR.plurals.source_evaluation_strong_fit_count, count = strongFitCount, strongFitCount),
                )
            }
        }
    }
}
// KMK <--
