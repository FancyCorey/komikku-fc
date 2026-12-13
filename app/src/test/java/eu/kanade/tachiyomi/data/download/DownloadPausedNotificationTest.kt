package eu.kanade.tachiyomi.data.download

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tachiyomi.core.common.Constants
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class DownloadPausedNotificationTest {
    @Test
    fun pausedDownloadsCanResumeOrOpenTheQueue() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(Notifications.CHANNEL_DOWNLOADER_PROGRESS, "Downloads", NotificationManager.IMPORTANCE_LOW),
        )

        DownloadNotifier(context).onPaused()

        val notification = manager.activeNotifications.single { it.id == Notifications.ID_DOWNLOAD_CHAPTER_PAUSED }.notification
        assertEquals(
            listOf(context.stringResource(MR.strings.action_resume), context.stringResource(MR.strings.label_download_queue)),
            notification.actions.map { it.title.toString() },
        )
        val openQueue = notification.actions.last().actionIntent
        assertEquals(NotificationReceiver.resumeDownloadsPendingBroadcast(context), notification.actions.first().actionIntent)
        assertTrue(shadowOf(openQueue).isActivityIntent)
        assertEquals(Constants.SHORTCUT_DOWNLOADS, shadowOf(openQueue).savedIntent.action)
        assertEquals(notification.contentIntent, openQueue)
    }
}
