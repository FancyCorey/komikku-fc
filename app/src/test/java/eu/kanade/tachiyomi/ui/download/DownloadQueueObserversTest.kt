package eu.kanade.tachiyomi.ui.download

import android.app.Application
import android.view.MenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.davidea.flexibleadapter.FlexibleAdapter
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.online.HttpSource
import exh.util.FakePreferenceStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30])
class DownloadQueueObserversTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun endingASwipeAllowsAnEmptyViewHolderFromAndroid() {
        val callback: FlexibleAdapter.OnItemSwipeListener = object : DownloadAdapter.DownloadItemListener {
            override fun onItemReleased(position: Int) = Unit
            override fun onItemSwipe(position: Int, direction: Int) = Unit
            override fun onMenuItemClick(position: Int, menuItem: MenuItem) = Unit
            override fun onSourceMenuItem(sourceId: Long, menuItem: MenuItem) = Unit
        }

        callback.onActionStateChanged(null, ItemTouchHelper.ACTION_STATE_IDLE)
    }

    @Test
    fun rowMenuConfirmsBeforeCancellingAChapterOrSeries() {
        val source = mockk<HttpSource>(relaxed = true)
        val series = mockk<Manga> { every { id } returns 1L }
        val other = mockk<Manga> { every { id } returns 2L }
        val first = Download(source, series, mockk<Chapter>())
        val second = Download(source, series, mockk<Chapter>())
        val unrelated = Download(source, other, mockk<Chapter>())
        val manager = mockk<DownloadManager>(relaxed = true) {
            every { queueState } returns MutableStateFlow(listOf(first, second, unrelated))
            every { isDownloaderRunning } returns flowOf(false)
        }
        val model = DownloadQueueScreenModel(manager, SourcePreferences(FakePreferenceStore()))
        val header = DownloadHeaderItem(1L, "Source", 3)
        model.adapter = mockk<DownloadAdapter> {
            every { getItem(0) } returns DownloadItem(first, header)
        }
        val cancelOne = mockk<MenuItem> { every { itemId } returns R.id.cancel_download }
        val cancelSeries = mockk<MenuItem> { every { itemId } returns R.id.cancel_series }

        model.listener.onMenuItemClick(0, cancelOne)
        assertEquals(listOf(first), model.pendingCancellation.value)
        model.dismissCancellation()
        model.confirmCancellation()
        verify(exactly = 0) { manager.cancelQueuedDownloads(any()) }

        model.listener.onMenuItemClick(0, cancelSeries)
        assertEquals(listOf(first, second), model.pendingCancellation.value)
        verify(exactly = 0) { manager.cancelQueuedDownloads(any()) }
        model.confirmCancellation()
        verify(exactly = 1) { manager.cancelQueuedDownloads(listOf(first, second)) }
    }

    @Test
    fun refillingTheQueueStartsExactlyOnePairOfObservers() {
        val status = MutableSharedFlow<Download>()
        val progress = MutableSharedFlow<Download>()
        val model = mockk<DownloadQueueScreenModel> {
            every { getDownloadStatusFlow() } returns status
            every { getDownloadProgressFlow() } returns progress
        }
        val populated = mutableStateOf(true)
        compose.setContent { if (populated.value) ObserveDownloadQueue(model) }
        fun expect(count: Int) = compose.runOnIdle {
            assertEquals(count, status.subscriptionCount.value)
            assertEquals(count, progress.subscriptionCount.value)
        }
        expect(1)
        compose.runOnIdle { populated.value = false }
        expect(0)
        compose.runOnIdle { populated.value = true }
        expect(1)
    }
}
