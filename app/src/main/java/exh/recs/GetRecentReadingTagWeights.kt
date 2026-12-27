package exh.recs

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.matching.ConfirmedGroupTasteRatingPolicy
import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.history.repository.RecentReadingRepository
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.model.TasteProfile
import tachiyomi.domain.taste.model.normalizeTag

// KMK -->
/**
 * v0.8.24 recent-reading profile: turns what the person actually read in the recent window into positive per-tag
 * weights that the For You scorer adds next to the long-term (rating-derived) weights.
 *
 * Rules (see [RecentReadingPolicy] for the numbers):
 *  - Off when "Use recent reading" is off; fails open to no recent weights on any non-cancellation error.
 *  - Love and Like amplify recent interest. A negative rating on the title or a confirmed version vetoes it.
 *  - A confirmed linked group counts once: the strongest member represents it (no summing across versions).
 *  - A tag group with any explicit negative tag preference (Dislike or Block) receives no recent weight, so the
 *    person's direct controls always win; Block remains a hard rejection in the scorer.
 *  - Weights are rounded and based on whole days, so they only change when reading changes or a day passes.
 *
 * Nothing is persisted: the result is computed from the existing history, ratings and confirmed-group data.
 */
class GetRecentReadingTagWeights(
    private val recentReadingRepository: RecentReadingRepository,
    private val mangaRepository: MangaRepository,
    private val getMangaTaste: GetMangaTaste,
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks,
    private val sourcePreferences: SourcePreferences,
    private val identityAuthorizationResolver: CrossSourceIdentityAuthorizationResolver =
        CrossSourceIdentityAuthorizationResolver(),
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private companion object {
        // Below the 999-value limit of older SQLite versions
        const val MANGA_LOOKUP_BATCH = 900
    }

    private data class Entry(val groupKey: Pair<Long, String>, val strength: Double, val genres: List<String>)

    /**
     * @param profile the long-term profile; its explicit tag preferences and blocked groups decide which groups
     * may not receive recent weight.
     * @param aliasMap normalized tag alias -> group key, the same map the scorer resolves candidate tags with.
     */
    suspend fun await(profile: TasteProfile, aliasMap: Map<String, String>): Map<String, Double> {
        if (!sourcePreferences.recommendationRecentReadingEnabled().get()) return emptyMap()
        return try {
            compute(profile, aliasMap)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Recent-reading profile failed, continuing without it" }
            emptyMap()
        }
    }

    private suspend fun compute(profile: TasteProfile, aliasMap: Map<String, String>): Map<String, Double> {
        val level = RecentReadingPolicy.resolveInfluence(sourcePreferences.recommendationRecentReadingInfluence().get())
        val multiplier = RecentReadingPolicy.influenceMultiplier(level)
        val windowDays = RecentReadingPolicy.resolveWindowDays(
            sourcePreferences.recommendationRecentReadingWindowDays().get(),
        )
        val minChapters = RecentReadingPolicy.resolveMinChapters(
            sourcePreferences.recommendationRecentReadingMinChapters().get(),
        )
        val now = clock()
        val activity = recentReadingRepository.getRecentReadingActivity(
            RecentReadingPolicy.windowStartMillis(now, windowDays),
        )
        if (activity.isEmpty()) return emptyMap()

        val ratings = getMangaTaste.awaitAll()
        val ratingsById = ratings.associateBy { it.mangaId }
        val ratingsByKey = ratings.associateBy { it.source to it.url }

        val groupMembersById = mutableMapOf<String, List<CrossSourceMangaLink>>()
        val decisionsByPair = mutableMapOf<CrossSourceIdentityPair, CrossSourceIdentityDecision?>()

        val counted = activity.mapNotNull { row ->
            val directRating = ratingsById[row.mangaId]
            if (directRating != null && directRating.rating < 0) return@mapNotNull null
            val strength = RecentReadingPolicy.strength(row, windowDays, minChapters, now)
            if (strength <= 0.0) null else Triple(row.mangaId, directRating, strength)
        }
        // Hundreds of manga can be in the window, so read them together. One that is gone is left out.
        val mangaById = counted.map { it.first }.chunked(MANGA_LOOKUP_BATCH)
            .flatMap { mangaRepository.getMangaByIds(it) }
            .associateBy { it.id }

        val entries = counted.mapNotNull { (mangaId, directRating, strength) ->
            val manga = mangaById[mangaId] ?: return@mapNotNull null
            val genres = manga.genre.orEmpty()
            if (genres.isEmpty()) return@mapNotNull null
            val origin = manga.source to manga.url
            val link = getCrossSourceMangaLinks.awaitBySourceUrl(manga.source, manga.url)
            val confirmed = link?.let {
                identityAuthorizationResolver.confirmedGroupMembers(
                    originSource = manga.source,
                    originUrl = manga.url,
                    members = groupMembersById.getOrPut(it.groupId) { getCrossSourceMangaLinks.awaitByGroupId(it.groupId) },
                    decisionsByPair = decisionsByPair,
                )
            }.orEmpty()
            ratedEntry(origin, strength, genres, directRating, ratingsByKey, confirmed)
        }
        if (entries.isEmpty()) return emptyMap()

        // One representative per confirmed group: the strongest member, never a sum across versions.
        val representatives = entries.groupBy { it.groupKey }.values.map { group -> group.maxBy { it.strength } }

        val sums = mutableMapOf<String, Double>()
        for (entry in representatives) {
            val weight = RecentReadingPolicy.perGenreWeight(entry.strength)
            entry.genres
                .map { genre -> genre.normalizeTag().let { aliasMap[it] ?: it } }
                .distinct()
                .forEach { group -> sums[group] = (sums[group] ?: 0.0) + weight }
        }

        val vetoed = profile.blockedGroups +
            profile.explicitTagPreferences.filterValues { it < 0 }.keys
        return sums
            .filterKeys { it !in vetoed }
            // Scale the capped signal once, so search, scoring, explanations and the cache fingerprint agree.
            .mapValues { (_, sum) -> RecentReadingPolicy.finalGroupWeight(sum) * multiplier }
            .filterValues { it > 0.0 }
    }

    private fun ratedEntry(
        origin: Pair<Long, String>,
        strength: Double,
        genres: List<String>,
        directRating: MangaTaste?,
        ratingsByKey: Map<Pair<Long, String>, MangaTaste>,
        confirmed: List<CrossSourceMangaLink>,
    ): Entry? {
        val memberKeys = confirmed.map { it.source to it.url }
        val memberRatings = memberKeys.mapNotNull(ratingsByKey::get)
        val own = directRating ?: ratingsByKey[origin]
        if ((own != null && own.rating < 0) || memberRatings.any { it.rating < 0 }) return null

        val rating = own?.let { MangaRating.fromValue(it.rating) } ?: ConfirmedGroupTasteRatingPolicy.effectiveRating(memberRatings)
        val key = memberKeys.minWithOrNull(compareBy<Pair<Long, String>> { it.first }.thenBy { it.second }) ?: origin
        return Entry(key, strength * RecentReadingPolicy.ratingMultiplier(rating), genres)
    }
}
// KMK <--
