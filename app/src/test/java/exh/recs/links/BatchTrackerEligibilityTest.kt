package exh.recs.links

import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.manga.track.eligibleLocalTrackers
import eu.kanade.tachiyomi.ui.manga.track.toLocalTrackItems
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import tachiyomi.domain.source.service.SourceManager

class BatchTrackerEligibilityTest {

    @Test
    fun directTagsAndManualSheetUseTheSameSourceEligibility() = runTest {
        val manual = mockk<BaseTracker>()
        val enhanced = mockk<BaseTracker>(moreInterfaces = arrayOf(EnhancedTracker::class))
        val supported = mockk<Source>()
        val unsupported = mockk<Source>()
        val sourceManager = mockk<SourceManager>()
        val trackerManager = mockk<TrackerManager>()
        val services = listOf(manual, enhanced)
        every { (enhanced as EnhancedTracker).accept(listOf(supported)) } returns true
        every { (enhanced as EnhancedTracker).accept(listOf(unsupported)) } returns false
        every { sourceManager.getOrStub(10L) } returns supported
        every { sourceManager.getOrStub(20L) } returns unsupported
        every { trackerManager.loggedInTrackers() } returns services

        for ((sourceId, expected) in listOf(10L to services, 20L to listOf(manual))) {
            val direct = services.eligibleLocalTrackers(7L, sourceId, sourceManager)
            val sheet = emptyList<tachiyomi.domain.track.model.Track>()
                .toLocalTrackItems(7L, sourceId, trackerManager, sourceManager)
                .map { it.tracker }
            assertEquals(expected, direct)
            assertEquals(expected, sheet)
        }
    }
}
