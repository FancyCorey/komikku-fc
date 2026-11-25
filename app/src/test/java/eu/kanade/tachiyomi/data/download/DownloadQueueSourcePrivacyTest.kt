package eu.kanade.tachiyomi.data.download

import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.model.ScreenModelStore
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.download.DownloadQueueScreenModel
import exh.util.EvaluationModeFormatter
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class, InternalVoyagerApi::class)
class DownloadQueueSourcePrivacyTest {
    @Test
    fun `an existing queue starts masked and follows name hiding without changing downloads`() = runTest {
        val holder = "download-queue-source-privacy-test"
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val source = mockk<HttpSource> {
                every { id } returns 79321L
                every { name } returns "Private source example"
            }
            val download = Download(source, mockk(), mockk())
            val queue = MutableStateFlow(listOf(download))
            val hideNames = MutableStateFlow(true)
            val model = ScreenModelStore.getOrPut(holder, null) {
                DownloadQueueScreenModel(
                    downloadManager = mockk {
                        every { queueState } returns queue
                        every { isDownloaderRunning } returns MutableStateFlow(false)
                    },
                    sourcePreferences = mockk<SourcePreferences> {
                        every { evaluationMode() } returns mockk {
                            every { changes() } returns hideNames
                        }
                    },
                )
            }
            runCurrent()
            val alias = EvaluationModeFormatter.sourceLabel(source.id)
            assertEquals(alias, model.state.value.single().name)

            hideNames.value = false
            runCurrent()
            assertEquals(source.name, model.state.value.single().name)

            hideNames.value = true
            runCurrent()
            val header = model.state.value.single()
            assertEquals(alias, header.name)
            assertEquals(source.id, header.id)
            assertEquals(1, header.size)
            assertSame(download, header.subItems.single().download)
        } finally {
            try {
                ScreenModelStore.onDisposeNavigator(holder)
            } finally {
                Dispatchers.resetMain()
            }
        }
    }
}
