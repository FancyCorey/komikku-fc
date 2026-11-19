package eu.kanade.tachiyomi.ui.manga.track

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.SyncLocalTrackingFromExternal
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class StartLocalTrackingTest {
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
