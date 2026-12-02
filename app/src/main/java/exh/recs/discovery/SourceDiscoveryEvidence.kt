package exh.recs.discovery

import exh.recs.matching.CrossSourceIdentityAuthorizationResolver
import kotlinx.coroutines.CancellationException
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.GetMangaTaste
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.math.sqrt

internal data class SourceDiscoveryWork(val members: Set<CrossSourceRecordKey>, val known: Boolean)

internal val Manga.sourceDiscoveryKey: CrossSourceRecordKey
    get() = CrossSourceRecordKey(source, url)

/** A read failure leaves novelty unknown. Source samples never create local manga or link rows. */
internal suspend fun readSourceDiscoveryWorks(samples: List<Manga>): Map<CrossSourceRecordKey, SourceDiscoveryWork>? {
    if (samples.isEmpty()) return emptyMap()
    return try {
        val getLinks = Injekt.get<GetCrossSourceMangaLinks>()
        val identityResolver = Injekt.get<CrossSourceIdentityAuthorizationResolver>()
        val getManga = Injekt.get<GetManga>()
        val getTaste = Injekt.get<GetMangaTaste>()
        val chapters = Injekt.get<ChapterRepository>()
        val getHistory = Injekt.get<GetHistory>()
        val linksByGroup = mutableMapOf<String, List<CrossSourceMangaLink>>()
        val decisionsByPair = mutableMapOf<CrossSourceIdentityPair, CrossSourceIdentityDecision?>()
        val knownByKey = mutableMapOf<CrossSourceRecordKey, Boolean>()
        samples.map { it.sourceDiscoveryKey }.distinct().associateWith { key ->
            val members = buildSet {
                add(key)
                val link = getLinks.awaitBySourceUrl(key.source, key.url)
                if (link != null) {
                    val group = linksByGroup.getOrPut(link.groupId) { getLinks.awaitByGroupId(link.groupId) }
                    identityResolver.confirmedGroupMembers(key.source, key.url, group, decisionsByPair)
                        .forEach { add(CrossSourceRecordKey(it.source, it.url)) }
                }
            }
            val known = members.any { member ->
                knownByKey.getOrPut(member) {
                    val local = getManga.await(member.url, member.source)
                    local?.favorite == true || getTaste.await(member.source, member.url) != null ||
                        (
                            local != null && (
                                chapters.getChapterByMangaId(local.id).any { it.read || it.lastPageRead > 0 } ||
                                    getHistory.await(local.id).any { (it.readAt?.time ?: 0) > 0 }
                                )
                            )
                }
            }
            SourceDiscoveryWork(members, known)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

internal fun distinctSourceDiscoverySamples(
    samples: List<Manga>,
    knownWorks: Map<CrossSourceRecordKey, SourceDiscoveryWork>?,
): List<Manga> = samples
    .filter { it.url.isNotBlank() }
    .groupBy { knownWorks?.get(it.sourceDiscoveryKey)?.members ?: setOf(it.sourceDiscoveryKey) }
    .values.map { versions -> versions.maxBy { sample -> sample.genre.orEmpty().count { it.isNotBlank() } } }

internal const val CATALOGUE_DISCOVERY_SAMPLE_BUDGET = 25
internal const val COMPATIBILITY_DISCOVERY_SAMPLE_BUDGET = 60

/** More distinct matches raise yield. Tagged coverage discounts small and metadata-sparse samples. */
internal fun sourceDiscoveryYield(newMatches: Int, taggedSamples: Int, sampleBudget: Int): Double {
    val coverage = sqrt((taggedSamples.toDouble() / sampleBudget).coerceIn(0.0, 1.0))
    return newMatches / (newMatches + 3.0) * (0.75 + 0.25 * coverage)
}
