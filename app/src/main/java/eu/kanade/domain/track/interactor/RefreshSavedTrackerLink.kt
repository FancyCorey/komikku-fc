package eu.kanade.domain.track.interactor

import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.tachiyomi.data.track.Tracker
import kotlinx.coroutines.CancellationException
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository

// KMK -->
internal class RefreshSavedTrackerLink(private val tracks: TrackRepository) {
    enum class Result { SYNCED, MISSING, CONFIRM_ACCOUNT, FAILED }

    suspend fun await(expected: Track, tracker: Tracker, approvedSignIn: Long? = null): Result = withIOContext {
        try {
            if (!tracker.isLoggedIn || tracker.id != expected.trackerId || tracks.getTrackById(expected.id) != expected) {
                return@withIOContext Result.FAILED
            }
            if (expected.remoteId <= 0) return@withIOContext Result.MISSING
            val signIn = tracker.signInRevision
            if (approvedSignIn != null && approvedSignIn != signIn) return@withIOContext Result.FAILED
            val savedLibraryId = expected.libraryId?.takeIf { it > 0L }
            val canVerifyAccount = tracker.refreshConfirmsLibraryId && savedLibraryId != null
            if (!canVerifyAccount && approvedSignIn == null) return@withIOContext Result.CONFIRM_ACCOUNT
            val refreshed = tracker.refreshExisting(expected.toDbTrack())?.toDomainTrack(idRequired = false)
                ?: return@withIOContext Result.MISSING
            val returnedLibraryId = refreshed.libraryId?.takeIf { it > 0L }
            if (refreshed.remoteId != expected.remoteId || refreshed.mangaId != expected.mangaId ||
                refreshed.trackerId != expected.trackerId ||
                (savedLibraryId != null && returnedLibraryId != null && returnedLibraryId != savedLibraryId)
            ) {
                return@withIOContext Result.MISSING
            }
            if (!tracker.isLoggedIn || tracker.signInRevision != signIn) return@withIOContext Result.FAILED
            if (approvedSignIn == null && returnedLibraryId != savedLibraryId) {
                return@withIOContext Result.CONFIRM_ACCOUNT
            }

            // Refresh the saved external entry only. Reader progress belongs to each edition.
            if (tracks.updateIfUnchanged(expected, refreshed)) Result.SYNCED else Result.FAILED
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.FAILED
        }
    }
}
// KMK <--
