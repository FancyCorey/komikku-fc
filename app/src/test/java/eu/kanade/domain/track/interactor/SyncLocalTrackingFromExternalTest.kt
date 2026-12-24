package eu.kanade.domain.track.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.data.track.Tracker
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.tracker.model.LocalTrackedWork
import tachiyomi.domain.tracker.model.LocalTrackedWorkSourceConfirmation
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

class SyncLocalTrackingFromExternalTest {
    @Test
    fun trackerRefreshDoesNotRestoreAnExplicitlyRemovedVersion() = runTest {
        val manga = manga(1L, 2L, "/removed")
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns null
        coEvery { repository.isLocalTrackingExcluded(manga.source, manga.url) } returns true
        val mangaRepository = mockk<MangaRepository>()
        coEvery { mangaRepository.getMangaById(manga.id) } returns manga
        val links = mockk<GetCrossSourceMangaLinks>()
        val sync = SyncLocalTrackingFromExternal(
            localTrackerRepository = repository,
            mangaRepository = mangaRepository,
            getChaptersByMangaId = mockk(),
            trackPreferences = TrackPreferences(FakePreferenceStore()).apply {
                autoSyncLocalTrackingFromTrackers().set(true)
            },
            sourcePreferences = SourcePreferences(FakePreferenceStore()).apply {
                confirmedTrackedVersionLocalTrackingPropagationEnabled().set(true)
            },
            getCrossSourceMangaLinks = links,
            identityAuthorizationResolver = mockk(),
        )

        sync.sync(track(manga, 7.0))

        coVerify(exactly = 0) { links.awaitBySourceUrl(any(), any()) }
        coVerify(exactly = 0) { repository.upsertSource(any()) }
        coVerify(exactly = 0) { repository.upsertWork(any()) }
    }

    @Test
    fun batchImportUsesOnlyTheSavedWorkAndLeavesStatusAlone() = runTest {
        val manga = manga(1L, 2L, "/track")
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val mangaRepository = mockk<MangaRepository>()
        val chapters = mockk<GetChaptersByMangaId>()
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoSyncLocalTrackingFromTrackers().set(true)
        }
        val sync = SyncLocalTrackingFromExternal(
            localTrackerRepository = repository,
            mangaRepository = mangaRepository,
            getChaptersByMangaId = chapters,
            trackPreferences = preferences,
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
            getCrossSourceMangaLinks = mockk(),
            identityAuthorizationResolver = mockk(),
        )
        val track = track(manga, 7.0)
        coEvery { mangaRepository.getMangaById(manga.id) } returns manga
        coEvery { chapters.await(manga.id) } returns emptyList()
        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns "different"
        assertFalse(sync.syncForBatch(track, "saved") { true })
        assertFalse(sync.syncForBatch(track, "different") { false })

        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns "saved"
        assertTrue(sync.syncForBatch(track, "saved") { true })
        coVerify(exactly = 1) { repository.recordPendingProgress("saved", manga.source, 7.0, any(), any()) }
        coVerify(exactly = 0) { repository.recordPendingProgress("different", any(), any(), any(), any()) }
        coVerify(exactly = 0) { repository.upsertWork(any()) }
    }

    @Test
    fun `external completion advances a non-terminal local work without overwriting manual terminal choices`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val mangaRepository = mockk<MangaRepository>()
        val chapters = mockk<GetChaptersByMangaId>()
        val links = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoSyncLocalTrackingFromTrackers().set(true)
        }
        val manga = manga(1L, 1L, "/tracker")
        val work = LocalTrackedWork(
            id = "local-work",
            title = manga.title,
            normalizedTitle = manga.title.lowercase(),
            status = LocalTrackedWorkStatus.READING,
            lastChapterSource = null,
            lastChapterNumber = null,
            lastChapterUrl = null,
            lastChapterLabel = null,
            lastProgressAt = null,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val tracker = mockk<Tracker>()
        every { tracker.getCompletionStatus() } returns 3L
        every { tracker.getReadingStatus() } returns 1L
        coEvery { mangaRepository.getMangaById(manga.id) } returns manga
        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns work.id
        coEvery { repository.getWork(work.id) } returns work
        coEvery { chapters.await(manga.id) } returns emptyList()

        val replay = mockk<RecordLocalTrackedChapterProgress>(relaxed = true)
        val sync = SyncLocalTrackingFromExternal(
            localTrackerRepository = repository,
            mangaRepository = mangaRepository,
            getChaptersByMangaId = chapters,
            trackPreferences = preferences,
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
            recordLocalTrackedChapterProgress = replay,
            getCrossSourceMangaLinks = links,
            identityAuthorizationResolver = identityResolver,
        )
        val remote = Track(
            id = 1L,
            mangaId = manga.id,
            trackerId = 10L,
            remoteId = 20L,
            libraryId = null,
            title = manga.title,
            lastChapterRead = 0.0,
            totalChapters = 0L,
            status = 3L,
            score = 0.0,
            remoteUrl = "https://tracker.example/manga",
            startDate = 0L,
            finishDate = 0L,
            private = false,
        )

        preferences.autoSyncProgressFromTrackers.set(false)
        preferences.autoSyncLocalTrackingFromTrackers().set(false)
        sync.syncStatus(remote, tracker)
        preferences.autoSyncLocalTrackingFromTrackers().set(true)
        for (status in LocalTrackedWorkStatus.entries) {
            coEvery { repository.getWork(work.id) } returns work.copy(status = status)
            sync.syncStatus(remote.copy(finishDate = 123L), tracker)
        }
        coVerify(exactly = 2) {
            repository.upsertWork(match { it.status == LocalTrackedWorkStatus.COMPLETED && it.finishDate == 123L })
        }
        coVerify(exactly = 2) { repository.upsertWork(any()) }
        coVerify(exactly = 0) { chapters.await(any()) }
        coVerify(exactly = 0) { replay.synchronize(any()) }
        coEvery { repository.getWork(work.id) } returns work

        assertTrue(sync.importForBatch(remote, work.id, tracker) { true })
        coVerify(exactly = 1) { repository.recordPendingProgress(work.id, manga.source, 0.0, any(), any()) }
        coVerify(exactly = 0) { replay.synchronize(any()) }
        sync.sync(remote, tracker)
        coVerify(exactly = 1) { replay.synchronize(setOf(work.id)) }

        coVerify {
            repository.upsertWork(match { it.id == work.id && it.status == LocalTrackedWorkStatus.COMPLETED })
            repository.recordPendingProgress(
                workId = work.id,
                source = manga.source,
                chapterNumber = 0.0,
                chapterLabel = "Chapter 0.0",
                progressAt = any(),
            )
        }
    }

    @Test
    fun `unavailable chapter rows use the monotonic pending progress boundary`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val mangaRepository = mockk<MangaRepository>()
        val chapters = mockk<GetChaptersByMangaId>()
        val links = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoSyncLocalTrackingFromTrackers().set(true)
        }
        val manga = manga(1L, 1L, "/tracker")
        val work = LocalTrackedWork(
            id = "local-work",
            title = manga.title,
            normalizedTitle = manga.title.lowercase(),
            status = LocalTrackedWorkStatus.READING,
            lastChapterSource = manga.source,
            lastChapterNumber = 12.0,
            lastChapterUrl = "/tracker/ch-12",
            lastChapterLabel = "Chapter 12",
            lastProgressAt = 20L,
            createdAt = 1L,
            updatedAt = 20L,
        )
        coEvery { mangaRepository.getMangaById(manga.id) } returns manga
        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns work.id
        coEvery { repository.getWork(work.id) } returns work
        coEvery { chapters.await(manga.id) } returns emptyList()

        SyncLocalTrackingFromExternal(
            localTrackerRepository = repository,
            mangaRepository = mangaRepository,
            getChaptersByMangaId = chapters,
            trackPreferences = preferences,
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
            getCrossSourceMangaLinks = links,
            identityAuthorizationResolver = identityResolver,
        ).sync(track(manga, 3.0))

        coVerify {
            repository.recordPendingProgress(
                workId = work.id,
                source = manga.source,
                chapterNumber = 3.0,
                chapterLabel = "Chapter 3.0",
                progressAt = any(),
            )
        }
        coVerify(exactly = 0) { repository.upsertWork(match { it.lastChapterUrl == null }) }
    }

    @Test
    fun `refresh attaches confirmed tracker source to existing local work`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val mangaRepository = mockk<MangaRepository>()
        val chapters = mockk<GetChaptersByMangaId>()
        val links = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        val chapterReadSync = mockk<RecordLocalTrackedChapterProgress>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoSyncLocalTrackingFromTrackers().set(true)
        }
        val manga = manga(1L, 1L, "/tracker")
        val sibling = manga(2L, 2L, "/local")
        val work = LocalTrackedWork(
            id = "local-work",
            title = sibling.title,
            normalizedTitle = sibling.title.lowercase(),
            status = LocalTrackedWorkStatus.READING,
            lastChapterSource = 2L,
            lastChapterNumber = 4.0,
            lastChapterUrl = "/local/ch-4",
            lastChapterLabel = "Chapter 4",
            lastProgressAt = 10L,
            createdAt = 1L,
            updatedAt = 10L,
        )
        val chapter = Chapter.create().copy(
            id = 11L,
            mangaId = manga.id,
            url = "/tracker/ch-7",
            name = "Chapter 7",
            chapterNumber = 7.0,
        )
        val originLink = CrossSourceMangaLink(1L, "/tracker", "group", manga.title, 1L, 1L)
        val siblingLink = CrossSourceMangaLink(2L, "/local", "group", sibling.title, 1L, 1L)

        coEvery { mangaRepository.getMangaById(manga.id) } returns manga
        coEvery { repository.getWorkIdBySourceUrl(1L, "/tracker") } returns null
        coEvery { repository.getWorkIdBySourceUrl(2L, "/local") } returns work.id
        coEvery { repository.getWork(work.id) } returns work
        coEvery { links.awaitBySourceUrl(1L, "/tracker") } returns originLink
        coEvery { links.awaitByGroupId("group") } returns listOf(originLink, siblingLink)
        coEvery { identityResolver.confirmedGroupMembers(1L, "/tracker", any()) } returns
            listOf(originLink, siblingLink)
        coEvery { chapters.await(manga.id) } returns listOf(chapter)

        SyncLocalTrackingFromExternal(
            localTrackerRepository = repository,
            mangaRepository = mangaRepository,
            getChaptersByMangaId = chapters,
            trackPreferences = preferences,
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
            recordLocalTrackedChapterProgress = chapterReadSync,
            getCrossSourceMangaLinks = links,
            identityAuthorizationResolver = identityResolver,
        ).sync(
            Track(
                id = 1L,
                mangaId = manga.id,
                trackerId = 10L,
                remoteId = 20L,
                libraryId = null,
                title = manga.title,
                lastChapterRead = 7.0,
                totalChapters = 7L,
                status = 1L,
                score = 0.0,
                remoteUrl = "https://tracker.example/manga",
                startDate = 0L,
                finishDate = 0L,
                private = false,
            ),
        )

        coVerify {
            repository.upsertSource(
                match {
                    it.workId == work.id &&
                        it.source == manga.source &&
                        it.url == manga.url &&
                        it.confirmation == LocalTrackedWorkSourceConfirmation.USER_CONFIRMED
                },
            )
            repository.recordSourceProgress(
                match { it.workId == work.id && it.source == manga.source && it.chapterNumber == 7.0 },
            )
            chapterReadSync.synchronize(setOf(work.id))
        }
    }

    @Test
    fun `refresh maps tracker position when a source begins at a later chapter number`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val mangaRepository = mockk<MangaRepository>()
        val chapters = mockk<GetChaptersByMangaId>()
        val links = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>()
        val chapterReadSync = mockk<RecordLocalTrackedChapterProgress>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.autoSyncLocalTrackingFromTrackers().set(true)
        }
        val manga = manga(1L, 1L, "/tracker")
        val work = LocalTrackedWork(
            id = "local-work",
            title = manga.title,
            normalizedTitle = manga.title.lowercase(),
            status = LocalTrackedWorkStatus.READING,
            lastChapterSource = null,
            lastChapterNumber = null,
            lastChapterUrl = null,
            lastChapterLabel = null,
            lastProgressAt = null,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val sourceChapters = (8L..11L).map { number ->
            Chapter.create().copy(
                id = number,
                mangaId = manga.id,
                url = "/tracker/ch-$number",
                name = "Chapter $number",
                chapterNumber = number.toDouble(),
                sourceOrder = number,
            )
        }
        coEvery { mangaRepository.getMangaById(manga.id) } returns manga
        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns work.id
        coEvery { repository.getWork(work.id) } returns work
        coEvery { chapters.await(manga.id) } returns sourceChapters

        SyncLocalTrackingFromExternal(
            localTrackerRepository = repository,
            mangaRepository = mangaRepository,
            getChaptersByMangaId = chapters,
            trackPreferences = preferences,
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
            recordLocalTrackedChapterProgress = chapterReadSync,
            getCrossSourceMangaLinks = links,
            identityAuthorizationResolver = identityResolver,
        ).sync(
            Track(
                id = 1L,
                mangaId = manga.id,
                trackerId = 10L,
                remoteId = 20L,
                libraryId = null,
                title = manga.title,
                lastChapterRead = 3.0,
                totalChapters = 0L,
                status = 1L,
                score = 0.0,
                remoteUrl = "https://tracker.example/manga",
                startDate = 0L,
                finishDate = 0L,
                private = false,
            ),
        )

        coVerify {
            repository.recordProgress(
                workId = work.id,
                source = manga.source,
                chapterNumber = 10.0,
                chapterUrl = "/tracker/ch-10",
                chapterLabel = "Chapter 10",
                progressAt = any(),
            )
            repository.recordSourceProgress(
                match { it.workId == work.id && it.chapterNumber == 10.0 && it.chapterUrl == "/tracker/ch-10" },
            )
            chapterReadSync.synchronize(setOf(work.id))
        }
    }

    @Test
    fun `refresh keeps offset progress pending when reading-order matching is disabled`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val mangaRepository = mockk<MangaRepository>()
        val chapters = mockk<GetChaptersByMangaId>()
        val links = mockk<GetCrossSourceMangaLinks>(relaxed = true)
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also {
            it.matchTrackerProgressByReadingOrder().set(false)
        }
        val manga = manga(1L, 1L, "/tracker")
        val work = LocalTrackedWork(
            id = "local-work",
            title = manga.title,
            normalizedTitle = manga.title.lowercase(),
            status = LocalTrackedWorkStatus.READING,
            lastChapterSource = null,
            lastChapterNumber = null,
            lastChapterUrl = null,
            lastChapterLabel = null,
            lastProgressAt = null,
            createdAt = 1L,
            updatedAt = 1L,
        )
        coEvery { mangaRepository.getMangaById(manga.id) } returns manga
        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns work.id
        coEvery { repository.getWork(work.id) } returns work
        coEvery { chapters.await(manga.id) } returns (8L..11L).map { number ->
            Chapter.create().copy(
                id = number,
                mangaId = manga.id,
                url = "/tracker/ch-$number",
                name = "Chapter $number",
                chapterNumber = number.toDouble(),
                sourceOrder = number,
            )
        }

        SyncLocalTrackingFromExternal(
            localTrackerRepository = repository,
            mangaRepository = mangaRepository,
            getChaptersByMangaId = chapters,
            trackPreferences = preferences,
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
            getCrossSourceMangaLinks = links,
            identityAuthorizationResolver = identityResolver,
        ).sync(track(manga, 3.0))

        coVerify(exactly = 0) { repository.recordProgress(any(), any(), any(), any(), any(), any()) }
        coVerify {
            repository.recordPendingProgress(
                workId = work.id,
                source = manga.source,
                chapterNumber = 3.0,
                chapterLabel = "Chapter 3.0",
                progressAt = any(),
            )
        }
    }

    @Test
    fun `refresh does not attach a confirmed source when linked-version propagation is disabled`() = runTest {
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        val mangaRepository = mockk<MangaRepository>()
        val chapters = mockk<GetChaptersByMangaId>(relaxed = true)
        val links = mockk<GetCrossSourceMangaLinks>()
        val identityResolver = mockk<CrossSourceIdentityAuthorizationResolver>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore())
        val sourcePreferences = SourcePreferences(FakePreferenceStore()).also {
            it.confirmedTrackedVersionLocalTrackingPropagationEnabled().set(false)
        }
        val manga = manga(1L, 1L, "/tracker")

        coEvery { mangaRepository.getMangaById(manga.id) } returns manga
        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns null

        SyncLocalTrackingFromExternal(
            localTrackerRepository = repository,
            mangaRepository = mangaRepository,
            getChaptersByMangaId = chapters,
            trackPreferences = preferences,
            sourcePreferences = sourcePreferences,
            getCrossSourceMangaLinks = links,
            identityAuthorizationResolver = identityResolver,
        ).sync(track(manga, 5.0))

        coVerify(exactly = 0) { links.awaitBySourceUrl(any(), any()) }
        coVerify(exactly = 0) { repository.upsertSource(any()) }
        coVerify(exactly = 0) { repository.recordProgress(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a tracker sync replays only the work with the imported chapter`() = runTest {
        assertOnlyImportedWorkReplayed(hasChapter = true)
    }

    @Test
    fun `a tracker sync replays only the work with pending progress`() = runTest {
        assertOnlyImportedWorkReplayed(hasChapter = false)
    }

    private suspend fun assertOnlyImportedWorkReplayed(hasChapter: Boolean) {
        val manga = manga(10, 15, "/tracked")
        val workId = "affected-work"
        val repository = mockk<LocalTrackerRepository>(relaxed = true)
        coEvery { repository.getWorkIdBySourceUrl(manga.source, manga.url) } returns workId
        coEvery { repository.getWork(workId) } returns mockk<LocalTrackedWork>()
        val chapter = Chapter.create().copy(mangaId = manga.id, chapterNumber = 7.0, url = "/chapter-7")
        val chapters = mockk<GetChaptersByMangaId>()
        coEvery { chapters.await(manga.id) } returns if (hasChapter) listOf(chapter) else emptyList()
        val mangaRepository = mockk<MangaRepository>()
        coEvery { mangaRepository.getMangaById(manga.id) } returns manga
        val replay = mockk<RecordLocalTrackedChapterProgress>(relaxed = true)
        val preferences = TrackPreferences(FakePreferenceStore()).also { it.autoSyncLocalTrackingFromTrackers().set(true) }

        SyncLocalTrackingFromExternal(
            localTrackerRepository = repository,
            mangaRepository = mangaRepository,
            getChaptersByMangaId = chapters,
            trackPreferences = preferences,
            sourcePreferences = SourcePreferences(FakePreferenceStore()),
            recordLocalTrackedChapterProgress = replay,
            getCrossSourceMangaLinks = mockk(),
            identityAuthorizationResolver = mockk(),
        ).sync(track(manga, 7.0))

        if (hasChapter) {
            coVerify(exactly = 1) { repository.recordProgress(workId, manga.source, 7.0, chapter.url, any(), any()) }
        } else {
            coVerify(exactly = 1) { repository.recordPendingProgress(workId, manga.source, 7.0, any(), any()) }
        }
        coVerify(exactly = 1) { replay.synchronize(setOf(workId)) }
        confirmVerified(replay)
    }

    private fun manga(id: Long, source: Long, url: String) = Manga.create().copy(
        id = id,
        source = source,
        url = url,
        ogTitle = url,
    )

    private fun track(manga: Manga, lastChapterRead: Double) = Track(
        id = 1L,
        mangaId = manga.id,
        trackerId = 10L,
        remoteId = 20L,
        libraryId = null,
        title = manga.title,
        lastChapterRead = lastChapterRead,
        totalChapters = 0L,
        status = 1L,
        score = 0.0,
        remoteUrl = "https://tracker.example/manga",
        startDate = 0L,
        finishDate = 0L,
        private = false,
    )
}
