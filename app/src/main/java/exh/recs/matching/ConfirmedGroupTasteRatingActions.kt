package exh.recs.matching

import eu.kanade.domain.source.service.SourcePreferences
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.ClearMangaTaste
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.interactor.InsertMangaTasteIfAbsent
import tachiyomi.domain.taste.interactor.SetMangaTasteBatch
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

interface ConfirmedGroupTasteRatingActions {
    suspend fun propagateToConfirmedMember(origin: Manga, member: Manga)
    suspend fun currentRating(origin: Manga): MangaRating?
    suspend fun setGroupRating(origin: Manga, rating: MangaRating?)

    // KMK v0.8.25: a title the user just put into a group takes the group's rating if it has none of its own. Unlike
    // [propagateToConfirmedMember] it does not need the title to be locally tracked first: joining the group is the consent.
    suspend fun applyGroupRatingToJoinedMember(groupMembers: List<CrossSourceMangaLink>, member: Manga) = Unit
}

object NoOpConfirmedGroupTasteRatingActions : ConfirmedGroupTasteRatingActions {
    override suspend fun propagateToConfirmedMember(origin: Manga, member: Manga) = Unit
    override suspend fun currentRating(origin: Manga): MangaRating? = null
    override suspend fun setGroupRating(origin: Manga, rating: MangaRating?) = Unit
}

class ConfirmedGroupTasteRatingManager(
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getMangaTaste: GetMangaTaste = Injekt.get(),
    private val setMangaTasteBatch: SetMangaTasteBatch = Injekt.get(),
    private val insertMangaTasteIfAbsent: InsertMangaTasteIfAbsent = Injekt.get(),
    private val clearMangaTaste: ClearMangaTaste = Injekt.get(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val identityResolver: CrossSourceIdentityAuthorizationResolver = CrossSourceIdentityAuthorizationResolver(),
) : ConfirmedGroupTasteRatingActions {
    private val trackedTargets = ConfirmedTrackedMangaTasteTargets(
        getCrossSourceMangaLinks = getCrossSourceMangaLinks,
        getManga = getManga,
        identityResolver = identityResolver,
        localTrackerRepository = localTrackerRepository,
    )

    override suspend fun propagateToConfirmedMember(origin: Manga, member: Manga) {
        if (!sourcePreferences.confirmedTrackedVersionRatingPropagationEnabled().get()) return

        val confirmedMembers = confirmedGroupLinks(origin)
        // v0.8.25: every confirmed version takes part, tracked locally or not
        if (confirmedMembers.none { it.source == member.source && it.url == member.url }) return

        val groupTastes = confirmedMembers
            .filterNot { it.source == member.source && it.url == member.url }
            .mapNotNull { getMangaTaste.await(it.source, it.url) }
        // Read the destination after the group scan so a pre-existing manual rating wins.
        val destinationTaste = getMangaTaste.await(member.source, member.url)
        val rating = ConfirmedGroupTasteRatingPolicy.joiningRating(
            enabled = sourcePreferences.confirmedTrackedVersionRatingPropagationEnabled().get(),
            destinationTaste = destinationTaste,
            existingGroupTastes = groupTastes,
        ) ?: return
        val receipt = insertMangaTasteIfAbsent.awaitWithUndo(member, rating) ?: return
        exh.util.EvaluationModeJournalRecorder.recordRatingWrites(rating, 1)(receipt)
    }

    override suspend fun applyGroupRatingToJoinedMember(groupMembers: List<CrossSourceMangaLink>, member: Manga) {
        if (!sourcePreferences.confirmedTrackedVersionRatingPropagationEnabled().get()) return
        val groupTastes = groupMembers
            .filterNot { it.source == member.source && it.url == member.url }
            .mapNotNull { getMangaTaste.await(it.source, it.url) }
        val rating = ConfirmedGroupTasteRatingPolicy.joiningRating(
            enabled = true,
            destinationTaste = getMangaTaste.await(member.source, member.url),
            existingGroupTastes = groupTastes,
        ) ?: return
        val receipt = insertMangaTasteIfAbsent.awaitWithUndo(member, rating) ?: return
        exh.util.EvaluationModeJournalRecorder.recordRatingWrites(rating, 1)(receipt)
    }

    override suspend fun currentRating(origin: Manga): MangaRating? {
        val tastes = confirmedGroupLinks(origin).mapNotNull { link ->
            getMangaTaste.await(link.source, link.url)
        }
        return ConfirmedGroupTasteRatingPolicy.effectiveRating(tastes)
    }

    /** v0.8.25: sets or clears the rating of every version confirmed as the same manga, not only the locally tracked ones. */
    override suspend fun setGroupRating(origin: Manga, rating: MangaRating?) {
        val targets = trackedTargets.await(origin)
        if (targets.isEmpty()) return
        if (rating == null) {
            val journalEntries = exh.util.EvaluationModeJournalRecorder.buildRatingChange(
                getMangaTaste,
                targets,
                null,
                exh.util.EvaluationJournalActionType.CLEAR_RATING,
            )
            targets.forEach { manga -> clearMangaTaste.await(manga.source, manga.url) }
            exh.util.EvaluationModeJournalRecorder.commit(journalEntries)
        } else {
            setMangaTasteBatch.awaitWithUndo(
                targets,
                rating,
                exh.util.EvaluationModeJournalRecorder.recordRatingWrites(rating, targets.size),
            )
        }
    }

    private suspend fun confirmedGroupLinks(origin: Manga): List<CrossSourceMangaLink> {
        val originLink = getCrossSourceMangaLinks.awaitBySourceUrl(origin.source, origin.url)
            ?: return listOf(
                CrossSourceMangaLink(
                    source = origin.source,
                    url = origin.url,
                    groupId = "",
                    title = origin.title,
                    createdAt = 0L,
                    updatedAt = 0L,
                ),
            )
        return identityResolver.confirmedGroupMembers(
            origin.source,
            origin.url,
            getCrossSourceMangaLinks.awaitByGroupId(originLink.groupId),
        )
    }
}
