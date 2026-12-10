package eu.kanade.domain.track.interactor

import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.tachiyomi.data.track.Tracker
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository

class RefreshSavedTrackerLinkTest {
    private val saved = Track(
        id = 1,
        mangaId = 2,
        trackerId = 3,
        remoteId = 4,
        libraryId = 5,
        title = "Example",
        lastChapterRead = 6.0,
        totalChapters = 10,
        status = 1,
        score = 0.0,
        remoteUrl = "https://example.test/4",
        startDate = 0,
        finishDate = 0,
        private = false,
    )
    private val tracks = mockk<TrackRepository> {
        coEvery { getTrackById(saved.id) } returns saved
    }
    private val tracker = mockk<Tracker> {
        every { id } returns saved.trackerId
        every { isLoggedIn } returns true
        every { signInRevision } returns 2L
        every { refreshConfirmsLibraryId } returns true
    }
    private val refresh = RefreshSavedTrackerLink(tracks)

    @Test
    fun sameEntryRefreshesTheSavedRow() = runTest {
        val updated = saved.copy(lastChapterRead = 8.0)
        coEvery { tracker.refreshExisting(any()) } returns updated.toDbTrack()
        coEvery { tracks.updateIfUnchanged(saved, updated) } returns true

        assertEquals(RefreshSavedTrackerLink.Result.SYNCED, refresh.await(saved, tracker))
        coVerify(exactly = 1) { tracks.updateIfUnchanged(saved, updated) }
        coVerify(exactly = 0) {
            tracker.register(any(), any())
            tracker.update(any(), any())
        }
    }

    @Test
    fun differentEntryNeverReplacesThePreviousLink() = runTest {
        coEvery { tracker.refreshExisting(any()) } returns saved.copy(remoteId = 10).toDbTrack()

        assertEquals(RefreshSavedTrackerLink.Result.MISSING, refresh.await(saved, tracker))
        coVerify(exactly = 0) { tracks.updateIfUnchanged(any(), any()) }
    }

    @Test
    fun missingEntryDoesNotCreateOne() = runTest {
        coEvery { tracker.refreshExisting(any()) } returns null

        assertEquals(RefreshSavedTrackerLink.Result.MISSING, refresh.await(saved, tracker))
        coVerify(exactly = 0) {
            tracker.register(any(), any())
            tracks.updateIfUnchanged(any(), any())
        }
    }

    @Test
    fun anUnverifiedAccountRequiresConfirmation() = runTest {
        every { tracker.refreshConfirmsLibraryId } returns false

        assertEquals(RefreshSavedTrackerLink.Result.CONFIRM_ACCOUNT, refresh.await(saved, tracker))
        coVerify(exactly = 0) { tracker.refreshExisting(any()) }
        assertEquals(RefreshSavedTrackerLink.Result.FAILED, refresh.await(saved, tracker, approvedSignIn = 1L))
        coVerify(exactly = 0) { tracks.updateIfUnchanged(any(), any()) }

        coEvery { tracker.refreshExisting(any()) } returns saved.toDbTrack()
        coEvery { tracks.updateIfUnchanged(saved, saved) } returns true
        assertEquals(RefreshSavedTrackerLink.Result.SYNCED, refresh.await(saved, tracker, approvedSignIn = 2L))
    }

    @Test
    fun restoredUnknownLibraryIdCanRefreshWithConfirmation() = runTest {
        val restored = saved.copy(libraryId = 0)
        coEvery { tracks.getTrackById(restored.id) } returns restored
        coEvery { tracker.refreshExisting(any()) } returns saved.toDbTrack()
        coEvery { tracks.updateIfUnchanged(restored, saved) } returns true

        assertEquals(RefreshSavedTrackerLink.Result.CONFIRM_ACCOUNT, refresh.await(restored, tracker))
        assertEquals(RefreshSavedTrackerLink.Result.SYNCED, refresh.await(restored, tracker, approvedSignIn = 2L))
    }

    @Test
    fun anotherAccountSyncRecordCannotReplaceTheSavedAssociation() = runTest {
        coEvery { tracker.refreshExisting(any()) } returns saved.copy(libraryId = 99).toDbTrack()

        assertEquals(RefreshSavedTrackerLink.Result.MISSING, refresh.await(saved, tracker))
        coVerify(exactly = 0) { tracks.updateIfUnchanged(any(), any()) }
    }

    @Test
    fun responseCannotOverwriteAnEditMadeDuringTheRefresh() = runTest {
        coEvery { tracker.refreshExisting(any()) } returns saved.toDbTrack()
        coEvery { tracks.updateIfUnchanged(saved, saved) } returns false

        assertEquals(RefreshSavedTrackerLink.Result.FAILED, refresh.await(saved, tracker))
    }
}
