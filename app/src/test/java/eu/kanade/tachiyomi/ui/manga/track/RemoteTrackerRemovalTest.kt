package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.tachiyomi.data.track.DeletableTracker
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import tachiyomi.domain.track.model.Track

class RemoteTrackerRemovalTest {

    private val tracker = mockk<DeletableTracker>()
    private val entry = mockk<Track>()

    @Test
    fun `successful removal sends no failure notice`() = runTest {
        coEvery { tracker.delete(entry) } returns Unit
        deleteRemoteTrackerEntry(tracker, entry) { error("Unexpected failure notice") }
        coVerify(exactly = 1) { tracker.delete(entry) }
    }

    @Test
    fun `provider failure reports uncertain removal once`() = runTest {
        coEvery { tracker.delete(entry) } throws IllegalStateException("offline")
        var notices = 0
        deleteRemoteTrackerEntry(tracker, entry) { notices++ }
        assertEquals(1, notices)
        coVerify(exactly = 1) { tracker.delete(entry) }
    }

    @Test
    fun `cancellation propagates without a failure notice`() {
        coEvery { tracker.delete(entry) } throws CancellationException("cancelled")
        assertThrows(CancellationException::class.java) {
            runTest {
                deleteRemoteTrackerEntry(tracker, entry) { error("Unexpected failure notice") }
            }
        }
    }
}
