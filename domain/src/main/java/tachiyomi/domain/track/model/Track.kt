package tachiyomi.domain.track.model

import java.io.Serializable

data class Track(
    val id: Long,
    val mangaId: Long,
    val trackerId: Long,
    val remoteId: Long,
    val libraryId: Long?,
    val title: String,
    val lastChapterRead: Double,
    val totalChapters: Long,
    val status: Long,
    val score: Double,
    val remoteUrl: String,
    val startDate: Long,
    val finishDate: Long,
    val private: Boolean,
) : Serializable

/** A missing legacy list ID cannot establish a conflict with a known ID. */
fun Track.hasSameRemoteEntry(other: Track): Boolean {
    if (trackerId != other.trackerId || remoteId != other.remoteId) return false
    // Some source-bound adapters use the edition URL instead of a numeric entry ID.
    if (remoteId <= 0 && (remoteUrl.isBlank() || remoteUrl != other.remoteUrl)) return false
    val currentLibraryId = libraryId?.takeIf { it > 0 }
    val otherLibraryId = other.libraryId?.takeIf { it > 0 }
    return currentLibraryId == null || otherLibraryId == null || currentLibraryId == otherLibraryId
}
