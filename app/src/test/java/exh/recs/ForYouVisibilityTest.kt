package exh.recs

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class ForYouVisibilityTest {
    @Test
    fun stoppedWhileQueuedReleasesPermitAndResumesOnce() = runBlocking {
        val gate = ForYouVisibility()
        val slots = Semaphore(1, acquiredPermits = 1)
        var starts = 0
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.withVisibleSlot(slots) { starts++ }
        }
        gate.setVisible(false)
        slots.release()
        yield()
        assertEquals(1, slots.availablePermits)
        assertEquals(0, starts)
        gate.setVisible(true)
        gate.setVisible(true)
        job.join()
        assertEquals(1, starts)
        assertEquals(1, slots.availablePermits)
    }

    @Test
    fun disposedWhileHiddenNeverRestarts() = runBlocking {
        val gate = ForYouVisibility()
        gate.setVisible(false)
        var started = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.awaitVisible()
            started = true
        }
        job.cancelAndJoin()
        gate.setVisible(true)
        assertFalse(started)
    }
}
