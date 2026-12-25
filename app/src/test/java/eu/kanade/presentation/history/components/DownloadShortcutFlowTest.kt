package eu.kanade.presentation.history.components

import eu.kanade.tachiyomi.data.download.model.Download
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter

// KMK: Exercise structural equality at the point the shared shortcut is collected.
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadShortcutFlowTest {
    @Test
    fun equalRequeueUsesTheLiveStreamsEvenIfTheLeaderStillComparesEqual() = runTest {
        val old = Download(mockk(), mockk(), Chapter.create().copy(id = 1))
        val replacement = old.copy()
        val other = old.copy(chapter = Chapter.create().copy(id = 2))
        assertEquals(old, replacement)
        val queue = MutableStateFlow(listOf(old))
        val leader = MutableStateFlow<Download?>(old)
        val running = MutableStateFlow(true)
        val history = downloadShortcutFlow(queue, leader, running, showQueued = false)
            .stateIn(backgroundScope, SharingStarted.Eagerly, null)
        val updates = downloadShortcutFlow(queue, leader, running, showQueued = true)
            .stateIn(backgroundScope, SharingStarted.Eagerly, null)
        runCurrent()
        val original = requireNotNull(history.value)
        // StateFlow keeps the old equal leader, while the queue publishes a changed list.
        leader.value = replacement
        queue.value = listOf(other, replacement)
        runCurrent()
        assertSame(old, leader.value)
        assertNotEquals(original, history.value)
        assertSame(replacement, history.value?.item)
        assertSame(replacement, updates.value?.item)
        old.status = Download.State.ERROR
        replacement.status = Download.State.DOWNLOADING
        assertEquals(Download.State.DOWNLOADING, history.value?.statusFlow?.value)

        running.value = false
        runCurrent()
        assertNull(history.value)
        assertSame(other, updates.value?.item)
        queue.value = emptyList()
        runCurrent()
        assertNull(updates.value)
    }
}
