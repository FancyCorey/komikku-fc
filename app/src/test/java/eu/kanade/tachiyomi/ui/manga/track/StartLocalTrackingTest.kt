package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.SyncLocalTrackingFromExternal
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import exh.recs.matching.ConfirmedGroupJoinSynchronizer
import exh.recs.matching.ConfirmedMangaGroupTargets
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSource
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class StartLocalTrackingTest {
    private class BatchFixture(propagationEnabled: Boolean) {
        val origin = Manga.create().copy(id = 1, source = 1, url = "/origin")
        val sibling = Manga.create().copy(id = 2, source = 2, url = "/sibling")
        val sourceIds = mutableMapOf<Pair<Long, String>, String>()
        val works = mutableMapOf<String, LocalTrackedWork>()
        val repository = mockk<LocalTrackerRepository>()
        val targets = mockk<ConfirmedMangaGroupTargets>()
        val sync = mockk<SyncLocalTrackingFromExternal>(relaxed = true)
        val cached = mockk<GetTracks>()
        val manager = mockk<TrackerManager>()
        val links = mockk<GetCrossSourceMangaLinks>()
        val sharing = mockk<ConfirmedGroupJoinSynchronizer>()
        var failSibling = false

        val start = StartLocalTracking(
            localTrackerRepository = repository,
            sourcePreferences = mockk<SourcePreferences>().also {
                every { it.confirmedTrackedVersionLocalTrackingPropagationEnabled().get() } returns propagationEnabled
            },
            confirmedMangaGroupTargets = targets,
            confirmedGroupLocalTrackingPropagator = mockk(relaxed = true),
            getHistory = mockk<GetHistory>().also { coEvery { it.await(any()) } returns emptyList() },
            getChaptersByMangaId = mockk<GetChaptersByMangaId>().also { coEvery { it.await(any()) } returns emptyList() },
            getTracks = cached,
            trackerManager = manager,
            sourceManager = mockk<SourceManager>(relaxed = true),
            syncLocalTrackingFromExternal = sync,
            batchProgressReplay = { manga, current ->
                if (current()) {
                    sync.synchronizeFor(manga)
                    true
                } else {
                    false
                }
            },
            links = lazy { links },
            groupSync = lazy { sharing },
        )

        init {
            coEvery { sync.synchronizeForCapturedVersions(any(), any()) } coAnswers { arg<suspend () -> Boolean>(1)() }
            coEvery { cached.await(any<Long>()) } returns emptyList()
            every { manager.loggedInTrackers() } returns emptyList()
            coEvery { links.awaitBySourceUrl(origin.source, origin.url) } returns
                CrossSourceMangaLink(origin.source, origin.url, "group", "Group", 1, 1)
            coEvery { sharing.resumeTrackedVersions(any(), any(), any(), any()) } returns
                ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
            coEvery { repository.upsertWork(any()) } answers {
                val work = firstArg<LocalTrackedWork>()
                works[work.id] = work
            }
            coEvery { targets.await(origin) } returns listOf(origin, sibling)
            coEvery { repository.getWorkIdBySourceUrl(any(), any()) } answers { sourceIds[firstArg<Long>() to secondArg<String>()] }
            coEvery { repository.getWork(any()) } answers { works[firstArg<String>()] }
            coEvery { repository.migrateSourceRelationship(any(), null, any()) } answers {
                val work = thirdArg<LocalTrackedWork>()
                val source = firstArg<LocalTrackedWorkSource>()
                works[work.id] = work
                sourceIds[source.source to source.url] = work.id
            }
            coEvery { repository.upsertSource(any()) } answers {
                val source = firstArg<LocalTrackedWorkSource>()
                if (failSibling && source.source == sibling.source) error("sibling write failed")
                sourceIds[source.source to source.url] = source.workId
            }
        }
    }

    @Test
    fun retryAttachesMissingSiblingAndPreservesSavedStatus() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val setup = StartLocalTracking.BatchSetup()
        f.failSibling = true
        val failure = runCatching {
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.ON_HOLD, setup) { true }
        }.exceptionOrNull()
        assertEquals("sibling write failed", failure?.message)
        assertEquals(setup.workId, f.sourceIds[f.origin.source to f.origin.url])
        assertNull(f.sourceIds[f.sibling.source to f.sibling.url])
        coVerify(exactly = 0) { f.sync.synchronizeFor(any()) }

        f.failSibling = false
        assertEquals(
            StartLocalTracking.BatchSetupResult.COMPLETE,
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.READING, setup) { true },
        )
        assertEquals(setup.workId, f.sourceIds[f.sibling.source to f.sibling.url])
        assertEquals(LocalTrackedWorkStatus.ON_HOLD, f.works.values.single().status)
        coVerify(exactly = 1) { f.repository.migrateSourceRelationship(any(), any(), any()) }
        coVerify(exactly = 0) { f.repository.upsertWork(any()) }
        coVerify(exactly = 1) { f.sync.synchronizeFor(f.origin) }
    }

    @Test
    fun standaloneRetryFinishesAfterMappingWasSavedWithoutCreatingASecondWork() = runTest {
        val f = BatchFixture(propagationEnabled = false)
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.ON_HOLD)
        coEvery { f.sync.synchronizeFor(f.origin) } throws IllegalStateException("replay")
        assertEquals("replay", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)
        val savedId = f.sourceIds.getValue(f.origin.source to f.origin.url)
        coEvery { f.sync.synchronizeFor(f.origin) } returns Unit
        assertEquals(true, f.start.resumeStart(f.origin, pending))
        assertEquals(savedId, f.sourceIds.getValue(f.origin.source to f.origin.url))
        assertEquals(LocalTrackedWorkStatus.ON_HOLD, f.works.values.single().status)
        coVerify(exactly = 1) { f.repository.migrateSourceRelationship(any(), null, any()) }
        coVerify(exactly = 2) { f.sync.synchronizeFor(f.origin) }

        f.sourceIds[f.origin.source to f.origin.url] = "replacement"
        assertEquals(false, f.start.resumeStart(f.origin, pending))
        coVerify(exactly = 2) { f.sync.synchronizeFor(f.origin) }
    }

    @Test
    fun standaloneRetryAfterSiblingWriteDoesNotRewriteAnAlreadySavedSource() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.ON_HOLD)
        f.failSibling = true
        assertEquals("sibling write failed", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)
        val id = f.sourceIds.getValue(f.origin.source to f.origin.url)
        f.works[id] = f.works.getValue(id).copy(status = LocalTrackedWorkStatus.COMPLETED)
        f.failSibling = false
        coEvery { f.sync.synchronizeForCapturedVersions(listOf(f.origin, f.sibling), any()) } throws IllegalStateException("reached replay")
        assertEquals("reached replay", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)
        assertEquals(id, f.sourceIds.getValue(f.sibling.source to f.sibling.url))
        assertEquals(LocalTrackedWorkStatus.COMPLETED, f.works.getValue(id).status)
        coVerify(exactly = 1) { f.repository.migrateSourceRelationship(any(), null, any()) }
        coVerify(exactly = 0) { f.repository.upsertWork(any()) }
    }

    @Test
    fun retryOfAnAlreadyMappedSiblingPreservesAnInterveningEditToItsSharedWork() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val setup = StartLocalTracking.BatchSetup()
        assertEquals(
            StartLocalTracking.BatchSetupResult.COMPLETE,
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.PLANNED, setup) { true },
        )
        val id = f.sourceIds.getValue(f.sibling.source to f.sibling.url)
        assertEquals(id, f.sourceIds.getValue(f.origin.source to f.origin.url))

        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.ON_HOLD)
        f.failSibling = true
        assertEquals("sibling write failed", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)
        assertEquals(LocalTrackedWorkStatus.ON_HOLD, f.works.getValue(id).status)
        val edited = f.works.getValue(id).copy(status = LocalTrackedWorkStatus.COMPLETED, finishDate = 77L)
        f.works[id] = edited
        f.failSibling = false
        assertEquals(true, f.start.resumeStart(f.origin, pending))
        assertEquals(edited, f.works.getValue(id))
        coVerify(exactly = 1) { f.repository.upsertWork(any()) }
    }

    @Test
    fun retriesOnlyUnfinishedImportsThenReplaysOnceWithoutOptionalSharing() = runTest {
        val f = BatchFixture(propagationEnabled = false)
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.READING)
        val first = mockk<Track> { every { trackerId } returns 1L }
        val second = mockk<Track> { every { trackerId } returns 2L }
        val a = mockk<Anilist> { every { id } returns 1L }
        val b = mockk<Anilist> { every { id } returns 2L }
        every { f.manager.loggedInTrackers() } returns listOf(a, b)
        coEvery { f.cached.await(f.origin.id) } returns listOf(first, second)
        coEvery { f.sync.importForBatch(first, pending.newWorkId, a, any()) } returns true
        coEvery { f.sync.importForBatch(second, pending.newWorkId, b, any()) } throws IllegalStateException("import")
        assertEquals("import", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)
        coVerify(exactly = 0) { f.sync.synchronizeFor(any()) }

        coEvery { f.sync.importForBatch(second, pending.newWorkId, b, any()) } returns true
        val cancelled = CancellationException("replay cancelled")
        coEvery { f.sync.synchronizeFor(f.origin) } throws cancelled
        assertSame(cancelled, runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull())
        coEvery { f.sync.synchronizeFor(f.origin) } returns Unit
        assertEquals(true, f.start.resumeStart(f.origin, pending))
        coVerify(exactly = 1) { f.sync.importForBatch(first, any(), a, any()) }
        coVerify(exactly = 2) { f.sync.importForBatch(second, any(), b, any()) }
        coVerify(exactly = 2) { f.cached.await(f.origin.id) }
        coVerify(exactly = 2) { f.sync.synchronizeFor(f.origin) }
        coVerify(exactly = 0) { f.links.awaitBySourceUrl(any(), any()) }
    }

    @Test
    fun incompleteFailedAndCancelledSiblingSharingResumeWithoutRepeatingReplay() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val pending = StartLocalTracking.PendingStart(LocalTrackedWorkStatus.ON_HOLD)
        val members = setOf(f.origin.source to f.origin.url, f.sibling.source to f.sibling.url)
        coEvery { f.sharing.resumeTrackedVersions("group", members, pending.sharingProgress, any()) } returns
            ConfirmedGroupJoinSynchronizer.JoinOutcome(false)
        assertEquals("Tracked versions sharing is incomplete", runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull()?.message)

        val failure = IllegalStateException("sharing")
        coEvery { f.sharing.resumeTrackedVersions("group", members, pending.sharingProgress, any()) } throws failure
        assertSame(failure, runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull())
        val cancelled = CancellationException("sharing cancelled")
        coEvery { f.sharing.resumeTrackedVersions("group", members, pending.sharingProgress, any()) } throws cancelled
        assertSame(cancelled, runCatching { f.start.resumeStart(f.origin, pending) }.exceptionOrNull())

        coEvery { f.sharing.resumeTrackedVersions("group", members, pending.sharingProgress, any()) } returns
            ConfirmedGroupJoinSynchronizer.JoinOutcome(true)
        assertEquals(true, f.start.resumeStart(f.origin, pending))
        coVerify(exactly = 1) { f.cached.await(f.origin.id) }
        coVerify(exactly = 1) { f.sync.synchronizeForCapturedVersions(listOf(f.origin, f.sibling), any()) }
        coVerify(exactly = 4) { f.sharing.resumeTrackedVersions("group", members, pending.sharingProgress, any()) }
    }

    @Test
    fun missingGroupIsOptionalForOrdinaryFinishButInvalidatesAMultiVersionRetry() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        coEvery { f.links.awaitBySourceUrl(f.origin.source, f.origin.url) } returns null
        f.start.finish(f.origin, listOf(f.origin, f.sibling))
        assertEquals(false, f.start.resumeStart(f.origin, StartLocalTracking.PendingStart(LocalTrackedWorkStatus.READING)))
        coVerify(exactly = 0) { f.sharing.onMembersJoined(any(), any()) }
        coVerify(exactly = 0) { f.sharing.resumeTrackedVersions(any(), any(), any(), any()) }
    }

    @Test
    fun disabledPropagationLeavesSiblingUntracked() = runTest {
        val f = BatchFixture(propagationEnabled = false)
        assertEquals(
            StartLocalTracking.BatchSetupResult.COMPLETE,
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.PLANNED, StartLocalTracking.BatchSetup()) { true },
        )
        assertNull(f.sourceIds[f.sibling.source to f.sibling.url])
        coVerify(exactly = 0) { f.targets.await(any()) }
        coVerify(exactly = 0) { f.repository.upsertSource(any()) }
    }

    @Test
    fun groupChangeDuringStatusChoiceStopsBeforeLocalWrites() = runTest {
        val f = BatchFixture(propagationEnabled = true)
        val setup = StartLocalTracking.BatchSetup()
        assertEquals(
            StartLocalTracking.BatchSetupResult.NEEDS_STATUS,
            f.start.completeBatchSetup(f.origin, null, setup) { true },
        )
        assertEquals(
            StartLocalTracking.BatchSetupResult.MEMBERSHIP_CHANGED,
            f.start.completeBatchSetup(f.origin, LocalTrackedWorkStatus.READING, setup) { false },
        )
        coVerify(exactly = 0) { f.repository.migrateSourceRelationship(any(), any(), any()) }
        coVerify(exactly = 0) { f.repository.upsertSource(any()) }
    }

    @Test
    fun `starts the work then imports only eligible cached tracks before replay`() = runTest {
        val manga = Manga.create().copy(id = 42, source = 1, url = "/title")
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns null
        val preferences = mockk<SourcePreferences>()
        every { preferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get() } returns false
        val history = mockk<GetHistory>()
        coEvery { history.await(manga.id) } returns emptyList()
        val chapters = mockk<GetChaptersByMangaId>()
        coEvery { chapters.await(manga.id) } returns emptyList()
        val loggedIn = mockk<Anilist>()
        every { loggedIn.id } returns 2L
        val manager = mockk<TrackerManager>()
        every { manager.loggedInTrackers() } returns listOf(loggedIn)
        val eligible = mockk<Track>()
        every { eligible.trackerId } returns 2L
        val loggedOut = mockk<Track>()
        every { loggedOut.trackerId } returns 3L
        val cached = mockk<GetTracks>()
        coEvery { cached.await(manga.id) } returns listOf(loggedOut, eligible)
        val sync = mockk<SyncLocalTrackingFromExternal>(relaxed = true)
        val start = StartLocalTracking(
            localTrackerRepository = repository,
            sourcePreferences = preferences,
            confirmedMangaGroupTargets = mockk(),
            confirmedGroupLocalTrackingPropagator = mockk(),
            getHistory = history,
            getChaptersByMangaId = chapters,
            getTracks = cached,
            trackerManager = manager,
            sourceManager = mockk<SourceManager>(relaxed = true),
            syncLocalTrackingFromExternal = sync,
        )

        start.start(manga, LocalTrackedWorkStatus.ON_HOLD)

        coVerifyOrder {
            repository.upsertWork(match { it.status == LocalTrackedWorkStatus.ON_HOLD })
            sync.sync(eligible, loggedIn)
            sync.synchronizeFor(manga)
        }
        coVerify(exactly = 0) { sync.sync(loggedOut, any()) }
        coVerify(exactly = 0) { loggedIn.refresh(any()) }
    }
}
