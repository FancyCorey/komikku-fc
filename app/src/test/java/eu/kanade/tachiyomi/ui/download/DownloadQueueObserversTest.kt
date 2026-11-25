package eu.kanade.tachiyomi.ui.download

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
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
