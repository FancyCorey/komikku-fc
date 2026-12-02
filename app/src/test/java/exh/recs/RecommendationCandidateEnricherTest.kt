package exh.recs

import exh.recs.RecommendationCandidateEnricher.Companion.needsEnrichment
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class RecommendationCandidateEnricherTest {
    @Test
    fun `a list entry that already has tags is not fetched again`() {
        assertTrue(Manga.create().copy(initialized = false, ogGenre = null).needsEnrichment())
        assertTrue(Manga.create().copy(initialized = false, ogGenre = emptyList()).needsEnrichment())
        assertTrue(Manga.create().copy(initialized = false, ogGenre = listOf("Action")).needsEnrichment())
        assertFalse(Manga.create().copy(initialized = false, ogGenre = listOf("Action", "Romance")).needsEnrichment())
        assertFalse(Manga.create().copy(initialized = true, ogGenre = null).needsEnrichment())
    }

    @Test
    fun `the allowance is spent once for the whole search, not once per step`() {
        val budget = EnrichmentBudget(limit = 3)
        val taken = (1..10).count { budget.take() }
        assertEquals(3, taken)
        assertFalse(budget.hasLeft())
    }

    @Test
    fun `a boosted source gets twice the setting`() {
        assertEquals(5, RecommendationEnrichmentCapPolicy.forSource(5, isBoosted = false))
        assertEquals(10, RecommendationEnrichmentCapPolicy.forSource(5, isBoosted = true))
    }

    @Test
    fun `the source slot is free while detail pages load and held again afterwards`() = runTest {
        val slot = Semaphore(1)
        slot.acquire()
        val budget = EnrichmentBudget(limit = 1, slot = slot)

        budget.withoutSlot {
            // another source can take the slot meanwhile
            withTimeout(1_000) { slot.acquire() }
            slot.release()
        }

        assertEquals(0, slot.availablePermits)
        slot.release()
    }

    @Test
    fun `timeout cleanup waits for a cancelled search reacquiring its permit`() = runTest {
        val slot = Semaphore(1)
        slot.acquire()
        val budget = EnrichmentBudget(limit = 1, slot = slot)
        val search = async<Unit> { budget.withoutSlot { kotlinx.coroutines.awaitCancellation() } }
        testScheduler.runCurrent()
        slot.acquire() // Another source owns the only permit.
        search.cancel()
        testScheduler.runCurrent() // The search's NonCancellable finally is waiting on acquire.

        val worker = async {
            budget.reclaim()
            slot.release() // The outer withPermit finally.
        }
        testScheduler.runCurrent()
        assertFalse(worker.isCompleted)
        assertFalse(slot.tryAcquire())

        slot.release()
        worker.await()
        search.join()
        assertEquals(1, slot.availablePermits)
    }

    @Test
    fun `a search that outlives its worker never gives the slot back twice`() = runTest {
        val slot = Semaphore(1)
        slot.acquire()
        val budget = EnrichmentBudget(limit = 5, slot = slot)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()

        val search = async { budget.withoutSlot { gate.await() } }
        testScheduler.runCurrent()
        assertEquals(1, slot.availablePermits)

        // the worker gives up on the search: it takes its slot back, then lets it go as withPermit does
        budget.reclaim()
        assertEquals(0, slot.availablePermits)
        slot.release()

        gate.complete(Unit)
        search.await()
        // the late search left the slot alone, and a later step of it does too
        budget.withoutSlot { }
        assertEquals(1, slot.availablePermits)
    }
}
