package tachiyomi.domain.track.interactor

import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository

class InsertTrack(
    private val trackRepository: TrackRepository,
) {

    /** Binding must report a failed save to the tracker that already accepted the request. */
    suspend fun saveBinding(track: Track, onlyIfMissing: Boolean) {
        if (onlyIfMissing) {
            check(trackRepository.insertIfAbsent(track))
        } else {
            trackRepository.insert(track)
        }
    }

    suspend fun insertIfAbsent(track: Track): Boolean = trackRepository.insertIfAbsent(track)

    suspend fun await(track: Track) {
        try {
            trackRepository.insert(track)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
        }
    }

    suspend fun awaitAll(tracks: List<Track>) {
        try {
            trackRepository.insertAll(tracks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
        }
    }
}
