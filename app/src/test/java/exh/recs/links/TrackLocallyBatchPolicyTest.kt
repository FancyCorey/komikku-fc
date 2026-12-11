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
            coEvery { action.resume(saved, loadChapters = true, canShareLocked = any(), forLocalTracking = true) } returns GroupJoinResult.Added(saved.entryId, true)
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
            assertEquals(1, TrackLocallyBatchPolicy.remainingWork(f.model.state.value.rows))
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
            assertEquals(0, TrackLocallyBatchPolicy.remainingWork(f.model.state.value.rows))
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
    fun staleSavedJoinRequiresAnExplicitChoiceAfterTheLastGroupIsGone() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = SavedJoinFixture()
            coEvery { f.action.resume(f.saved, loadChapters = true, canShareLocked = any(), forLocalTracking = true) } returnsMany listOf(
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
            assertNull(row.existingGroup)
            assertNull(row.matches)
            assertEquals(TrackLocallyTarget.ChooseGroup, row.target)
            assertEquals(TrackLocallyResult.NEEDS_GROUP, row.result)
            assertFalse(TrackLocallyBatchPolicy.runnable(row))
            assertFalse(f.model.state.value.canTrack)

            f.model.trackAll()
            advanceUntilIdle()
            assertEquals(row, f.model.state.value.rows.single())
            assertNull(f.model.state.value.statusForManga)
            coVerify(exactly = 0) { f.start.completeBatchSetup(any(), any(), any(), any()) }
            coVerify(exactly = 0) { f.start.resumeStart(any(), any()) }
            coVerify(exactly = 0) { f.action.keepOnItsOwn(any(), any()) }

            coEvery { f.action.keepOnItsOwn(f.manga, any()) } returns true
            coEvery { f.start.resumeStart(f.manga, match { it.status == LocalTrackedWorkStatus.ON_HOLD }) } returns true
            f.model.setTarget(0, TrackLocallyTarget.OnItsOwn)
            assertTrue(f.model.state.value.canTrack)
            f.model.trackAll()
            advanceUntilIdle()
            assertEquals(f.manga, f.model.state.value.statusForManga)
            f.model.chooseStatus(LocalTrackedWorkStatus.ON_HOLD)
            advanceUntilIdle()
            assertEquals(TrackLocallyResult.TRACKED, f.model.state.value.rows.single().result)
            coVerify(exactly = 1) { f.start.resumeStart(f.manga, match { it.status == LocalTrackedWorkStatus.ON_HOLD }) }
            coVerify(exactly = 1) { f.action.save(f.manga, f.group.groupId) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun choice(id: String, rejected: Boolean = false) = GroupChoice(id, id, listOf(id), 2, null, null, rejected)

    private fun row(target: TrackLocallyTarget, result: TrackLocallyResult? = null, matching: Boolean = false) =
        TrackLocallyRow(Manga.create(), "Source", matching = matching, target = target, result = result)

    @Test
    fun `refresh requires a new choice when a kept group now includes other saved groups`() {
        val original = choice("kept")
        val expanded = original.copy(
            overlapMembers = mapOf(
                "kept" to setOf(tachiyomi.domain.taste.model.CrossSourceRecordKey(1, "/one")),
                "other" to setOf(tachiyomi.domain.taste.model.CrossSourceRecordKey(2, "/two")),
            ),
        )
        val matches = GroupMatches(listOf(expanded), emptyList(), listOf(expanded), "kept")
        val refreshed = TrackLocallyBatchPolicy.resolved(row(TrackLocallyTarget.Group(original)), null, matches, false)
        assertEquals(TrackLocallyTarget.ChooseGroup, refreshed.target)
        val accepted = TrackLocallyBatchPolicy.resolved(row(TrackLocallyTarget.Group(expanded)), null, matches, false)
        assertEquals(TrackLocallyTarget.Group(expanded), accepted.target)
    }

    private class VisitFixture {
        val mangas = List(4) { index -> Manga.create().copy(id = index.toLong() + 1, source = 2, url = "/row-$index") }
        val finder = mockk<GroupMatchFinder>()
        val tracker = mockk<LocalTrackerRepository>()
        val start = mockk<StartLocalTracking>()
        val action = mockk<GroupJoinAction>()
        private val get = mockk<GetManga>()
        private val preferences = mockk<SourcePreferences>()

        init {
            coEvery { get.await(any<Long>()) } answers { mangas.single { it.id == firstArg<Long>() } }
            coEvery { tracker.getWorkIdBySourceUrl(any(), any()) } returns null
            every { preferences.automaticLocalTrackingStatusInferenceEnabled().get() } returns true
            coEvery { start.inferStatus(any()) } returns LocalTrackedWorkStatus.READING
        }

        fun session(vararg groups: GroupChoice): GroupMatchFinder.Session {
            val matches = GroupMatches(groups.toList(), emptyList(), groups.toList(), groups.singleOrNull()?.groupId)
            return mockk<GroupMatchFinder.Session> {
                every { groupOf(any()) } returns null
                coEvery { find(any()) } returns matches
            }
        }

        fun model() = TrackLocallyBatchScreenModel(
            mangas.map { it.id },
            get,
            mockk(relaxed = true),
            tracker,
            preferences,
            finder = lazy { finder },
            joinAction = lazy { action },
            startLocalTracking = lazy { start },
        )
    }

    @Test
    fun rejectedGroupRemainsUnresolvedWhenAnotherRowRefreshesTheBatch() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = VisitFixture()
            val tracked = f.mangas.first()
            val group = choice("rejected")
            coEvery { f.finder.session() } returns f.session(group, choice("other"))
            coEvery { f.tracker.getWorkIdBySourceUrl(tracked.source, tracked.url) } returns "existing"
            coEvery { f.action.save(tracked, group.groupId) } returns GroupJoinResult.Rejected
            coEvery { f.start.resumeStart(f.mangas[1], any()) } returns true
            val model = f.model()
            advanceUntilIdle()
            model.setTarget(0, TrackLocallyTarget.Group(group))
            model.setTarget(1, TrackLocallyTarget.OnItsOwn, keepSeparate = false)
            model.trackAll()
            advanceUntilIdle()

            coVerify(exactly = 2) { f.finder.session() }
            val row = model.state.value.rows.single { it.manga.id == tracked.id }
            assertEquals(TrackLocallyTarget.ChooseGroup, row.target)
            assertEquals(TrackLocallyResult.NEEDS_GROUP, row.result)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun newlyTrackedTitlesKeepTheirBatchResultAfterRefreshing() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = VisitFixture()
            val newManga = f.mangas.first()
            val alreadyTracked = f.mangas[1]
            var saved = false
            coEvery { f.finder.session() } returns f.session()
            coEvery { f.tracker.getWorkIdBySourceUrl(newManga.source, newManga.url) } answers { if (saved) "new-work" else null }
            coEvery { f.tracker.getWorkIdBySourceUrl(alreadyTracked.source, alreadyTracked.url) } returns "existing-work"
            coEvery { f.start.resumeStart(any(), any()) } answers {
                if (firstArg<Manga>() == newManga) saved = true
                true
            }
            val model = f.model()
            advanceUntilIdle()

            model.trackAll()
            advanceUntilIdle()

            val rows = model.state.value.rows.associateBy { it.manga.id }
            val newRow = rows.getValue(newManga.id)
            val existingRow = rows.getValue(alreadyTracked.id)
            assertTrue(saved)
            assertEquals(TrackLocallyResult.TRACKED, newRow.result)
            assertEquals(false, newRow.trackedBeforeBatch)
            assertEquals(true, existingRow.trackedBeforeBatch)
            assertTrue(TrackLocallyBatchPolicy.editable(newRow, running = false))
            assertFalse(TrackLocallyBatchPolicy.runnable(newRow))
            coVerify(exactly = 0) { f.start.resumeStart(alreadyTracked, any()) }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `review without merging keeps selections and duplicate navigation is refused`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = VisitFixture()
            val kept = choice("kept")
            val other = choice("other")
            val session = f.session(kept, other)
            coEvery { f.finder.session() } returns session
            val model = f.model()
            advanceUntilIdle()
            model.setTarget(1, TrackLocallyTarget.Group(other))
            model.setTarget(2, TrackLocallyTarget.OnItsOwn)
            model.setTarget(3, TrackLocallyTarget.Skip)
            val before = model.state.value.rows

            assertTrue(model.prepareGroupReview(f.mangas.first().id))
            assertFalse(model.prepareGroupReview(f.mangas[1].id))
            assertNull(model.prepareOtherVersions(f.mangas[1].id))
            model.refreshAfterVisit()
            model.refreshAfterVisit()
            advanceUntilIdle()
            assertEquals(before, model.state.value.rows)
            coVerify(exactly = 2) { f.finder.session() }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `matcher return refreshes sibling choices and keeps an edit made during a suspended lookup`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = VisitFixture()
            val kept = choice("kept")
            val absorbed = choice("absorbed")
            val after = kept.copy(versionCount = 4)
            val initial = f.session(kept, absorbed)
            val refreshed = f.session(after)
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            coEvery { refreshed.find(f.mangas[1]) } coAnswers {
                started.complete(Unit)
                release.await()
                GroupMatches(listOf(after), emptyList(), listOf(after), after.groupId)
            }
            coEvery { f.finder.session() } returnsMany listOf(initial, refreshed)
            val model = f.model()
            advanceUntilIdle()
            model.setTarget(1, TrackLocallyTarget.Group(kept))
            model.setTarget(2, TrackLocallyTarget.Group(absorbed))
            model.setTarget(3, TrackLocallyTarget.Group(kept))

            assertEquals(LocalTrackedWorkStatus.READING, model.prepareOtherVersions(f.mangas.first().id))
            model.refreshAfterVisit()
            advanceUntilIdle()
            assertTrue(started.isCompleted)
            assertFalse(model.state.value.canTrack)
            assertFalse(model.prepareGroupReview(f.mangas[1].id))
            model.setTarget(1, TrackLocallyTarget.Skip)
            release.complete(Unit)
            advanceUntilIdle()

            val rows = model.state.value.rows
            assertFalse(model.state.value.refreshingGroups)
            assertEquals(TrackLocallyTarget.Skip, rows[1].target)
            assertEquals(TrackLocallyTarget.ChooseGroup, rows[2].target)
            assertEquals(TrackLocallyResult.NEEDS_GROUP, rows[2].result)
            assertTrue(rows[2].groupChanged)
            assertEquals(listOf(after), rows[2].matches?.all)
            assertEquals(TrackLocallyTarget.Group(after), rows[3].target)
            coVerify(exactly = 2) { f.finder.session() }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `Track all refreshes sibling metadata once and retains pending setup and skipped outcomes`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val f = VisitFixture()
            val kept = choice("kept")
            val other = choice("other")
            val after = kept.copy(versionCount = 3)
            val joined = f.mangas.first()
            val link = CrossSourceMangaLink(joined.source, joined.url, kept.groupId, "Joined", 1, 1)
            val saved = GroupJoinResult.Saved(link, "undo", setOf(link))
            val latest = f.session(after, other)
            every { latest.groupOf(joined) } returns after
            coEvery { f.finder.session() } returnsMany listOf(f.session(kept, other), latest)
            coEvery { f.action.save(joined, kept.groupId) } returns saved
            coEvery { f.action.resume(saved, loadChapters = true, canShareLocked = any(), forLocalTracking = true) } returns GroupJoinResult.Added(saved.entryId, false)
            val failed = f.mangas[3]
            coEvery { f.action.keepOnItsOwn(failed, any()) } returns true
            var savedWork: String? = null
            coEvery { f.tracker.getWorkIdBySourceUrl(failed.source, failed.url) } answers { savedWork }
            coEvery { f.start.resumeStart(failed, any()) } coAnswers {
                savedWork = "partially-saved"
                error("progress replay failed")
            }
            val model = f.model()
            advanceUntilIdle()
            model.setTarget(0, TrackLocallyTarget.Group(kept))
            model.setTarget(2, TrackLocallyTarget.Skip)
            model.setTarget(3, TrackLocallyTarget.OnItsOwn)
            model.trackAll()
            advanceUntilIdle()

            val rows = f.mangas.map { manga -> model.state.value.rows.single { it.manga.id == manga.id } }
            assertEquals(TrackLocallyResult.SETUP_INCOMPLETE, rows[0].result)
            assertEquals(saved, rows[0].pendingSetup?.saved)
            assertEquals(after, rows[0].existingGroup)
            assertEquals(TrackLocallyResult.NEEDS_GROUP, rows[1].result)
            assertEquals(setOf(after, other), rows[1].matches?.all?.toSet())
            assertEquals(TrackLocallyResult.SKIPPED, rows[2].result)
            assertEquals(TrackLocallyResult.SETUP_INCOMPLETE, rows[3].result)
            val pending = requireNotNull(rows[3].pendingStart)
            assertEquals(LocalTrackedWorkStatus.READING, pending.status)
            assertFalse(model.state.value.canTrack)
            coVerify(exactly = 2) { f.finder.session() }

            coEvery { f.start.resumeStart(failed, pending) } returns true
            model.retrySetup(model.state.value.rows.indexOfFirst { it.manga.id == failed.id })
            advanceUntilIdle()
            val recovered = f.mangas.map { manga -> model.state.value.rows.single { it.manga.id == manga.id } }
            assertEquals(TrackLocallyResult.TRACKED, recovered[3].result)
            assertNull(recovered[3].pendingStart)
            assertEquals(rows.take(3), recovered.take(3))
            coVerify(exactly = 1) { f.action.keepOnItsOwn(failed, any()) }
            coVerify(exactly = 1) { f.action.save(joined, kept.groupId) }
        } finally {
            Dispatchers.resetMain()
        }
    }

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
            val start = mockk<StartLocalTracking>()
            coEvery { start.resumeStart(any(), any()) } returns true
            val action = mockk<GroupJoinAction>()
            coEvery { action.keepOnItsOwn(second, preferences) } returns true
            val model = TrackLocallyBatchScreenModel(
                listOf(1L, 2L),
                get,
                mockk(relaxed = true),
                tracker,
                preferences,
                finder = lazy { finder },
                joinAction = lazy { action },
                startLocalTracking = lazy { start },
            )

            advanceUntilIdle()
            model.setTarget(1, TrackLocallyTarget.OnItsOwn)
            model.trackAll()
            advanceUntilIdle()
            assertEquals(first, model.state.value.statusForManga)
            model.setTarget(1, TrackLocallyTarget.Skip)
            assertEquals(TrackLocallyTarget.OnItsOwn, model.state.value.rows[1].target)
            coVerify(exactly = 0) { start.resumeStart(any(), any()) }
            model.chooseStatus(LocalTrackedWorkStatus.ON_HOLD)
            advanceUntilIdle()
            assertEquals(second, model.state.value.statusForManga)
            model.chooseStatus(null)
            advanceUntilIdle()

            coVerify(exactly = 1) { start.resumeStart(first, match { it.status == LocalTrackedWorkStatus.ON_HOLD }) }
            coVerify(exactly = 0) { start.inferStatus(any()) }
            coVerify(exactly = 0) { start.resumeStart(second, any()) }
            coVerify(exactly = 0) { action.keepOnItsOwn(any(), any()) }
            model.trackAll()
            advanceUntilIdle()
            assertEquals(second, model.state.value.statusForManga)
            model.chooseStatus(LocalTrackedWorkStatus.PLANNED)
            advanceUntilIdle()
            coVerify(exactly = 1) { start.resumeStart(first, any()) }
            coVerify(exactly = 1) { action.keepOnItsOwn(second, preferences) }
            coVerify(exactly = 1) { start.resumeStart(second, match { it.status == LocalTrackedWorkStatus.PLANNED }) }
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
        assertTrue(TrackLocallyBatchPolicy.runnable(row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.NEEDS_STATUS)))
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
    fun `exit counts only rows that still need tracking or recovery`() {
        val skipped = row(TrackLocallyTarget.Skip)
        val tracked = row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.TRACKED)
        val added = row(TrackLocallyTarget.Group(choice("g")), TrackLocallyResult.ADDED)
        assertEquals(0, TrackLocallyBatchPolicy.remainingWork(listOf(skipped, tracked, added)))
        assertEquals(0, TrackLocallyBatchPolicy.remainingWork(listOf(skipped, skipped.copy(result = TrackLocallyResult.SKIPPED))))

        val unfinished = listOf(
            row(TrackLocallyTarget.OnItsOwn),
            row(TrackLocallyTarget.ChooseGroup, TrackLocallyResult.NEEDS_GROUP),
            row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.FAILED),
            row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.SETUP_INCOMPLETE),
        )
        assertEquals(4, TrackLocallyBatchPolicy.remainingWork(listOf(skipped, tracked, added) + unfinished))
    }

    @Test
    fun ungroupedRowsComeFirstWhileEachSectionKeepsSelectionOrder() {
        val firstGrouped = row(TrackLocallyTarget.OnItsOwn).copy(
            manga = Manga.create().copy(id = 10),
            existingGroup = choice("g"),
        )
        val firstUngrouped = row(TrackLocallyTarget.OnItsOwn).copy(manga = Manga.create().copy(id = 20))
        val secondGrouped = firstGrouped.copy(manga = Manga.create().copy(id = 30))
        val secondUngrouped = firstUngrouped.copy(manga = Manga.create().copy(id = 40))

        val ordered = TrackLocallyBatchPolicy.orderedRows(
            listOf(firstGrouped, firstUngrouped, secondGrouped, secondUngrouped),
            listOf(10, 20, 30, 40),
        )

        assertEquals(listOf(20L, 40L, 10L, 30L), ordered.map { it.manga.id })
    }

    @Test
    fun previouslyTrackedStandaloneCanBeGroupedButCannotBeTrackedAgain() {
        val group = choice("g")
        val tracked = row(TrackLocallyTarget.OnItsOwn, TrackLocallyResult.TRACKED).copy(
            trackedBeforeBatch = true,
            matches = GroupMatches(listOf(group), emptyList(), listOf(group), group.groupId),
        )

        assertFalse(TrackLocallyBatchPolicy.runnable(tracked))
        assertTrue(TrackLocallyBatchPolicy.canFindGroup(tracked, busy = false))
        assertFalse(TrackLocallyBatchPolicy.canFindGroup(tracked, busy = true))
        assertTrue(TrackLocallyBatchPolicy.editable(tracked, running = false))
        assertFalse(TrackLocallyBatchPolicy.editable(tracked, running = true))
    }

    @Test
    fun failedTrackingLookupDoesNotOfferAnUnverifiedTrackAction() {
        val unresolved = row(TrackLocallyTarget.OnItsOwn).copy(trackingUnavailable = true)

        assertFalse(TrackLocallyBatchPolicy.runnable(unresolved))
        assertFalse(TrackLocallyBatchPolicy.editable(unresolved, running = false))
        assertFalse(TrackLocallyBatchPolicy.canTrack(listOf(unresolved)))
    }
}
