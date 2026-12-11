package eu.kanade.domain.track.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.tachiyomi.data.track.Tracker
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.util.FakePreferenceStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository

class ReuseConfirmedGroupTrackerLinkTest {
    private val manga = Manga.create().copy(id = 2L, ogTitle = "Example")
    private val sibling = Manga.create().copy(id = 12L, ogTitle = "Example alternate edition")
    private val saved = Track(1, 12, 3, 4, 5, "Example", 6.0, 10, 1, 0.0, "https://example.test/4", 0, 0, false)
    private val tracks = mockk<TrackRepository> {
        coEvery { getTracksByMangaId(manga.id) } returns emptyList()
        coEvery { getTracksByMangaIds(listOf(sibling.id)) } returns listOf(saved)
    }
    private val titles = mockk<GetManga> { coEvery { await(manga.id) } returns manga }
    private val groups = mockk<ConfirmedMangaGroupTargets> { coEvery { await(manga) } returns listOf(manga, sibling) }
    private val tracker = mockk<Tracker> {
        every { id } returns saved.trackerId
        every { signInRevision } returns 1L
        every { isLoggedIn } returns true
        every { refreshConfirmsLibraryId } returns true
        coEvery { refreshExisting(any()) } returns saved.toDbTrack()
    }
    private val preferences = SourcePreferences(FakePreferenceStore()).apply {
        confirmedTrackedVersionLocalTrackingPropagationEnabled().set(true)
    }
    private val reuse = ReuseConfirmedGroupTrackerLink(tracks, titles, groups, preferences)

    @Test
    fun aTrackerWithoutLibraryIdsStillVerifiesTheCurrentAccountBeforeSharing() = runTest {
        val row = saved.copy(libraryId = null)
        every { tracker.refreshConfirmsLibraryId } returns false
        coEvery { tracks.getTracksByMangaIds(any()) } returns listOf(row)
        coEvery { tracker.refreshExisting(any()) } returns row.toDbTrack()
        coEvery { tracks.insertFromUnchangedLink(row, row.copy(id = 0, mangaId = manga.id)) } returns true
        assertTrue(reuse.hasLink(manga.id, tracker))
        assertTrue(reuse.await(manga.id, tracker))
        coEvery { tracker.refreshExisting(any()) } returns null
        assertFalse(reuse.await(manga.id, tracker))
        coVerify(exactly = 1) { tracks.insertFromUnchangedLink(any(), any()) }
        coVerify(exactly = 0) { tracker.register(any(), any()) }
    }

    @Test
    fun progressCanFollowANewlySharedLinkButNotAConflictingOrSkippedSibling() = runTest {
        val origin = saved.copy(id = 2L, mangaId = manga.id)
        val recipients = setOf(manga.id, sibling.id)
        val scope = BatchProgressScope(
            tracks,
            manga.id,
            tracker.id,
            saved.remoteId,
            recipients,
            validateLinks = { reuse.canDispatch(manga.id, tracker, it, recipients) },
        ) { true }
        coEvery { tracks.getTracksByMangaIds(any()) } returns emptyList()
        scope.validateDispatch()
        coEvery { tracks.getTracksByMangaId(manga.id) } returns listOf(origin)
        scope.capture(origin)
        coEvery { tracks.getTracksByMangaIds(any()) } returns listOf(saved)
        coEvery { tracks.getTracksByRemoteId(saved.trackerId, saved.remoteId) } returns listOf(origin, saved)
        coEvery { tracks.updateIfUnchanged(any(), any()) } returns true
        val next = origin.copy(lastChapterRead = 8.0)
        scope.send(next) {
            scope.validateDispatch()
            next
        }
        coVerify(exactly = 1) { tracks.updateIfUnchanged(saved, any()) }
        assertFalse(reuse.canDispatch(manga.id, tracker, origin, setOf(manga.id)))
        coEvery { tracks.getTracksByMangaIds(any()) } returns listOf(saved.copy(remoteId = 999))
        assertTrue(runCatching { scope.validateDispatch() }.exceptionOrNull() is TrackerBindNotStartedException)
    }

    @Test
    fun oneVerifiedGroupEntryCanLinkWithoutWritingToTheRemoteTracker() = runTest {
        coEvery { tracks.insertFromUnchangedLink(saved, saved.copy(id = 0, mangaId = manga.id)) } returns true

        assertTrue(reuse.await(manga.id, tracker))
        coVerify(exactly = 0) {
            tracker.register(any(), any())
            tracker.update(any(), any())
        }
    }

    @Test
    fun conflictingGroupLinksAndUnconfirmedSameTitlesAreNeverGuessed() = runTest {
        coEvery { tracks.getTracksByMangaIds(any()) } returns listOf(saved, saved.copy(id = 9, remoteId = 11))

        assertFalse(reuse.await(manga.id, tracker))
        coEvery { groups.await(manga) } returns listOf(manga)
        assertFalse(reuse.await(manga.id, tracker))
        coVerify(exactly = 0) { tracker.refreshExisting(any()) }
    }

    @Test
    fun aLegacyRowWithoutAnAccountDoesNotHideTheVerifiedGroupEntry() = runTest {
        coEvery { tracks.getTracksByMangaIds(any()) } returns listOf(saved.copy(id = 10L, libraryId = null), saved)
        coEvery { tracks.insertFromUnchangedLink(saved, saved.copy(id = 0, mangaId = manga.id)) } returns true

        assertTrue(reuse.await(manga.id, tracker))
    }

    @Test
    fun anotherAccountsEntryDoesNotReuseTheGroupLink() = runTest {
        coEvery { tracker.refreshExisting(any()) } returns saved.copy(libraryId = 25).toDbTrack()

        assertFalse(reuse.await(manga.id, tracker))
        coVerify(exactly = 0) { tracks.insertFromUnchangedLink(any(), any()) }
    }

    @Test
    fun aLocalTrackingChangeDuringVerificationStopsTheAutomaticLink() = runTest {
        assertFalse(reuse.await(manga.id, tracker) { false })
        coVerify(exactly = 0) { tracks.insertFromUnchangedLink(any(), any()) }
    }

    @Test
    fun missingRemoteEntryOrConcurrentUnlinkLeavesTheEditionUnlinked() = runTest {
        coEvery { tracker.refreshExisting(any()) } returns null
        assertFalse(reuse.await(manga.id, tracker))

        coEvery { tracker.refreshExisting(any()) } coAnswers {
            coEvery { groups.await(manga) } returns listOf(manga)
            saved.toDbTrack()
        }
        assertFalse(reuse.await(manga.id, tracker))
        coVerify(exactly = 0) { tracks.insertFromUnchangedLink(any(), any()) }
    }
}
