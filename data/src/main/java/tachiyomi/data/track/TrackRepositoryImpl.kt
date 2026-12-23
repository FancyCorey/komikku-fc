package tachiyomi.data.track

import kotlinx.coroutines.flow.Flow
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.model.hasSameRemoteEntry
import tachiyomi.domain.track.repository.TrackRepository

class TrackRepositoryImpl(
    private val handler: DatabaseHandler,
) : TrackRepository {

    override suspend fun getTrackById(id: Long): Track? {
        return handler.awaitOneOrNull { manga_syncQueries.getTrackById(id, TrackMapper::mapTrack) }
    }

    // SY -->
    override suspend fun getTracks(): List<Track> {
        return handler.awaitList {
            manga_syncQueries.getTracks(TrackMapper::mapTrack)
        }
    }

    override suspend fun getTracksByMangaIds(mangaIds: List<Long>): List<Track> {
        return handler.awaitList {
            manga_syncQueries.getTracksByMangaIds(mangaIds, TrackMapper::mapTrack)
        }
    }
    // SY <--

    override suspend fun getTracksByMangaId(mangaId: Long): List<Track> {
        return handler.awaitList {
            manga_syncQueries.getTracksByMangaId(mangaId, TrackMapper::mapTrack)
        }
    }

    // KMK --> v0.8.24
    override suspend fun getTracksByRemoteId(trackerId: Long, remoteId: Long): List<Track> {
        return handler.awaitList {
            manga_syncQueries.getTracksByRemoteId(trackerId, remoteId, TrackMapper::mapTrack)
        }
    }
    // KMK <--

    override fun getTracksAsFlow(): Flow<List<Track>> {
        return handler.subscribeToList {
            manga_syncQueries.getTracks(TrackMapper::mapTrack)
        }
    }

    override fun getTracksByMangaIdAsFlow(mangaId: Long): Flow<List<Track>> {
        return handler.subscribeToList {
            manga_syncQueries.getTracksByMangaId(mangaId, TrackMapper::mapTrack)
        }
    }

    override suspend fun delete(mangaId: Long, trackerId: Long) {
        handler.await {
            manga_syncQueries.delete(
                mangaId = mangaId,
                syncId = trackerId,
            )
        }
    }

    override suspend fun insert(track: Track) {
        insertValues(track)
    }

    override suspend fun updateIfUnchanged(expected: Track, updated: Track): Boolean {
        if (expected.mangaId != updated.mangaId || !expected.hasSameRemoteEntry(updated)) return false
        return handler.await(inTransaction = true) {
            val current = manga_syncQueries.getTrackById(expected.id, TrackMapper::mapTrack).executeAsOneOrNull()
            if (current != expected) return@await false
            manga_syncQueries.update(
                id = expected.id,
                mangaId = null,
                syncId = null,
                mediaId = null,
                libraryId = expected.libraryId?.takeIf { it > 0 } ?: updated.libraryId,
                title = updated.title,
                lastChapterRead = updated.lastChapterRead,
                totalChapter = updated.totalChapters,
                status = updated.status,
                score = updated.score,
                trackingUrl = expected.remoteUrl,
                startDate = updated.startDate,
                finishDate = updated.finishDate,
                private = updated.private,
            )
            true
        }
    }

    override suspend fun insertAll(tracks: List<Track>) {
        insertValues(*tracks.toTypedArray())
    }

    override suspend fun insertIfAbsent(track: Track): Boolean = handler.await(inTransaction = true) {
        val entries = manga_syncQueries.getTracksByMangaId(track.mangaId, TrackMapper::mapTrack).executeAsList()
        if (entries.any { it.trackerId == track.trackerId }) return@await false
        insertTrack(track)
        true
    }

    override suspend fun insertGroupBindingsIfUnchanged(expected: List<Track>, additions: List<Track>): Boolean {
        val binding = additions.firstOrNull() ?: return false
        val rows = expected + additions
        if (binding.remoteId <= 0L || rows.any { it.trackerId != binding.trackerId || it.remoteId != binding.remoteId }) return false
        val ids = rows.map { it.mangaId }.distinct()
        if (ids.size != rows.size) return false
        return handler.await(inTransaction = true) {
            val current = ids.chunked(900).flatMap {
                manga_syncQueries.getTracksByMangaIds(it, TrackMapper::mapTrack).executeAsList()
            }.filter { it.trackerId == binding.trackerId }
            if (current.toSet() != expected.toSet()) return@await false
            additions.forEach { insertTrack(it) }
            true
        }
    }

    override suspend fun insertFromUnchangedLink(expected: Track, newTrack: Track): Boolean {
        return handler.await(inTransaction = true) {
            val current = manga_syncQueries.getTrackById(expected.id, TrackMapper::mapTrack).executeAsOneOrNull()
            if (current != expected) return@await false
            val alreadyLinked = manga_syncQueries.getTracksByMangaId(newTrack.mangaId, TrackMapper::mapTrack)
                .executeAsList().any { it.trackerId == newTrack.trackerId }
            if (alreadyLinked) return@await false
            insertTrack(newTrack)
            true
        }
    }

    private suspend fun insertValues(vararg tracks: Track) {
        handler.await(inTransaction = true) {
            tracks.forEach { insertTrack(it) }
        }
    }

    private fun Database.insertTrack(track: Track) {
        manga_syncQueries.insert(
            mangaId = track.mangaId,
            syncId = track.trackerId,
            remoteId = track.remoteId,
            libraryId = track.libraryId,
            title = track.title,
            lastChapterRead = track.lastChapterRead,
            totalChapters = track.totalChapters,
            status = track.status,
            score = track.score,
            remoteUrl = track.remoteUrl,
            startDate = track.startDate,
            finishDate = track.finishDate,
            private = track.private,
        )
    }
}
