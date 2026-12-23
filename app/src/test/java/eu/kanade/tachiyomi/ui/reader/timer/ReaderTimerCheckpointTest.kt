package eu.kanade.tachiyomi.ui.reader.timer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class ReaderTimerCheckpointTest {
    @Test
    fun `countdown ticks are throttled but a warning pause and reset checkpoint immediately`() {
        val running = ReaderTimerSession(phase = ReaderTimerPhase.RUNNING, totalDurationMs = 60_000L)
        val later = running.copy(elapsedActiveMs = 1_000L, lastResumeMonotonicMs = 1_000L)
        assertFalse(later.shouldCheckpointAfter(running))
        assertTrue(later.copy(elapsedActiveMs = 5_000L).shouldCheckpointAfter(running))
        assertTrue(later.copy(firedWarningMinutes = setOf(1)).shouldCheckpointAfter(running))
        assertTrue(later.copy(phase = ReaderTimerPhase.PAUSED).shouldCheckpointAfter(running))
        assertTrue(ReaderTimerSession().shouldCheckpointAfter(later))
    }

    @Test
    fun `idle chapter changes leave the destination checkpoint available for reopening`() {
        val chapterChange = File("src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt").readText()
            .substringAfter("private fun setTimerSessionKey(")
            .substringBefore("fun onReaderForeground()")
        val write = "ReaderTimerSessionStore.put("
        val nonIdleBranch = chapterChange.substringAfter("else if (session.phase != ReaderTimerPhase.IDLE) {", "")
            .substringBefore('}')
        assertTrue(nonIdleBranch.contains(write))
        assertEquals(1, chapterChange.split(write).size - 1)
        assertFalse(chapterChange.contains("ReaderTimerSessionStore.remove("))
    }

    @Test
    fun `persisted order retains recently written chapters across store instances`() {
        val (beforeRestart, firstEviction) = retainTimerCheckpoints(listOf("a", "b"), "a", 2)
        assertEquals(emptyList<String>(), firstEviction)
        val restoredOrder = beforeRestart.joinToString(",").split(',')
        val (afterRestart, secondEviction) = retainTimerCheckpoints(restoredOrder, "c", 2)
        assertEquals(listOf("a", "c"), afterRestart)
        assertEquals(listOf("b"), secondEviction)
    }
}
