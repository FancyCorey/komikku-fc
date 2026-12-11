package eu.kanade.domain.track.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.tachiyomi.data.track.Tracker
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.GroupTrackingMembershipCoordinator
import kotlinx.coroutines.CancellationException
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
    ): Boolean = withIOContext {
        try {
            if (!sharingEnabled() || !tracker.isLoggedIn) return@withIOContext false
            // These adapters fetch the signed-in account's library by series ID.
            if (!tracker.refreshConfirmsLibraryId) return@withIOContext false
            val signIn = tracker.signInRevision
            val manga = getManga.await(mangaId) ?: return@withIOContext false
            if (tracks.getTracksByMangaId(mangaId).any { it.trackerId == tracker.id }) return@withIOContext false

            val link = findLink(manga, tracker.id) ?: return@withIOContext false
            val libraryId = link.libraryId?.takeIf { it > 0L } ?: return@withIOContext false
            val current = tracker.refreshExisting(link.toDbTrack())?.toDomainTrack(idRequired = false)
                ?: return@withIOContext false
            if (current.remoteId != link.remoteId || current.trackerId != link.trackerId || current.mangaId != link.mangaId) {
                return@withIOContext false
            }
            if (current.libraryId != libraryId) return@withIOContext false

            GroupTrackingMembershipCoordinator.withMembershipLock {
                if (!sharingEnabled() || !tracker.isLoggedIn || tracker.signInRevision != signIn) {
                    return@withMembershipLock false
                }
                if (!canLinkLocked() || findLink(manga, tracker.id) != link) return@withMembershipLock false
                tracks.insertFromUnchangedLink(link, current.copy(id = 0L, mangaId = mangaId))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /** Whether [await] has a group link to reuse for this title. Nothing is linked. */
    suspend fun hasLink(mangaId: Long, tracker: Tracker): Boolean = withIOContext {
        try {
            if (!sharingEnabled() || !tracker.isLoggedIn || !tracker.refreshConfirmsLibraryId) return@withIOContext false
            val manga = getManga.await(mangaId) ?: return@withIOContext false
            (findLink(manga, tracker.id)?.libraryId ?: 0L) > 0L
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private fun sharingEnabled(): Boolean = preferences.confirmedTrackedVersionLocalTrackingPropagationEnabled().get()

    private suspend fun findLink(manga: Manga, trackerId: Long): Track? {
        val siblingIds = groupTargets.await(manga).map { it.id }.filter { it != manga.id }.distinct()
        if (siblingIds.isEmpty()) return null
        return singleConfirmedTrackerLink(tracks.getTracksByMangaIds(siblingIds), trackerId)
    }
}

internal fun singleConfirmedTrackerLink(tracks: List<Track>, trackerId: Long): Track? {
    val matches = tracks.filter { it.trackerId == trackerId }
    val sharedId = matches.map { it.remoteId }.distinct().singleOrNull()?.takeIf { it > 0L } ?: return null
    val candidates = matches.filter { it.remoteId == sharedId && (it.libraryId ?: 0L) > 0L }
    if (candidates.map { it.libraryId }.distinct().size != 1) return null
    return candidates.first()
}
// KMK <--
