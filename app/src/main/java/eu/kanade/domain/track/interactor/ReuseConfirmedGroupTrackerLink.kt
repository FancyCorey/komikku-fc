package eu.kanade.domain.track.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.tachiyomi.data.track.Tracker
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.GroupTrackingMembershipCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository

// KMK -->
/** Reuses one verified group link only if the entry already exists on the signed-in tracker. */
internal class ReuseConfirmedGroupTrackerLink(
    private val tracks: TrackRepository,
    private val getManga: GetManga,
    private val groupTargets: ConfirmedMangaGroupTargets,
    private val preferences: SourcePreferences,
) {
    suspend fun await(
        mangaId: Long,
        tracker: Tracker,
        canLinkLocked: suspend () -> Boolean = { true },
    ): Boolean = tryReuse(mangaId, tracker, canLinkLocked) == Decision.LINKED

    enum class Decision { NO_LINK, LINKED, BLOCKED }

    suspend fun tryReuse(
        mangaId: Long,
        tracker: Tracker,
        canLinkLocked: suspend () -> Boolean,
    ): Decision = withIOContext {
        try {
            if (!sharingEnabled()) return@withIOContext Decision.NO_LINK
            if (!tracker.isLoggedIn) return@withIOContext Decision.BLOCKED
            val signIn = tracker.signInRevision
            val manga = getManga.await(mangaId) ?: return@withIOContext Decision.BLOCKED
            if (tracks.getTracksByMangaId(mangaId).any { it.trackerId == tracker.id }) return@withIOContext Decision.BLOCKED
            val rows = siblings(manga, tracker.id)
            if (rows.isEmpty()) return@withIOContext Decision.NO_LINK
            val link = singleConfirmedTrackerLink(rows, tracker) ?: return@withIOContext Decision.BLOCKED
            val current = verifyConfirmedTrackerLink(link, tracker) ?: return@withIOContext Decision.BLOCKED
            val inserted = GroupTrackingMembershipCoordinator.withMembershipLock {
                if (!sharingEnabled() || !tracker.isLoggedIn || tracker.signInRevision != signIn) {
                    return@withMembershipLock false
                }
                if (!canLinkLocked() || siblings(manga, tracker.id).toSet() != rows.toSet()) return@withMembershipLock false
                tracks.insertFromUnchangedLink(link, current.copy(id = 0L, mangaId = mangaId))
            }
            if (inserted) Decision.LINKED else Decision.BLOCKED
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Decision.BLOCKED
        }
    }

    /** Registration starts with no sibling links. A later upload may see the links we just shared. */
    suspend fun canDispatch(mangaId: Long, tracker: Tracker, saved: Track?, recipients: Set<Long>): Boolean {
        if (saved != null && saved !in tracks.getTracksByMangaId(mangaId)) return false
        if (!sharingEnabled()) return true
        val manga = getManga.await(mangaId) ?: return false
        return siblings(manga, tracker.id).all {
            saved != null && it.mangaId in recipients && it.remoteId == saved.remoteId && it.libraryId == saved.libraryId
        }
    }

    /** Whether [await] has a group link to reuse for this title. Nothing is linked. */
    suspend fun hasLink(mangaId: Long, tracker: Tracker): Boolean = withIOContext {
        try {
            if (!sharingEnabled() || !tracker.isLoggedIn) return@withIOContext false
            val manga = getManga.await(mangaId) ?: return@withIOContext false
            singleConfirmedTrackerLink(siblings(manga, tracker.id), tracker) != null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private fun sharingEnabled(): Boolean = preferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()

    private suspend fun siblings(manga: Manga, trackerId: Long): List<Track> {
        val siblingIds = groupTargets.await(manga).map { it.id }.filter { it != manga.id }.distinct()
        if (siblingIds.isEmpty()) return emptyList()
        return tracks.getTracksByMangaIds(siblingIds).filter { it.trackerId == trackerId }
    }
}

internal fun singleConfirmedTrackerLink(rows: List<Track>, tracker: Tracker): Track? {
    if (rows.any { it.trackerId != tracker.id || it.remoteId <= 0L } || rows.map { it.remoteId }.distinct().size != 1) return null
    val libraryIds = rows.mapNotNull { it.libraryId?.takeIf { id -> id > 0L } }.distinct()
    if (libraryIds.size > 1 || (tracker.refreshConfirmsLibraryId && libraryIds.isEmpty())) return null
    return rows.first { libraryIds.isEmpty() || it.libraryId == libraryIds.single() }
}

/** Read the signed-in account without registering anything or echoing a saved library ID. */
internal suspend fun verifyConfirmedTrackerLink(donor: Track, tracker: Tracker): Track? {
    val query = donor.copy(libraryId = null, startDate = 0L, finishDate = 0L).toDbTrack()
    val fresh = withTimeoutOrNull(20_000L) { tracker.refreshExisting(query) }?.toDomainTrack(false) ?: return null
    if (fresh.trackerId != tracker.id || fresh.remoteId != donor.remoteId || fresh.mangaId != donor.mangaId) return null
    if ((donor.libraryId ?: 0L) > 0 && fresh.libraryId != donor.libraryId) return null
    return fresh
}
// KMK <--
