// KMK --> v0.8.24: MangaBaka tracker ported from Mihon (mihonapp/mihon, Apache-2.0) and adapted to Komikku.
package eu.kanade.tachiyomi.data.track.mangabaka

import android.net.Uri
import androidx.core.net.toUri
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.AutomaticTrackerBind
import eu.kanade.tachiyomi.data.track.AutomaticTrackerSearch
import eu.kanade.tachiyomi.data.track.PendingTrackerSignIn
import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaItem
import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaItemResult
import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaListResult
import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaOAuth
import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaSearchResult
import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaUserProfile
import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaUserProfileResponse
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.data.track.newTrackerMutation
import eu.kanade.tachiyomi.network.DELETE
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.PUT
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import eu.kanade.tachiyomi.network.parseAs
import eu.kanade.tachiyomi.util.lang.toLocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import uy.kohesive.injekt.injectLazy
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.time.Duration.Companion.minutes
import tachiyomi.domain.track.model.Track as DomainTrack

class MangaBakaApi(
    private val trackerId: Long,
    baseClient: OkHttpClient,
    interceptor: MangaBakaInterceptor,
) {

    private val json: Json by injectLazy()

    private val client = baseClient.newBuilder().addInterceptor {
        it.request().newBuilder()
            .header("User-Agent", "Komikku v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
            .build()
            .let(it::proceed)
    }
        // KMK: MangaBaka allows 180 requests a minute, and 30 a minute for search
        .rateLimit(permits = DEFAULT_REQUESTS_PER_MINUTE, period = 1.minutes)
        .build()

    private val authClient = client.newBuilder().addInterceptor(interceptor).build()

    private val searchClient = client.newBuilder()
        .rateLimit(permits = SEARCH_REQUESTS_PER_MINUTE, period = 1.minutes)
        .build()

    suspend fun addLibManga(track: Track): Track {
        return withContext(Dispatchers.IO) {
            val automatic = currentCoroutineContext()[AutomaticTrackerBind] != null
            val url = "$LIBRARY_API_URL/${track.remote_id}"
            val body = buildJsonObject {
                if (!automatic) put("is_private", track.private)
                put("state", track.toApiStatus())
                if (track.last_chapter_read > 0.0) {
                    put("progress_chapter", track.last_chapter_read)
                }
                if (track.score > 0) {
                    put("rating", track.score.toInt().coerceIn(0, 100))
                }
                if (track.started_reading_date > 0) {
                    put("start_date", track.started_reading_date.toLocalDate().toString())
                }
                if (track.finished_reading_date > 0) {
                    put("finish_date", track.finished_reading_date.toLocalDate().toString())
                }
            }
                .toString()
                .toRequestBody()

            authClient
                .newTrackerMutation(POST(url, body = body, headers = headersOf("Content-Type", APP_JSON)))
                .awaitSuccess().close()

            // only returns 201 with the body { "status": 201, "data": true }, so no library ID for us
            track
        }
    }

    suspend fun deleteLibManga(track: DomainTrack) {
        withContext(Dispatchers.IO) {
            val url = "$LIBRARY_API_URL/${track.remoteId}"

            authClient
                .newCall(DELETE(url))
                .awaitSuccess().close()
        }
    }

    suspend fun findLibManga(track: Track): Track? {
        return withContext(Dispatchers.IO) {
            with(json) {
                val url = "$LIBRARY_API_URL/${track.remote_id}"
                val userData = try {
                    authClient.newCall(GET(url, cache = CacheControl.FORCE_NETWORK))
                        .awaitSuccess()
                        .parseAs<MangaBakaListResult>()
                        .data
                } catch (e: HttpException) {
                    if (e.code == 404) return@with null
                    throw e
                }

                // Missing series metadata cannot establish that the user's library entry is absent.
                val additionalData = authClient.newCall(GET("$API_BASE_URL/v1/series/${track.remote_id}"))
                    .awaitSuccess()
                    .parseAs<MangaBakaItemResult>()
                    .data

                require(additionalData.id == track.remote_id)
                Track.create(trackerId).apply {
                    remote_id = track.remote_id
                    title = additionalData.chooseBestTitle()
                    status = userData.getStatus()
                    score = userData.rating?.toDouble() ?: 0.0
                    started_reading_date = parseIsoDateAsLocalStartOfDay(userData.startDate) ?: 0
                    finished_reading_date = parseIsoDateAsLocalStartOfDay(userData.finishDate) ?: 0
                    last_chapter_read = userData.progressChapter ?: 0.0
                    private = userData.isPrivate
                }
            }
        }
    }

    suspend fun updateLibManga(track: Track): Track {
        return withContext(Dispatchers.IO) {
            val url = "$LIBRARY_API_URL/${track.remote_id}"
            // PUT replaces the full entry, including privacy. A bulk follow-up cannot safely do this.
            check(currentCoroutineContext()[AutomaticTrackerBind] == null) { "MangaBaka updates require manual sync" }
            // KMK --> The replacement would erase a date that is only blank here, so send back what MangaBaka has.
            val keepStart = !track.start_date_changed && track.started_reading_date <= 0
            val keepFinish = !track.finish_date_changed && track.finished_reading_date <= 0
            val saved = if (keepStart || keepFinish) {
                with(json) {
                    authClient.newCall(GET(url, cache = CacheControl.FORCE_NETWORK))
                        .awaitSuccess()
                        .parseAs<MangaBakaListResult>()
                        .data
                }
            } else {
                null
            }
            // KMK <--
            val body = buildJsonObject {
                put("state", track.toApiStatus())
                put("is_private", track.private)
                if (track.last_chapter_read > 0.0) {
                    put("progress_chapter", track.last_chapter_read)
                } else {
                    put("progress_chapter", null)
                }
                if (track.score > 0) {
                    put("rating", track.score.toInt().coerceIn(0, 100))
                } else {
                    put("rating", null)
                }
                if (track.started_reading_date > 0) {
                    put("start_date", track.started_reading_date.toLocalDate().toString())
                } else {
                    put("start_date", saved?.startDate?.takeIf { keepStart }?.substringBefore("T"))
                }
                if (track.finished_reading_date > 0) {
                    put("finish_date", track.finished_reading_date.toLocalDate().toString())
                } else {
                    put("finish_date", saved?.finishDate?.takeIf { keepFinish }?.substringBefore("T"))
                }
            }
                .toString()
                .toRequestBody()

            authClient
                .newTrackerMutation(PUT(url, body = body, headers = headersOf("Content-Type", APP_JSON)))
                .awaitSuccess().close()

            track
        }
    }

    suspend fun search(search: String): List<TrackSearch> {
        return withContext(Dispatchers.IO) {
            val url = "$API_BASE_URL/v1/series/search".toUri().buildUpon()
                .appendQueryParameter("q", search)
                .appendQueryParameter("type_not", "novel")
                .build()
            with(json) {
                searchClient.newCall(GET(url.toString()))
                    .awaitSuccess()
                    .parseAs<MangaBakaSearchResult>()
                    .also { currentCoroutineContext()[AutomaticTrackerSearch]?.hasMoreResults = it.pagination?.count != it.data.size }
                    .data
                    .map { parseSearchItem(it) }
            }
        }
    }

    private fun parseSearchItem(item: MangaBakaItem): TrackSearch {
        return TrackSearch.create(trackerId).apply {
            remote_id = item.id
            title = item.chooseBestTitle()
            alternativeTitles = item.titles.orEmpty().map { it.title }
            summary = item.description?.trim().orEmpty()
            score = item.rating?.toBigDecimal()?.setScale(2, RoundingMode.HALF_UP)?.toDouble() ?: -1.0
            cover_url = item.cover.x250.x1.orEmpty()
            tracking_url = "$BASE_URL/${item.id}"
            start_date = item.published.startDate.orEmpty()
            publishing_status = item.status
            publishing_type = item.type.replaceFirstChar { c ->
                if (c.isLowerCase()) c.titlecase(Locale.getDefault()) else c.toString()
            }
            authors = item.authors.orEmpty()
            artists = item.artists.orEmpty()
        }
    }

    suspend fun getMangaDetails(id: Int): TrackSearch? {
        return withContext(Dispatchers.IO) {
            val url = "$API_BASE_URL/v1/series".toUri().buildUpon()
                .appendPath(id.toString())
                .build()
            with(json) {
                try {
                    authClient.newCall(GET(url.toString()))
                        .awaitSuccess()
                        .parseAs<MangaBakaItemResult>()
                        .data
                        .let { parseSearchItem(it) }
                } catch (e: HttpException) {
                    if (e.code == 404) {
                        return@with null
                    }
                    throw e
                }
            }
        }
    }

    suspend fun getCurrentUser(): MangaBakaUserProfile {
        return withContext(Dispatchers.IO) {
            with(json) {
                authClient.newCall(GET("$API_BASE_URL/v1/my/profile"))
                    .awaitSuccess()
                    .parseAs<MangaBakaUserProfileResponse>()
                    .data
            }
        }
    }

    suspend fun getAccessToken(code: String, codeVerifier: String): MangaBakaOAuth {
        return withContext(Dispatchers.IO) {
            val formBody = FormBody.Builder()
                .add("client_id", CLIENT_ID)
                .add("code", code)
                .add("code_verifier", codeVerifier)
                .add("code_challenge_method", "S256")
                .add("grant_type", "authorization_code")
                .add("redirect_uri", REDIRECT_URI)
                .add("scope", SCOPES)
                .build()

            with(json) {
                client.newCall(POST("${OAUTH_URL}/token", body = formBody))
                    .awaitSuccess().parseAs()
            }
        }
    }

    private fun parseIsoDateAsLocalStartOfDay(isoDate: String?): Long? {
        // The v1 API returns full ISO 8601 strings with a midnight-UTC-truncated time component, regardless of the
        // actual time of the change made.
        return isoDate
            ?.substringBefore("T")
            ?.let { LocalDate.parse(it) }
            ?.atStartOfDay(ZoneId.systemDefault())
            ?.toInstant()
            ?.toEpochMilli()
    }

    companion object {
        // Komikku registers its own OAuth application with each tracker rather than reusing Mihon's. The ID is
        // supplied at build time (-Pkmk.mangabaka.clientId); without it MangaBaka is hidden from Settings.
        private val CLIENT_ID: String = BuildConfig.MANGABAKA_CLIENT_ID

        val isConfigured: Boolean
            get() = CLIENT_ID.isNotBlank()

        // From mangabaka.org/developers/concepts/rate-limits-and-caching
        internal const val DEFAULT_REQUESTS_PER_MINUTE = 180
        internal const val SEARCH_REQUESTS_PER_MINUTE = 30
        private const val BASE_URL = "https://mangabaka.org"
        private const val API_BASE_URL = "https://api.mangabaka.org"
        private const val LIBRARY_API_URL = "$API_BASE_URL/v1/my/library"
        private const val OAUTH_URL = "$BASE_URL/auth/oauth2"
        private const val SCOPES = "library.read library.write offline_access openid"

        private const val REDIRECT_URI = "komikku://mangabaka-auth"

        private const val APP_JSON = "application/json"

        internal val pendingSignIn = PendingTrackerSignIn()

        fun authUrl(): Uri {
            val request = pendingSignIn.begin()
            return "$OAUTH_URL/authorize".toUri().buildUpon()
                .appendQueryParameter("client_id", CLIENT_ID)
                .appendQueryParameter("code_challenge", request.challenge)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("scope", SCOPES)
                .appendQueryParameter("redirect_uri", REDIRECT_URI)
                .appendQueryParameter("state", request.state)
                .build()
        }

        fun refreshTokenRequest(token: String) = POST(
            "$OAUTH_URL/token",
            body = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("client_id", CLIENT_ID)
                .add("refresh_token", token)
                .add("redirect_uri", REDIRECT_URI)
                .build(),
        )

        // KMK: sign-out revokes the refresh token, as MangaBaka's OAuth guide asks.
        fun revokeTokenRequest(refreshToken: String) = POST(
            "$OAUTH_URL/revoke",
            body = FormBody.Builder()
                .add("client_id", CLIENT_ID)
                .add("token", refreshToken)
                .add("token_type_hint", "refresh_token")
                .build(),
        )
    }
}
// KMK <--
