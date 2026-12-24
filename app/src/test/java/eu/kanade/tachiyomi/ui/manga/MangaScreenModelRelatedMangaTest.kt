package eu.kanade.tachiyomi.ui.manga

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MangaScreenModelRelatedMangaTest {
    @Test
    fun cachedDetailsAreNotHeldForeverBySourceRegistration() = runTest {
        val ready = kotlinx.coroutines.flow.MutableStateFlow(false)
        assertFalse(awaitMangaSources(ready, hasCachedDetails = true))
        org.junit.jupiter.api.Assertions.assertEquals(0L, testScheduler.currentTime)
        assertFalse(awaitMangaSources(ready))
        org.junit.jupiter.api.Assertions.assertEquals(2_000L, testScheduler.currentTime)
        ready.value = true
        assertTrue(awaitMangaSources(ready))
    }

    @Test
    fun `related manga gate rejects duplicate request until first exits`() = runTest {
        val gate = RelatedMangaFetchGate()

        assertTrue(gate.tryEnter())
        assertFalse(gate.tryEnter())

        gate.exit()
        assertTrue(gate.tryEnter())
        gate.exit()
    }
}
