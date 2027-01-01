package eu.kanade.tachiyomi.data.track.anilist

import android.net.Uri
import androidx.core.net.toUri
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.AutomaticTrackerBind
import eu.kanade.tachiyomi.data.track.AutomaticTrackerSearch
import eu.kanade.tachiyomi.data.track.StoryRelation
import eu.kanade.tachiyomi.data.track.anilist.dto.ALAddMangaResult
import eu.kanade.tachiyomi.data.track.anilist.dto.ALChart
import eu.kanade.tachiyomi.data.track.anilist.dto.ALCurrentUserResult
import eu.kanade.tachiyomi.data.track.anilist.dto.ALError
import eu.kanade.tachiyomi.data.track.anilist.dto.ALIdSearchResult
import eu.kanade.tachiyomi.data.track.anilist.dto.ALMangaMetadata
import eu.kanade.tachiyomi.data.track.anilist.dto.ALOAuth
import eu.kanade.tachiyomi.data.track.anilist.dto.ALRelations
import eu.kanade.tachiyomi.data.track.anilist.dto.ALSearchResult
import eu.kanade.tachiyomi.data.track.anilist.dto.ALUserListMangaQueryResult
import eu.kanade.tachiyomi.data.track.anilist.dto.toStoryRelations
import eu.kanade.tachiyomi.data.track.anilist.dto.toTitles
import eu.kanade.tachiyomi.data.track.model.TrackMangaMetadata
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.data.track.newTrackerMutation
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import eu.kanade.tachiyomi.network.jsonMime
import eu.kanade.tachiyomi.network.parseAs
import eu.kanade.tachiyomi.util.lang.htmlDecode
import exh.recs.trackerlists.TrackerListTitle
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import tachiyomi.core.common.util.lang.withIOContext
import uy.kohesive.injekt.injectLazy
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.time.Duration.Companion.minutes
import tachiyomi.domain.track.model.Track as DomainTrack

class AnilistApi(val client: OkHttpClient, interceptor: AnilistInterceptor) {

    private val json: Json by injectLazy()

    private val authClient = client.newBuilder()
        .addInterceptor(interceptor)
        .rateLimit(permits = 85, period = 1.minutes)
        .build()

    // KMK -->
    private suspend fun Call.awaitALSuccess(): Response {
        val callStack = Exception().stackTrace.run { copyOfRange(1, size) }
        val response = try {
            await()
        } catch (e: java.io.IOException) {
            e.stackTrace = callStack
            throw e
        }
        try {
            response.parseALError()
        } catch (e: Exception) {
            response.close()
            e.stackTrace = callStack
            throw e
        }
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            throw eu.kanade.tachiyomi.network.HttpException(code).apply { stackTrace = callStack }
        }
        return response
    }

    private fun Response.parseALError() {
        val bodyString = try {
            peekBody(1024 * 1024).string()
        } catch (_: Exception) {
            return
        }
        val errorObj = try {
            json.decodeFromString<ALError>(bodyString)
        } catch (_: Exception) {
            null
        }

        errorObj?.errors?.firstOrNull()?.let {
            val msg = it.message
            if (msg.contains("Invalid token") || it.status == 401) {
                throw Exception("AniList token expired, please login again")
            }
            throw Exception(msg)
        }
    }
    // KMK <--

    suspend fun addLibManga(track: Track): Track {
        return withIOContext {
            // Omit the optional GraphQL variable even on upsert: privacy may have changed since lookup.
            val automatic = currentCoroutineContext()[AutomaticTrackerBind] != null
            val query = $$"""
            |mutation AddManga($mangaId: Int, $progress: Int, $status: MediaListStatus, $private: Boolean) {
                |SaveMediaListEntry (mediaId: $mangaId, progress: $progress, status: $status, private: $private) {
                |   id
                |   status
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("mangaId", track.remote_id)
                    put("progress", track.last_chapter_read.toInt())
                    put("status", track.toApiStatus())
                    if (!automatic) put("private", track.private)
                }
            }
            with(json) {
                authClient.newTrackerMutation(
                    POST(
                        API_URL,
                        body = payload.toString().toRequestBody(jsonMime),
                    ),
                )
                    .awaitALSuccess()
                    .parseAs<ALAddMangaResult>()
                    .let {
                        track.library_id = it.data.entry.id
                        track
                    }
            }
        }
    }

    suspend fun updateLibManga(track: Track): Track {
        return withIOContext {
            // Omit the optional GraphQL variable even on upsert: privacy may have changed since lookup.
            val automatic = currentCoroutineContext()[AutomaticTrackerBind] != null
            val query = $$"""
            |mutation UpdateManga(
                |$listId: Int, $progress: Int, $status: MediaListStatus, $private: Boolean,
                |$score: Int, $startedAt: FuzzyDateInput, $completedAt: FuzzyDateInput
            |) {
                |SaveMediaListEntry(
                    |id: $listId, progress: $progress, status: $status, private: $private,
                    |scoreRaw: $score, startedAt: $startedAt, completedAt: $completedAt
                |) {
                    |id
                    |status
                    |progress
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("listId", track.library_id)
                    put("progress", track.last_chapter_read.toInt())
                    put("status", track.toApiStatus())
                    put("score", track.score.toInt())
                    // KMK: a date left out stays as it is on AniList, including one without a day or month
                    if (track.start_date_changed) put("startedAt", createDate(track.started_reading_date))
                    if (track.finish_date_changed) put("completedAt", createDate(track.finished_reading_date))
                    if (!automatic) put("private", track.private)
                }
            }
            authClient.newTrackerMutation(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
                // KMK -->
                .awaitALSuccess()
                .close()
            // KMK <--
            track
        }
    }

    suspend fun deleteLibManga(listId: Long) {
        withIOContext {
            val query = $$"""
            |mutation DeleteManga($listId: Int) {
                |DeleteMediaListEntry(id: $listId) {
                    |deleted
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("listId", listId)
                }
            }
            authClient.newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
                // KMK -->
                .awaitALSuccess()
                .close()
            // KMK <--
        }
    }

    suspend fun search(search: String): List<TrackSearch> {
        return withIOContext {
            val query = $$"""
            |query Search($query: String) {
                |Page (perPage: 50) {
                    |pageInfo { hasNextPage }
                    |media(search: $query, type: MANGA, format_not_in: [NOVEL]) {
                        |id
                        |staff {
                            |edges {
                                |role
                                |id
                                |node {
                                    |name {
                                        |full
                                        |userPreferred
                                        |native
                                    |}
                                |}
                            |}
                        |}
                        |title {
                            |userPreferred
                            |romaji
                            |english
                            |native
                        |}
                        |synonyms
                        |coverImage {
                            |large
                        |}
                        |format
                        |status
                        |chapters
                        |description
                        |startDate {
                            |year
                            |month
                            |day
                        |}
                        |averageScore
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("query", search)
                }
            }
            with(json) {
                authClient.newCall(
                    POST(
                        API_URL,
                        body = payload.toString().toRequestBody(jsonMime),
                    ),
                )
                    .awaitALSuccess()
                    .parseAs<ALSearchResult>()
                    .data.page
                    .let { page ->
                        currentCoroutineContext()[AutomaticTrackerSearch]?.hasMoreResults = page.pageInfo?.hasNextPage != false
                        page.media.map { it.toALManga().toTrack() }
                    }
            }
        }
    }

    suspend fun findLibManga(track: Track, userid: Int): Track? {
        return withIOContext {
            val query = $$"""
            |query ($id: Int!, $manga_id: Int!) {
                |Page {
                    |mediaList(userId: $id, type: MANGA, mediaId: $manga_id) {
                        |id
                        |status
                        |scoreRaw: score(format: POINT_100)
                        |progress
                        |private
                        |startedAt {
                            |year
                            |month
                            |day
                        |}
                        |completedAt {
                            |year
                            |month
                            |day
                        |}
                        |media {
                            |id
                            |title {
                                |userPreferred
                            |}
                            |coverImage {
                                |large
                            |}
                            |format
                            |status
                            |chapters
                            |description
                            |startDate {
                                |year
                                |month
                                |day
                            |}
                            |staff {
                                |edges {
                                    |role
                                    |id
                                    |node {
                                        |name {
                                            |full
                                            |userPreferred
                                            |native
                                        |}
                                    |}
                                |}
                            |}
                        |}
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("id", userid)
                    put("manga_id", track.remote_id)
                }
            }
            with(json) {
                authClient.newCall(
                    POST(
                        API_URL,
                        body = payload.toString().toRequestBody(jsonMime),
                    ),
                )
                    .awaitALSuccess()
                    .parseAs<ALUserListMangaQueryResult>()
                    .data.page.mediaList
                    .map { it.toALUserManga() }
                    .firstOrNull()
                    ?.toTrack()
            }
        }
    }

    suspend fun getLibManga(track: Track, userId: Int): Track {
        return findLibManga(track, userId) ?: throw Exception("Could not find manga")
    }

    fun createOAuth(token: String): ALOAuth {
        return ALOAuth(token, "Bearer", System.currentTimeMillis() + 31536000000, 31536000000)
    }

    suspend fun getCurrentUser(accessToken: String): Pair<Int, String> {
        return withIOContext {
            val query = """
            |query User {
                |Viewer {
                    |id
                    |mediaListOptions {
                        |scoreFormat
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
            }
            with(json) {
                val loginClient = client.newBuilder()
                    .addInterceptor { chain ->
                        val viewerRequest = chain.request().newBuilder()
                            .header("Authorization", "Bearer $accessToken")
                            .header("User-Agent", "Komikku v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
                            .build()
                        chain.proceed(viewerRequest)
                    }
                    .rateLimit(permits = 85, period = 1.minutes)
                    .build()
                loginClient.newCall(
                    POST(
                        API_URL,
                        body = payload.toString().toRequestBody(jsonMime),
                    ),
                )
                    .awaitALSuccess()
                    .parseAs<ALCurrentUserResult>()
                    .let {
                        val viewer = it.data.viewer
                        Pair(viewer.id, viewer.mediaListOptions.scoreFormat)
                    }
            }
        }
    }

    suspend fun getMangaMetadata(track: DomainTrack): TrackMangaMetadata {
        return withIOContext {
            val query = $$"""
            |query ($mangaId: Int!) {
                |Media (id: $mangaId) {
                    |id
                    |title {
                        |userPreferred
                    |}
                    |coverImage {
                        |large
                    |}
                    |description
                    |staff {
                        |edges {
                            |role
                            |id
                            |node {
                                |name {
                                    |full
                                    |userPreferred
                                    |native
                                |}
                            |}
                        |}
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("mangaId", track.remoteId)
                }
            }
            with(json) {
                authClient.newCall(
                    POST(
                        API_URL,
                        body = payload.toString().toRequestBody(jsonMime),
                    ),
                )
                    .awaitALSuccess()
                    .parseAs<ALMangaMetadata>()
                    .let { metadata ->
                        val media = metadata.data.media
                        TrackMangaMetadata(
                            remoteId = media.id,
                            title = media.title.userPreferred,
                            thumbnailUrl = media.coverImage.large,
                            description = media.description?.htmlDecode()?.ifEmpty { null },
                            authors = media.staff.edges
                                .filter { "Story" in it.role }
                                .mapNotNull { it.node.name() }
                                .joinToString(", ")
                                .ifEmpty { null },
                            artists = media.staff.edges
                                .filter { "Art" in it.role }
                                .mapNotNull { it.node.name() }
                                .joinToString(", ")
                                .ifEmpty { null },
                        )
                    }
            }
        }
    }

    // KMK -->
    /** The first titles of a public list. It works without an account, so none is sent. */
    suspend fun getChart(sort: String): List<TrackerListTitle> {
        return withIOContext {
            val query = $$"""
            |query ($sort: [MediaSort]) {
                |Page (perPage: 30) {
                    |media(sort: $sort, type: MANGA, format_not_in: [NOVEL], isAdult: false) {
                        |id
                        |title {
                            |romaji
                            |english
                            |native
                        |}
                        |synonyms
                        |coverImage {
                            |large
                        |}
                        |genres
                        |tags {
                            |name
                        |}
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("sort", sort)
                }
            }
            with(json) {
                client.newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
                    .awaitALSuccess()
                    .parseAs<ALChart>()
                    .toTitles()
            }
        }
    }

    suspend fun getStoryRelations(mangaId: Long): List<StoryRelation> {
        return withIOContext {
            val query = $$"""
            |query ($mangaId: Int!) {
                |Media (id: $mangaId) {
                    |relations {
                        |edges {
                            |relationType(version: 2)
                            |node {
                                |id
                                |type
                                |format
                                |title {
                                    |userPreferred
                                |}
                            |}
                        |}
                    |}
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("mangaId", mangaId)
                }
            }
            with(json) {
                authClient.newCall(POST(API_URL, body = payload.toString().toRequestBody(jsonMime)))
                    .awaitALSuccess()
                    .parseAs<ALRelations>()
                    .toStoryRelations()
            }
        }
    }
    // KMK <--

    // SY -->
    suspend fun searchById(id: String): TrackSearch {
        return withIOContext {
            val query = $$"""
            |query ($mangaId: Int!) {
                |Media (id: $mangaId) {
                    |id
                    |title {
                        |userPreferred
                    |}
                    |coverImage {
                        |large
                    |}
                    |format
                    |status
                    |chapters
                    |description
                    |startDate {
                        |year
                        |month
                        |day
                    |}
                    |averageScore
                |}
            |}
            |
            """.trimMargin()
            val payload = buildJsonObject {
                put("query", query)
                putJsonObject("variables") {
                    put("mangaId", id)
                }
            }
            with(json) {
                authClient.newCall(
                    POST(
                        API_URL,
                        body = payload.toString().toRequestBody(jsonMime),
                    ),
                )
                    .awaitALSuccess()
                    .parseAs<ALIdSearchResult>()
                    .data.media
                    .toALManga()
                    .toTrack()
            }
        }
    }
    // SY <--

    private fun createDate(dateValue: Long): JsonObject {
        if (dateValue == 0L) {
            return buildJsonObject {
                put("year", JsonNull)
                put("month", JsonNull)
                put("day", JsonNull)
            }
        }

        val dateTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(dateValue), ZoneId.systemDefault())
        return buildJsonObject {
            put("year", dateTime.year)
            put("month", dateTime.monthValue)
            put("day", dateTime.dayOfMonth)
        }
    }

    companion object {
        // Registered under KMK's MAL account
        private const val CLIENT_ID = "16801"
        private const val API_URL = "https://graphql.anilist.co/"
        private const val BASE_URL = "https://anilist.co/api/v2/"
        private const val BASE_MANGA_URL = "https://anilist.co/manga/"

        fun mangaUrl(mediaId: Long): String {
            return BASE_MANGA_URL + mediaId
        }

        fun authUrl(): Uri = "${BASE_URL}oauth/authorize".toUri().buildUpon()
            .appendQueryParameter("client_id", CLIENT_ID)
            .appendQueryParameter("response_type", "token")
            .build()
    }
}
