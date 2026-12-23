package exh.recs

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.domain.track.interactor.GetTracksPerManga
import tachiyomi.domain.track.interactor.IsTrackUnfollowed
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository

class LibraryTrackSnapshotTest {
    @Test
    fun searchRetainsUnfollowedEntriesWithoutEnablingThemInFilters() = runBlocking {
        val repository = mockk<TrackRepository>()
        val unfollowed = Track(1, 21, 60, 42, null, "Title", 0.0, 0, 0, 0.0, "", 0, 0, false)
        val followed = unfollowed.copy(id = 2, trackerId = 1)
        val other = unfollowed.copy(id = 3, mangaId = 22)
        every { repository.getTracksAsFlow() } returns flowOf(listOf(unfollowed, followed, other))
        val snapshot = GetTracksPerManga(repository, IsTrackUnfollowed()).snapshots().first()
        assertEquals(listOf(unfollowed, followed), snapshot.all[21L])
        assertEquals(listOf(followed), snapshot.followed[21L])
        assertEquals(listOf(other), snapshot.all[22L])
        assertEquals(emptyList<Track>(), snapshot.followed[22L])
    }
}
