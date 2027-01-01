package eu.kanade.domain.track.interactor

import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.model.hasSameRemoteEntry

// KMK v0.8.24 -->
/**
 * Two manga rows (versions of one manga from different sources) can be bound to the same remote tracker entry. After one
 * of them records progress, the other's local copy of that entry is stale until it is refreshed. [mirror] returns the
 * sibling row updated with the remote entry's state, or null when nothing would change, or when the change would lower
 * progress and [allowLower] is false (the reading path).
 * The sibling keeps its own id, manga and library id.
 */
object TrackLinkedVersionMirrorPolicy {

    fun mirror(sibling: Track, updated: Track, allowLower: Boolean = false): Track? {
        if (updated.remoteId <= 0 || !sibling.hasSameRemoteEntry(updated)) return null
        if (!allowLower && updated.lastChapterRead < sibling.lastChapterRead) return null
        val mirrored = sibling.copy(
            lastChapterRead = updated.lastChapterRead,
            totalChapters = updated.totalChapters,
            status = updated.status,
            score = updated.score,
            // While reading, a blank never replaces a date. An edit or refresh is the tracker's own state, blanks included.
            startDate = updated.startDate.takeIf { allowLower || it > 0L } ?: sibling.startDate,
            finishDate = updated.finishDate.takeIf { allowLower || it > 0L } ?: sibling.finishDate,
            // Every tracker update sends the whole entry, including this flag. A sibling left with a stale value would
            // undo a privacy change on the next edit made from that version.
            private = updated.private,
        )
        return mirrored.takeIf { it != sibling }
    }
}
// KMK <--
