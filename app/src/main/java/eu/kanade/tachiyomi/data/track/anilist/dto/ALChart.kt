package eu.kanade.tachiyomi.data.track.anilist.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One title of an AniList list such as Trending. [titles] starts with the one to show. */
data class AniListTitle(val id: Long, val titles: List<String>, val coverUrl: String?, val tags: List<String>)

@Serializable
data class ALChart(val data: ALChartData)

@Serializable
data class ALChartData(
    @SerialName("Page")
    val page: ALChartPage,
)

@Serializable
data class ALChartPage(val media: List<ALChartItem?> = emptyList())

@Serializable
data class ALChartItem(
    val id: Long,
    val title: ALChartTitle? = null,
    val coverImage: ALChartCover? = null,
    val genres: List<String?>? = null,
    val tags: List<ALChartTag?>? = null,
    val synonyms: List<String?>? = null,
)

@Serializable
data class ALChartTitle(val romaji: String? = null, val english: String? = null, val native: String? = null)

@Serializable
data class ALChartCover(val large: String? = null)

@Serializable
data class ALChartTag(val name: String? = null)

/** The English name comes first: most sources use it, and tapping a title searches for it. */
fun ALChart.toTitles(): List<AniListTitle> = data.page.media.mapNotNull { item ->
    val titles = listOf(item?.title?.english, item?.title?.romaji, item?.title?.native)
        .plus(item?.synonyms.orEmpty())
        .filterNotNull()
        .filter { it.isNotBlank() }
        .distinct()
    if (item == null || titles.isEmpty()) return@mapNotNull null
    AniListTitle(
        id = item.id,
        titles = titles,
        coverUrl = item.coverImage?.large,
        tags = item.genres.orEmpty().filterNotNull() + item.tags.orEmpty().mapNotNull { it?.name },
    )
}
    .distinctBy { it.id }
