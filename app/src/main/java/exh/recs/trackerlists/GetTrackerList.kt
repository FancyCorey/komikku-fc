package exh.recs.trackerlists

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.taste.interactor.GetTagAliases
import tachiyomi.domain.taste.interactor.GetTasteProfile
import tachiyomi.domain.taste.interactor.buildRecommendationTagAliasMap
import tachiyomi.domain.taste.interactor.resolveRecommendationTagGroup
import java.util.Locale
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** @param mangaId the copy in the library, or null without one. */
data class TrackerListEntry(val id: Long, val title: String, val coverUrl: String?, val mangaId: Long?)

/** What many people read, from a tracker's public lists. Tags the user blocked in For You stay out here too. */
class GetTrackerList(
    private val getFavorites: GetFavorites,
    private val getTasteProfile: GetTasteProfile,
    private val getTagAliases: GetTagAliases,
    private val time: TimeSource = TimeSource.Monotonic,
    private val load: suspend (TrackerListService, TrackerListSort) -> List<TrackerListTitle>,
) {
    private class Answer(val at: TimeMark, val titles: List<TrackerListTitle>)

    private val answers = mutableMapOf<Pair<TrackerListService, TrackerListSort>, Answer>()
    private val lock = Mutex()

    suspend fun await(service: TrackerListService, sort: TrackerListSort): List<TrackerListEntry> {
        val titles = titlesOf(service, sort)
        val blocked = getTasteProfile.await().blockedGroups
        val aliases = buildRecommendationTagAliasMap(getTagAliases.awaitAll())
        val library = buildMap {
            getFavorites.await().forEach { manga ->
                listOf(manga.title, manga.ogTitle).forEach { putIfAbsent(key(it), manga.id) }
            }
            remove("")
        }
        return titles
            .filter { title -> title.tags.none { resolveRecommendationTagGroup(it, aliases) in blocked } }
            .map { title ->
                TrackerListEntry(title.id, title.titles.first(), title.coverUrl, title.titles.firstNotNullOfOrNull { library[key(it)] })
            }
    }

    private suspend fun titlesOf(service: TrackerListService, sort: TrackerListSort): List<TrackerListTitle> = lock.withLock {
        answers[service to sort]?.takeIf { it.at.elapsedNow() < 6.hours }?.titles
            ?: load(service, sort).also { answers[service to sort] = Answer(time.markNow(), it) }
    }

    private fun key(title: String) = title.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
}
