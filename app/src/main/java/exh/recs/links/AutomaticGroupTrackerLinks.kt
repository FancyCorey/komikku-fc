package exh.recs.links

import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.tachiyomi.data.track.Tracker
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.recs.matching.GroupTrackingMembershipCoordinator
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository

// KMK -->
/** One automatic join can fill missing links, never replace an existing one or resolve a disagreement. */
internal class AutomaticGroupTrackerLinks(
    private val groups: GetCrossSourceMangaLinks,
    private val identities: CrossSourceIdentityAuthorizationResolver,
    private val manga: GetManga,
    private val local: LocalTrackerRepository,
    private val tracks: TrackRepository,
    private val allowed: (Long) -> Boolean,
) {
    data class Group(
        val members: Map<Long, CrossSourceMangaLink>,
        val names: List<String>,
        val readingChapter: Int?,
    )

    suspend fun resolve(request: LocalLinkRequest): Group? {
        val joined = request.joined ?: return null
        val work = request.workId ?: return null
        val links = groups.awaitByGroupId(joined.groupId)
        // A replacement after Undo is a different join even if the group ID is the same.
        if (joined !in links || links.size < 2) return null
        val confirmed = identities.confirmedGroupMembers(joined.source, joined.url, links)
        if (confirmed.size != links.size) return null
        val members = linkedMapOf<Long, CrossSourceMangaLink>()
        val names = mutableListOf<String>()
        for (link in confirmed.sortedByDescending { it == joined }) {
            if (!allowed(link.source) || local.isLocalTrackingExcluded(link.source, link.url)) continue
            if (local.getWorkIdBySourceUrl(link.source, link.url) != work) continue
            val edition = manga.await(link.url, link.source) ?: continue
            if (edition.id <= 0L) continue
            members[edition.id] = link
            names += edition.title
            if (link.title != link.url && link.title != link.groupId) names += link.title
        }
        if (members[request.id] != joined || members.size < 2) return null
        // The new edition can end well before the group's last read chapter. Only share a
        // reading position from a participating source. Re-resolving the group also rechecks it.
        val saved = local.getWork(work) ?: return null
        val origin = links.singleOrNull { it.source == saved.lastChapterSource }
        val chapter = saved.lastChapterNumber?.takeIf {
            saved.status == LocalTrackedWorkStatus.READING && it >= 1.0 && it <= Int.MAX_VALUE.toDouble() &&
                origin != null && origin in members.values &&
                local.getSources(work).singleOrNull { row -> row.source == origin.source }?.let { row ->
                    row.url == origin.url && !row.inheritanceOptedOut
                } == true
        }?.toInt()
        return Group(members, TrackerMatchPolicy.searchNames(names.first(), names.drop(1)), chapter)
    }

    suspend fun bindings(group: Group, tracker: Tracker): List<Track> =
        tracks.getTracksByMangaIds(group.members.keys.toList()).filter { it.trackerId == tracker.id }

    /** Only a read of the current account can authorize reuse. Never call bind to verify a saved link. */
    suspend fun verify(rows: List<Track>, tracker: Tracker): Track? {
        val remote = rows.map { it.remoteId }.distinct().singleOrNull()?.takeIf { it > 0L } ?: return null
        val libraryIds = rows.mapNotNull { it.libraryId?.takeIf { id -> id > 0L } }.distinct()
        if (libraryIds.size > 1 || (tracker.refreshConfirmsLibraryId && libraryIds.isEmpty())) return null
        val donor = rows.first { libraryIds.isEmpty() || it.libraryId == libraryIds.single() }
        // Clear the cached library ID so an adapter cannot appear to verify it by echoing the input.
        val query = donor.copy(libraryId = null, startDate = 0L, finishDate = 0L).toDbTrack()
        val fresh = withTimeoutOrNull(20_000L) { tracker.refreshExisting(query) }?.toDomainTrack(false) ?: return null
        if (fresh.trackerId != tracker.id || fresh.remoteId != remote || fresh.mangaId != donor.mangaId) return null
        if (libraryIds.isNotEmpty() && fresh.libraryId != libraryIds.single()) return null
        return fresh
    }

    suspend fun share(
        request: LocalLinkRequest,
        group: Group,
        tracker: Tracker,
        expected: List<Track>,
        verified: Track,
        eligible: suspend () -> Boolean,
    ): Boolean = GroupTrackingMembershipCoordinator.withMembershipLock {
        if (verified.trackerId != tracker.id || resolve(request) != group || !eligible()) return@withMembershipLock false
        val missing = group.members.keys - expected.map { it.mangaId }.toSet()
        tracks.insertGroupBindingsIfUnchanged(expected, missing.map { verified.copy(id = 0L, mangaId = it) })
    }
}
// KMK <--
