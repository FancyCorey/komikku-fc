package exh.recs.anilist

import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.data.track.anilist.dto.AniListTitle
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.taste.interactor.GetTagAliases
import tachiyomi.domain.taste.interactor.GetTasteProfile
import tachiyomi.domain.taste.interactor.buildRecommendationTagAliasMap
import tachiyomi.domain.taste.interactor.resolveRecommendationTagGroup
import tachiyomi.i18n.MR
import tachiyomi.i18n.kmk.KMR
import java.util.Locale
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeMark
import kotlin.time.TimeSource

enum class AniListChart(val sort: String, val label: StringResource) {
    TRENDING("TRENDING_DESC", KMR.strings.for_you_anilist_trending),
    POPULAR("POPULARITY_DESC", MR.strings.popular),
    TOP_RATED("SCORE_DESC", KMR.strings.for_you_anilist_top_rated),
}

/** @param mangaId the copy in the library, or null without one. */
data class AniListChartEntry(val id: Long, val title: String, val coverUrl: String?, val mangaId: Long?)

/** What many people read, from AniList's public lists. Tags the user blocked in For You stay out here too. */
class GetAniListChart(
    private val getFavorites: GetFavorites,
    private val getTasteProfile: GetTasteProfile,
    private val getTagAliases: GetTagAliases,
    private val time: TimeSource = TimeSource.Monotonic,
    private val load: suspend (sort: String) -> List<AniListTitle>,
) {
    private class Answer(val at: TimeMark, val titles: List<AniListTitle>)

    private val answers = mutableMapOf<AniListChart, Answer>()
    private val lock = Mutex()

    suspend fun await(chart: AniListChart): List<AniListChartEntry> {
        val titles = titlesOf(chart)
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
                AniListChartEntry(title.id, title.titles.first(), title.coverUrl, title.titles.firstNotNullOfOrNull { library[key(it)] })
            }
    }

    private suspend fun titlesOf(chart: AniListChart): List<AniListTitle> = lock.withLock {
        answers[chart]?.takeIf { it.at.elapsedNow() < 6.hours }?.titles
            ?: load(chart.sort).also { answers[chart] = Answer(time.markNow(), it) }
    }

    private fun key(title: String) = title.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
}
