package exh.recs.trackerlists

import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.jsonMime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Headers.Companion.headersOf
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.core.common.util.lang.withIOContext

/** The public lists of the trackers besides AniList. Never uses an account, so nothing here can change tracking. */
class TrackerListApi(private val client: OkHttpClient, private val json: Json) {

    suspend fun load(service: TrackerListService, sort: TrackerListSort): List<TrackerListTitle> = withIOContext {
        when (service) {
            TrackerListService.ANILIST -> error("AniList has its own request")
            TrackerListService.KITSU -> kitsu(sort)
            TrackerListService.MANGAUPDATES -> TrackerListParser.mangaUpdates(json, text(POST(MANGAUPDATES, headers, body = mangaUpdatesQuery(sort))))
            TrackerListService.MANGABAKA -> TrackerListParser.mangaBaka(json, text(GET(mangaBakaUrl(sort), headers)))
            TrackerListService.SHIKIMORI -> TrackerListParser.shikimori(json, text(POST(SHIKIMORI, headers, body = shikimoriQuery(sort))))
        }
    }

    private suspend fun kitsu(sort: TrackerListSort): List<TrackerListTitle> {
        val url = "$KITSU/manga".toHttpUrl().newBuilder()
            .addQueryParameter("page[limit]", "20")
            .addQueryParameter("include", "categories")
            .addQueryParameter("fields[manga]", "canonicalTitle,titles,abbreviatedTitles,posterImage,ageRating,subtype,categories")
            .addQueryParameter("fields[categories]", "title")
        if (sort != TrackerListSort.TRENDING) {
            url.addQueryParameter("sort", if (sort == TrackerListSort.POPULAR) "popularityRank" else "ratingRank")
            return TrackerListParser.kitsu(json, text(GET(url.build(), headers)))
        }
        // The trending list comes without tags, so ask for the same manga again with them.
        val ids = TrackerListParser.kitsuIds(json, text(GET("$KITSU/trending/manga?limit=20", headers)))
        if (ids.isEmpty()) return emptyList()
        val titles = TrackerListParser.kitsu(json, text(GET(url.addQueryParameter("filter[id]", ids.joinToString(",")).build(), headers)))
        return titles.sortedBy { ids.indexOf(it.id) }
    }

    private suspend fun text(request: Request): String = client.newCall(request).awaitSuccess().use { it.body.string() }

    private fun mangaUpdatesQuery(sort: TrackerListSort) = buildJsonObject {
        put("orderby", if (sort == TrackerListSort.TRENDING) "week_pos" else "rating")
        put("perpage", 30)
        putJsonArray("exclude_genre") {
            add("Hentai")
            add("Adult")
        }
    }.toString().toRequestBody(jsonMime)

    private fun mangaBakaUrl(sort: TrackerListSort): HttpUrl = "https://api.mangabaka.org/v1/series/search".toHttpUrl().newBuilder()
        .addQueryParameter(
            "sort_by",
            when (sort) {
                TrackerListSort.TRENDING -> "trending_7d"
                TrackerListSort.POPULAR -> "popularity_asc"
                TrackerListSort.TOP_RATED -> "score_desc"
            },
        )
        .addQueryParameter("limit", "30")
        .addQueryParameter("type_not", "novel")
        .addQueryParameter("content_rating", "safe")
        .addQueryParameter("content_rating", "suggestive")
        .build()

    private fun shikimoriQuery(sort: TrackerListSort) = buildJsonObject {
        val order = if (sort == TrackerListSort.POPULAR) "popularity" else "ranked"
        put(
            "query",
            """{mangas(limit:30,order:$order,censored:true,kind:"manga,manhwa,manhua,one_shot"){""" +
                "id name english japanese synonyms isCensored poster{mainUrl} genres{name}}}",
        )
    }.toString().toRequestBody(jsonMime)

    private companion object {
        const val KITSU = "https://kitsu.app/api/edge"
        const val MANGAUPDATES = "https://api.mangaupdates.com/v1/series/search"
        const val SHIKIMORI = "https://shikimori.io/api/graphql"
        val headers = headersOf("User-Agent", "Komikku v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
    }
}

/** Reads the answers. Adult titles and novels stay out even if the tracker ignores what was asked. */
internal object TrackerListParser {
    fun kitsuIds(json: Json, body: String): List<Long> =
        json.decodeFromString<KitsuList>(body).data.mapNotNull { it.id.toLongOrNull() }

    fun kitsu(json: Json, body: String): List<TrackerListTitle> {
        val answer = json.decodeFromString<KitsuList>(body)
        val categories = answer.included.associate { it.id to it.attributes?.title }
        return answer.data.mapNotNull { item ->
            val manga = item.attributes ?: return@mapNotNull null
            if (manga.ageRating == "R18" || manga.subtype == "novel") return@mapNotNull null
            title(
                id = item.id.toLongOrNull(),
                names = listOf(manga.titles?.get("en"), manga.titles?.get("en_us"), manga.canonicalTitle) +
                    manga.titles?.values.orEmpty() + manga.abbreviatedTitles.orEmpty(),
                cover = manga.posterImage?.get("medium").text(),
                tags = item.relationships?.categories?.data.orEmpty().map { categories[it.id] },
            )
        }.distinctBy { it.id }
    }

    fun mangaUpdates(json: Json, body: String): List<TrackerListTitle> =
        json.decodeFromString<MangaUpdatesList>(body).results.mapNotNull { (manga) ->
            val genres = manga.genres.orEmpty().map { it.genre }
            if (manga.type == "Novel" || genres.any { it == "Hentai" || it == "Adult" }) return@mapNotNull null
            title(manga.id, listOf(manga.title), manga.image?.url?.original, genres)
        }.distinctBy { it.id }

    fun mangaBaka(json: Json, body: String): List<TrackerListTitle> =
        json.decodeFromString<MangaBakaList>(body).data.mapNotNull { manga ->
            if (manga.type == "novel" || manga.contentRating !in setOf("safe", "suggestive")) return@mapNotNull null
            title(
                id = manga.id,
                names = listOf(manga.title, manga.romanizedTitle, manga.nativeTitle),
                cover = ((manga.cover?.get("x250") as? JsonObject)?.get("x2")).text(),
                tags = manga.genres.orEmpty() + manga.tags.orEmpty(),
            )
        }.distinctBy { it.id }

    fun shikimori(json: Json, body: String): List<TrackerListTitle> =
        json.decodeFromString<ShikimoriList>(body).data.mangas.mapNotNull { manga ->
            if (manga.isCensored == true) return@mapNotNull null
            title(
                id = manga.id.toLongOrNull(),
                names = listOf(manga.english, manga.name, manga.japanese) + manga.synonyms.orEmpty(),
                cover = manga.poster?.mainUrl,
                tags = manga.genres.orEmpty().map { it.name },
            )
        }.distinctBy { it.id }

    private fun title(id: Long?, names: List<String?>, cover: String?, tags: List<String?>): TrackerListTitle? {
        val titles = names.mapNotNull { it?.trim()?.ifEmpty { null } }.distinct()
        return if (id == null || titles.isEmpty()) null else TrackerListTitle(id, titles, cover, tags.filterNotNull())
    }

    private fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull

    @Serializable
    private class KitsuList(val data: List<KitsuItem> = emptyList(), val included: List<KitsuItem> = emptyList())

    @Serializable
    private class KitsuItem(val id: String, val attributes: KitsuAttributes? = null, val relationships: KitsuRelations? = null)

    @Serializable
    private class KitsuAttributes(
        val title: String? = null,
        val canonicalTitle: String? = null,
        val titles: Map<String, String?>? = null,
        val abbreviatedTitles: List<String?>? = null,
        val posterImage: JsonObject? = null,
        val ageRating: String? = null,
        val subtype: String? = null,
    )

    @Serializable
    private class KitsuRelations(val categories: KitsuCategories? = null)

    @Serializable
    private class KitsuCategories(val data: List<KitsuCategory>? = null)

    @Serializable
    private class KitsuCategory(val id: String)

    @Serializable
    private class MangaUpdatesList(val results: List<MangaUpdatesResult> = emptyList())

    @Serializable
    private data class MangaUpdatesResult(val record: MangaUpdatesManga)

    @Serializable
    private class MangaUpdatesManga(
        @SerialName("series_id") val id: Long,
        val title: String? = null,
        val type: String? = null,
        val image: MangaUpdatesImage? = null,
        val genres: List<MangaUpdatesGenre>? = null,
    )

    @Serializable
    private class MangaUpdatesImage(val url: MangaUpdatesUrl? = null)

    @Serializable
    private class MangaUpdatesUrl(val original: String? = null)

    @Serializable
    private class MangaUpdatesGenre(val genre: String? = null)

    @Serializable
    private class MangaBakaList(val data: List<MangaBakaManga> = emptyList())

    @Serializable
    private class MangaBakaManga(
        val id: Long,
        val title: String? = null,
        @SerialName("romanized_title") val romanizedTitle: String? = null,
        @SerialName("native_title") val nativeTitle: String? = null,
        @SerialName("content_rating") val contentRating: String? = null,
        val type: String? = null,
        val cover: JsonObject? = null,
        val genres: List<String?>? = null,
        val tags: List<String?>? = null,
    )

    @Serializable
    private class ShikimoriList(val data: ShikimoriData)

    @Serializable
    private class ShikimoriData(val mangas: List<ShikimoriManga> = emptyList())

    @Serializable
    private class ShikimoriManga(
        val id: String,
        val name: String? = null,
        val english: String? = null,
        val japanese: String? = null,
        val synonyms: List<String?>? = null,
        val isCensored: Boolean? = null,
        val poster: ShikimoriPoster? = null,
        val genres: List<ShikimoriGenre>? = null,
    )

    @Serializable
    private class ShikimoriPoster(val mainUrl: String? = null)

    @Serializable
    private class ShikimoriGenre(val name: String? = null)
}
