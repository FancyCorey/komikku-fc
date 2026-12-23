package tachiyomi.domain.track.interactor

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository

class GetTracksPerManga(
    private val trackRepository: TrackRepository,
    private val isTrackUnfollowed: IsTrackUnfollowed,
) {

    // KMK: Search and status groups include unfollowed records, while filters use followed records.
    data class Snapshot(val all: Map<Long, List<Track>>, val followed: Map<Long, List<Track>>)

    fun subscribe(): Flow<Map<Long, List<Track>>> = snapshots().map { it.followed }

    fun snapshots(): Flow<Snapshot> = trackRepository.getTracksAsFlow().map { tracks ->
        val all = tracks.groupBy { it.mangaId }
        val followed = all.mapValues { (_, entries) ->
            entries.filterNot { isTrackUnfollowed.await(it) }
        }
        Snapshot(all, followed)
    }
}
