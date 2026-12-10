package eu.kanade.tachiyomi.ui.download

import android.app.Application
import android.view.MenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import eu.davidea.flexibleadapter.FlexibleAdapter
import eu.kanade.tachiyomi.data.download.model.Download
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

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
