package exh.recs.links

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.ui.manga.track.StartLocalTracking
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class TrackLocallyOtherVersionsTest {
    @Test
    fun manualCancelKeepsEditsAndReturningRefreshesBothRowsWithoutChangingTheSkippedChoice() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val fixture = BatchFixture()
            fixture.model.setTarget(0, TrackLocallyTarget.Skip)
            fixture.model.setTarget(1, TrackLocallyTarget.OnItsOwn)
            val before = fixture.model.state.value.rows
            assertTrue(before[1].keepSeparate)

            val cancelled = async { fixture.model.prepareOtherVersions(fixture.second.id) }
            advanceUntilIdle()
            assertEquals(fixture.second, fixture.model.state.value.statusForManga)
            assertTrue(fixture.model.state.value.busy)
            assertFalse(fixture.model.state.value.canTrack)
            assertNull(fixture.model.prepareOtherVersions(fixture.first.id))
            fixture.model.chooseStatus(null)
            assertNull(cancelled.await())
            fixture.model.refreshAfterVisit()
            advanceUntilIdle()
            assertEquals(before, fixture.model.state.value.rows)
            verify(exactly = 1) { fixture.session.groupOf(fixture.first) }
            verify(exactly = 1) { fixture.session.groupOf(fixture.second) }

            val opened = async { fixture.model.prepareOtherVersions(fixture.second.id) }
            advanceUntilIdle()
            fixture.model.chooseStatus(LocalTrackedWorkStatus.ON_HOLD)
            assertEquals(LocalTrackedWorkStatus.ON_HOLD, opened.await())
            assertEquals(before, fixture.model.state.value.rows)

            val group = GroupChoice("group", "Other editions", listOf("Other editions"), 2, null, null, false)
            every { fixture.session.groupOf(fixture.second) } returns group
            coEvery { fixture.tracker.getWorkIdBySourceUrl(fixture.second.source, fixture.second.url) } returns "linked"
            fixture.model.refreshAfterVisit()
            advanceUntilIdle()
            assertEquals(before.first(), fixture.model.state.value.rows.first())
            assertEquals(group, fixture.model.state.value.rows[1].existingGroup)
            assertEquals(TrackLocallyResult.TRACKED, fixture.model.state.value.rows[1].result)
            verify(exactly = 2) { fixture.session.groupOf(fixture.first) }
            verify(exactly = 2) { fixture.session.groupOf(fixture.second) }
            coVerify(exactly = 0) { fixture.start.resumeStart(any(), any()) }
            coVerify(exactly = 0) { fixture.join.save(any(), any()) }
            coVerify(exactly = 0) { fixture.join.keepOnItsOwn(any(), any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun onlineSoloUsesAutomaticInferenceBeforeTrackingAndSavedStatusAfterTracking() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val fixture = BatchFixture(automaticStatus = true)
            coEvery { fixture.start.inferStatus(fixture.second) } returns LocalTrackedWorkStatus.PLANNED
            assertEquals(LocalTrackedWorkStatus.PLANNED, fixture.model.prepareOtherVersions(fixture.second.id))
            assertNull(fixture.model.state.value.statusForManga)

            coEvery { fixture.tracker.getWorkIdBySourceUrl(fixture.second.source, fixture.second.url) } returns "solo"
            val solo = mockk<LocalTrackedWork>()
            every { solo.status } returns LocalTrackedWorkStatus.ON_HOLD
            coEvery { fixture.tracker.getWork("solo") } returns solo
            fixture.model.refreshAfterVisit()
            advanceUntilIdle()
            assertEquals(TrackLocallyResult.TRACKED, fixture.model.state.value.rows[1].result)
            assertEquals(LocalTrackedWorkStatus.ON_HOLD, fixture.model.prepareOtherVersions(fixture.second.id))
            assertNull(fixture.model.state.value.statusForManga)
            coVerify(exactly = 1) { fixture.start.inferStatus(fixture.second) }
            coVerify(exactly = 0) { fixture.start.resumeStart(any(), any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun freshBatchKeepsSoloTrackedRowActionDespiteAnExactGroupSuggestion() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val exact = GroupChoice("exact", "Same title", listOf("Same title"), 2, null, null, false)
            val fixture = BatchFixture {
                coEvery { session.find(any()) } returns GroupMatches(listOf(exact), emptyList(), listOf(exact), exact.groupId)
                val solo = mockk<LocalTrackedWork>()
                every { solo.status } returns LocalTrackedWorkStatus.ON_HOLD
                coEvery { tracker.getWorkIdBySourceUrl(second.source, second.url) } returns "solo"
                coEvery { tracker.getWork("solo") } returns solo
            }
            advanceUntilIdle()

            val rows = fixture.model.state.value.rows.associateBy { it.manga.id }
            assertEquals(TrackLocallyTarget.Group(exact), rows.getValue(fixture.first.id).target)
            val tracked = rows.getValue(fixture.second.id)
            assertEquals(exact.groupId, tracked.matches?.preselected)
            assertNull(tracked.existingGroup)
            assertEquals(TrackLocallyTarget.OnItsOwn, tracked.target)
            assertEquals(TrackLocallyResult.TRACKED, tracked.result)
            assertFalse(tracked.keepSeparate)
            assertTrue(TrackLocallyBatchPolicy.showOtherVersionsInline(tracked))
            assertEquals(LocalTrackedWorkStatus.ON_HOLD, fixture.model.prepareOtherVersions(fixture.second.id))
            assertNull(fixture.model.state.value.statusForManga)
            coVerify(exactly = 0) { fixture.start.inferStatus(any()) }
            coVerify(exactly = 0) { fixture.start.resumeStart(any(), any()) }
            coVerify(exactly = 0) { fixture.join.save(any(), any()) }
            coVerify(exactly = 0) { fixture.join.keepOnItsOwn(any(), any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class BatchFixture(
        automaticStatus: Boolean = false,
        beforeLoad: BatchFixture.() -> Unit = {},
    ) {
        val first = Manga.create().copy(id = 1, source = 50, url = "/first")
        val second = Manga.create().copy(id = 2, source = 51, url = "/second")
        val session = mockk<GroupMatchFinder.Session>()
        val tracker = mockk<LocalTrackerRepository>()
        val start = mockk<StartLocalTracking>()
        val join = mockk<GroupJoinAction>()
        val model: TrackLocallyBatchScreenModel

        init {
            val manga = mockk<GetManga>()
            coEvery { manga.await(first.id) } returns first
            coEvery { manga.await(second.id) } returns second
            val preferences = mockk<SourcePreferences>()
            every { preferences.automaticLocalTrackingStatusInferenceEnabled().get() } returns automaticStatus
            every { session.groupOf(any()) } returns null
            coEvery { session.find(any()) } returns GroupMatches(emptyList(), emptyList(), emptyList(), null)
            val finder = mockk<GroupMatchFinder>()
            coEvery { finder.session() } returns session
            coEvery { tracker.getWorkIdBySourceUrl(any(), any()) } returns null
            beforeLoad()
            model = TrackLocallyBatchScreenModel(
                listOf(first.id, second.id),
                manga,
                mockk(relaxed = true),
                tracker,
                preferences,
                finder = lazy { finder },
                joinAction = lazy { join },
                startLocalTracking = lazy { start },
            )
        }
    }
}
