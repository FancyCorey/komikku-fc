package exh.recs.links

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.ui.manga.track.StartLocalTracking
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class TrackLocallyBatchPolicyTest {
    private class SavedJoinFixture {
        val manga = Manga.create().copy(id = 1, source = 2, url = "/joined")
        val group = GroupChoice("g", "Group", listOf("Group"), 1, null, null, false, tracking = mockk<LocalTrackedWork>())
        val saved = CrossSourceMangaLink(manga.source, manga.url, group.groupId, "Joined", 1, 1)
            .let { GroupJoinResult.Saved(it, "undo", setOf(it)) }
        val action = mockk<GroupJoinAction>()
        val start = mockk<StartLocalTracking>()

        val model: TrackLocallyBatchScreenModel

        init {
            val get = mockk<GetManga>()
            coEvery { get.await(manga.id) } returns manga
            val preferences = mockk<SourcePreferences>()
            every { preferences.automaticLocalTrackingStatusInferenceEnabled().get() } returns false
            every { preferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get() } returns true
            val finder = mockk<GroupMatchFinder>()
            coEvery { finder.session() } returns null
            val tracker = mockk<LocalTrackerRepository>()
            coEvery { tracker.getWorkIdBySourceUrl(any(), any()) } returns null
            coEvery { action.save(manga, group.groupId) } returns saved
            coEvery { action.resume(saved, loadChapters = true, canShareLocked = any()) } returns GroupJoinResult.Added(saved.entryId, true)
            model = TrackLocallyBatchScreenModel(
                listOf(manga.id),
                get,
                mockk(relaxed = true),
                tracker,
                preferences,
                finder = lazy { finder },
                joinAction = lazy { action },
                startLocalTracking = lazy { start },
            )
        }
    }

    @Test
    fun cancellingStatusAfterSaveKeepsRetryAndRetryShowsProgressUntilSuccess() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = SavedJoinFixture()
            coEvery { f.start.completeBatchSetup(f.manga, null, any(), any()) } returns StartLocalTracking.BatchSetupResult.NEEDS_STATUS
            advanceUntilIdle()
            f.model.setTarget(0, TrackLocallyTarget.Group(f.group))
            f.model.trackAll()
            advanceUntilIdle()
            assertEquals(f.manga, f.model.state.value.statusForManga)
            assertNotNull(f.model.state.value.rows.single().pendingSetup)
            f.model.chooseStatus(null)
            advanceUntilIdle()
            assertFalse(f.model.state.value.running)
            assertNull(f.model.state.value.finishingSetup)
            assertEquals(TrackLocallyResult.SETUP_INCOMPLETE, f.model.state.value.rows.single().result)
            assertTrue(TrackLocallyBatchPolicy.shouldConfirmLeave(f.model.state.value.rows, ranOnce = true))
            coVerify(exactly = 0) { f.start.completeBatchSetup(f.manga, LocalTrackedWorkStatus.ON_HOLD, any(), any()) }

            val finish = CompletableDeferred<StartLocalTracking.BatchSetupResult>()
            coEvery { f.start.completeBatchSetup(f.manga, LocalTrackedWorkStatus.ON_HOLD, any(), any()) } coAnswers { finish.await() }
            f.model.retrySetup(0)
            advanceUntilIdle()
            f.model.chooseStatus(LocalTrackedWorkStatus.ON_HOLD)
            advanceUntilIdle()
            assertEquals(f.manga.id, f.model.state.value.finishingSetup)
            assertTrue(f.model.state.value.running)
            assertEquals(TrackLocallyResult.SETUP_INCOMPLETE, f.model.state.value.rows.single().result)

            finish.complete(StartLocalTracking.BatchSetupResult.COMPLETE)
            advanceUntilIdle()
            assertNull(f.model.state.value.finishingSetup)
            assertNull(f.model.state.value.rows.single().pendingSetup)
            assertEquals(TrackLocallyResult.ADDED, f.model.state.value.rows.single().result)
            assertFalse(TrackLocallyBatchPolicy.shouldConfirmLeave(f.model.state.value.rows, ranOnce = true))
            coVerify(exactly = 1) { f.action.save(f.manga, f.group.groupId) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun retryRetainsStatusAfterALocalWriteFailure() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = SavedJoinFixture()
            coEvery { f.start.completeBatchSetup(f.manga, null, any(), any()) } returns StartLocalTracking.BatchSetupResult.NEEDS_STATUS
            coEvery { f.start.completeBatchSetup(f.manga, LocalTrackedWorkStatus.ON_HOLD, any(), any()) } throws IllegalStateException("write")
            advanceUntilIdle()
            f.model.setTarget(0, TrackLocallyTarget.Group(f.group))
            f.model.trackAll()
            advanceUntilIdle()
            f.model.chooseStatus(LocalTrackedWorkStatus.ON_HOLD)
            advanceUntilIdle()
            assertEquals(LocalTrackedWorkStatus.ON_HOLD, f.model.state.value.rows.single().pendingSetup?.status)
            assertEquals(TrackLocallyResult.SETUP_INCOMPLETE, f.model.state.value.rows.single().result)
            assertFalse(f.model.state.value.running)

            coEvery { f.start.completeBatchSetup(f.manga, LocalTrackedWorkStatus.ON_HOLD, any(), any()) } returns StartLocalTracking.BatchSetupResult.COMPLETE
            f.model.retrySetup(0)
            advanceUntilIdle()
            assertNull(f.model.state.value.statusForManga)
            assertEquals(TrackLocallyResult.ADDED, f.model.state.value.rows.single().result)
            coVerify(exactly = 1) { f.action.save(f.manga, f.group.groupId) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun staleRetryClearsPendingAndRefreshesWithoutTracking() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = SavedJoinFixture()
            coEvery { f.action.resume(f.saved, loadChapters = true, canShareLocked = any()) } returnsMany listOf(
                GroupJoinResult.Added(f.saved.entryId, false),
                GroupJoinResult.Unavailable,
            )
            advanceUntilIdle()
            f.model.setTarget(0, TrackLocallyTarget.Group(f.group))
            f.model.trackAll()
            advanceUntilIdle()
            assertEquals(TrackLocallyResult.SETUP_INCOMPLETE, f.model.state.value.rows.single().result)
            f.model.retrySetup(0)
            advanceUntilIdle()
            val row = f.model.state.value.rows.single()
            assertTrue(row.groupChanged)
            assertNull(row.pendingSetup)
            assertNull(row.result)
            coVerify(exactly = 0) { f.start.completeBatchSetup(any(), any(), any(), any()) }
            coVerify(exactly = 1) { f.action.save(f.manga, f.group.groupId) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun choice(id: String, rejected: Boolean = false) = GroupChoice(id, id, listOf(id), 2, null, null, rejected)

    private fun row(target: TrackLocallyTarget, result: TrackLocallyResult? = null, matching: Boolean = false) =
        TrackLocallyRow(Manga.create(), "Source", matching = matching, target = target, result = result)

    @Test
    fun `manual status waits before the first write and locks other rows`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val first = Manga.create().copy(id = 1, url = "/one")
            val second = Manga.create().copy(id = 2, url = "/two")
            val get = mockk<GetManga>()
            coEvery { get.await(1L) } returns first
            coEvery { get.await(2L) } returns second
            val preferences = mockk<SourcePreferences>()
            every { preferences.automaticLocalTrackingStatusInferenceEnabled().get() } returns false
            val finder = mockk<GroupMatchFinder>()
            coEvery { finder.session() } returns null
            val tracker = mockk<LocalTrackerRepository>()
            coEvery { tracker.getWorkIdBySourceUrl(any(), any()) } returns null
            val start = mockk<StartLocalTracking>(relaxed = true)
            val model = TrackLocallyBatchScreenModel(
                listOf(1L, 2L),
                get,
                mockk(relaxed = true),
                tracker,
                preferences,
                finder = lazy { finder },
                startLocalTracking = lazy { start },
            )

            advanceUntilIdle()
            model.trackAll()
            advanceUntilIdle()
            assertEquals(first, model.state.value.statusForManga)
            model.setTarget(1, TrackLocallyTarget.Skip)
            assertEquals(TrackLocallyTarget.OnItsOwn, model.state.value.rows[1].target)
            coVerify(exactly = 0) { start.start(any(), any()) }
            model.chooseStatus(LocalTrackedWorkStatus.ON_HOLD)
            advanceUntilIdle()
            assertEquals(second, model.state.value.statusForManga)
            model.chooseStatus(null)
            advanceUntilIdle()

            coVerify(exactly = 1) { start.start(first, LocalTrackedWorkStatus.ON_HOLD) }
            coVerify(exactly = 0) { start.inferStatus(any()) }
            coVerify(exactly = 0) { start.start(second, any()) }
            assertFalse(model.state.value.running)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `an in-flight batch locks unfinished row choices`() {
        val pending = row(TrackLocallyTarget.OnItsOwn)
        assertTrue(TrackLocallyBatchPolicy.editable(pending, running = false))
        assertFalse(TrackLocallyBatchPolicy.editable(pending, running = true))
    }

    @Test
    fun `returning from a version search reflects a join and preserves an untouched manual choice`() {
        val group = choice("g")
        val matches = GroupMatches(listOf(group), emptyList(), listOf(group), group.groupId)
        val skipped = row(TrackLocallyTarget.Skip)
        assertEquals(TrackLocallyTarget.Skip, TrackLocallyBatchPolicy.resolved(skipped, null, matches, tracked = false).target)
        val joined = TrackLocallyBatchPolicy.resolved(row(TrackLocallyTarget.Group(group)), group, null, tracked = true)
        assertEquals(group, joined.existingGroup)
        assertEquals(TrackLocallyResult.TRACKED, joined.result)
        assertFalse(TrackLocallyBatchPolicy.runnable(joined))
    }

    @Test
    fun `clearing search pins only a selection outside the suggestions`() {
        val exact = choice("exact")
        val searched = choice("searched")
        val matches = GroupMatches(listOf(exact), emptyList(), listOf(exact, searched), exact.groupId)
        assertEquals(searched, matches.selectionOutsideSuggestions(searched.groupId))
        assertEquals(null, matches.selectionOutsideSuggestions(exact.groupId))
        assertEquals(null, matches.selectionOutsideSuggestions(null))
    }

    @Test
    fun `each row defaults to its one group, a choice when several share the name, otherwise on its own`() {
        val one = choice("g1")
        assertEquals(TrackLocallyTarget.Group(one), TrackLocallyBatchPolicy.defaultTarget(GroupMatches(listOf(one), emptyList(), listOf(one), "g1")))
        val two = listOf(choice("g1"), choice("g2"))
        assertEquals(TrackLocallyTarget.ChooseGroup, TrackLocallyBatchPolicy.defaultTarget(GroupMatches(two, emptyList(), two, null)))
        val close = listOf(choice("g1"))
        assertEquals(TrackLocallyTarget.OnItsOwn, TrackLocallyBatchPolicy.defaultTarget(GroupMatches(emptyList(), close, close, null)))
        assertEquals(TrackLocallyTarget.OnItsOwn, TrackLocallyBatchPolicy.defaultTarget(null))
        // one usable group beside a rejected one is still not chosen for the user
        val mixed = listOf(choice("g1"), choice("g2", rejected = true))
        assertEquals(TrackLocallyTarget.OnItsOwn, TrackLocallyBatchPolicy.defaultTarget(GroupMatches(mixed, emptyList(), mixed, null)))
    }

    @Test
    fun `Track all runs rows that are ready or waiting, never finished or still matching rows`() {
        assertTrue(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.OnItsOwn)))
        assertTrue(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.ChooseGroup, TrackLocallyResult.NEEDS_GROUP)))
        assertTrue(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.FAILED)))
        assertFalse(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.TRACKED)))
        assertFalse(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.Group(choice("g1")), TrackLocallyResult.ADDED)))
        assertFalse(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.OnItsOwn, matching = true)))
    }

    @Test
    fun `Track all is offered only while a row would be added or tracked`() {
        assertTrue(TrackLocallyBatchPolicy.canTrack(listOf(row(TrackLocallyTarget.OnItsOwn))))
        assertFalse(TrackLocallyBatchPolicy.canTrack(listOf(row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.TRACKED))))
        assertFalse(TrackLocallyBatchPolicy.canTrack(listOf(row(TrackLocallyTarget.Skip), row(TrackLocallyTarget.ChooseGroup))))
        assertFalse(TrackLocallyBatchPolicy.canTrack(listOf(row(TrackLocallyTarget.OnItsOwn, matching = true))))
    }

    @Test
    fun `leaving asks only while something is set up and nothing has run`() {
        val pending = listOf(row(TrackLocallyTarget.OnItsOwn))
        assertTrue(TrackLocallyBatchPolicy.shouldConfirmLeave(pending, ranOnce = false))
        assertFalse(TrackLocallyBatchPolicy.shouldConfirmLeave(pending, ranOnce = true))
        assertFalse(TrackLocallyBatchPolicy.shouldConfirmLeave(listOf(row(TrackLocallyTarget.Skip)), ranOnce = false))
        assertFalse(TrackLocallyBatchPolicy.shouldConfirmLeave(listOf(row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.TRACKED)), ranOnce = false))
    }
}
