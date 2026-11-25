package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.SyncLocalTrackingFromExternal
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import exh.recs.matching.ConfirmedMangaGroupTargets
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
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
        var failSibling = false

        val start = StartLocalTracking(
            localTrackerRepository = repository,
            sourcePreferences = mockk<SourcePreferences>().also {
                every { it.confirmedTrackedVersionLocalTrackingPropagationEnabled().get() } returns propagationEnabled
            },
            confirmedMangaGroupTargets = targets,
            confirmedGroupLocalTrackingPropagator = mockk(),
            getHistory = mockk<GetHistory>().also { coEvery { it.await(any()) } returns emptyList() },
            getChaptersByMangaId = mockk<GetChaptersByMangaId>().also { coEvery { it.await(any()) } returns emptyList() },
            getTracks = mockk<GetTracks>().also { coEvery { it.await(any<Long>()) } returns emptyList() },
            trackerManager = mockk<TrackerManager>().also { every { it.loggedInTrackers() } returns emptyList() },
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
        )

        init {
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
