package exh.recs.links

import eu.kanade.domain.track.interactor.singleConfirmedTrackerLink
import eu.kanade.domain.track.interactor.verifyConfirmedTrackerLink
import eu.kanade.tachiyomi.data.track.Tracker
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import exh.recs.matching.GroupTrackingMembershipCoordinator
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
        val editionTitles: Map<Long, String>,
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
        val titles = linkedMapOf<Long, String>()
        val aliases = mutableListOf<String>()
        for (link in confirmed.sortedByDescending { it == joined }) {
            if (!allowed(link.source) || local.isLocalTrackingExcluded(link.source, link.url)) continue
            if (local.getWorkIdBySourceUrl(link.source, link.url) != work) continue
            val edition = manga.await(link.url, link.source) ?: continue
            if (edition.id <= 0L) continue
            members[edition.id] = link
            titles[edition.id] = edition.title
            if (link.title != link.url && link.title != link.groupId) aliases += link.title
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
        val names = TrackerMatchPolicy.searchNames(titles.values.first(), titles.values.drop(1) + aliases)
        return Group(members, names, chapter, titles)
    }

    suspend fun bindings(group: Group, tracker: Tracker): List<Track> =
        tracks.getTracksByMangaIds(group.members.keys.toList()).filter { it.trackerId == tracker.id }

    /** Only a read of the current account can authorize reuse. Never call bind to verify a saved link. */
    suspend fun verify(rows: List<Track>, tracker: Tracker): Track? {
        val donor = singleConfirmedTrackerLink(rows, tracker) ?: return null
        return verifyConfirmedTrackerLink(donor, tracker)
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
