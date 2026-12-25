// KMK --> v0.9.6: Comick tracker ported from Mihon (mihonapp/mihon, Apache-2.0) and adapted to Komikku.
package eu.kanade.tachiyomi.data.track.comick

import android.net.Uri
import androidx.core.net.toUri
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.AutomaticTrackerSearch
import eu.kanade.tachiyomi.data.track.PendingTrackerSignIn
import eu.kanade.tachiyomi.data.track.comick.dto.ComickLibraryEntry
import eu.kanade.tachiyomi.data.track.comick.dto.ComickOAuth
import eu.kanade.tachiyomi.data.track.comick.dto.ComickSearchResult
import eu.kanade.tachiyomi.data.track.comick.dto.ComickTitleLookupResult
import eu.kanade.tachiyomi.data.track.comick.dto.ComickUser
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.data.track.newTrackerMutation
import eu.kanade.tachiyomi.network.DELETE
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.PUT
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.interceptor.rateLimit
import eu.kanade.tachiyomi.network.jsonMime
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import uy.kohesive.injekt.injectLazy
import java.math.RoundingMode
import kotlin.time.Duration.Companion.minutes
import tachiyomi.domain.track.model.Track as DomainTrack

class ComickApi(
    private val trackerId: Long,
    baseClient: OkHttpClient,
    interceptor: ComickInterceptor,
) {

    private val json: Json by injectLazy()

    private val client = baseClient.newBuilder()
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        // Comick allows 60 library requests a minute per app and user; stay just under it.
        .rateLimit(permits = REQUESTS_PER_MINUTE, period = 1.minutes)
        .addInterceptor {
            it.request().newBuilder()
                .header("User-Agent", "Komikku v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
                .header("Accept", jsonMime.toString())
                .build()
                .let(it::proceed)
        }.build()

    private val authClient = client.newBuilder()
        .addInterceptor(interceptor)
        .build()

    private fun libraryUrl(remoteId: Long): String =
        "$RESOURCE_URL/me/library".toUri().buildUpon().appendPath(remoteId.toHid()).build().toString()

    suspend fun addLibManga(track: Track): Track {
        return withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("status", track.status.toApiListStatus())
                if (track.last_chapter_read > 0) {
                    putJsonObject("progress") { put("number", track.last_chapter_read.toProgressNumber()) }
                } else {
                    put("progress", null)
                }
                putRating(track.score)
            }
                .toString()
                .toRequestBody(jsonMime)

            authClient
                .newTrackerMutation(PUT(libraryUrl(track.remote_id), body = body))
                .awaitSuccess()
                .close()

            // Only returns the same data back with nothing additionally useful.
            track
        }
    }

    suspend fun deleteLibManga(track: DomainTrack) {
        withContext(Dispatchers.IO) {
            authClient
                .newCall(DELETE(libraryUrl(track.remoteId), body = RequestBody.EMPTY))
                .awaitSuccess()
                .close()
        }
    }

    suspend fun findLibManga(track: Track): Track? {
        return withContext(Dispatchers.IO) {
            with(json) {
                try {
                    authClient.newCall(GET(libraryUrl(track.remote_id), cache = CacheControl.FORCE_NETWORK))
                        .awaitSuccess()
                        .parseAs<ComickLibraryEntry>()
                        .toTrack(trackerId)
                } catch (e: HttpException) {
                    if (e.code == 404) return@with null
                    throw e
                }
            }
        }
    }

    suspend fun updateLibManga(track: Track, statusOnly: Boolean = false): Track {
        return withContext(Dispatchers.IO) {
            val body = libraryPatch(track, statusOnly).toString().toRequestBody(jsonMime)

            val request = Request.Builder()
                .url(libraryUrl(track.remote_id))
                .patch(body)
                .build()

            authClient.newTrackerMutation(request)
                .awaitSuccess()
                .close()

            // Only returns the same data back with nothing additionally useful.
            track
        }
    }

    suspend fun search(search: String): List<TrackSearch> {
        return withContext(Dispatchers.IO) {
            // Comick refuses a query over 100 characters.
            val query = search.take(MAX_QUERY_LENGTH)
            currentCoroutineContext()[AutomaticTrackerSearch]?.submittedQuery = query
            val url = "$RESOURCE_URL/titles".toUri().buildUpon()
                .appendQueryParameter("q", query)
                .appendQueryParameter("media_type", "manga")
                .appendQueryParameter("limit", SEARCH_LIMIT.toString())
                .build()

            with(json) {
                authClient.newCall(GET(url.toString()))
                    .awaitSuccess()
                    .parseAs<ComickSearchResult>()
                    .data
                    .also { currentCoroutineContext()[AutomaticTrackerSearch]?.hasMoreResults = it.size >= SEARCH_LIMIT }
                    .mapNotNull { item -> runCatching { item.toTrackSearch(trackerId) }.getOrNull() }
            }
        }
    }

    suspend fun getMangaDetails(hid: String): TrackSearch? {
        return withContext(Dispatchers.IO) {
            val url = "$RESOURCE_URL/titles".toUri().buildUpon()
                .appendPath(hid)
                .build()

            with(json) {
                try {
                    authClient.newCall(GET(url.toString()))
                        .awaitSuccess()
                        .parseAs<ComickTitleLookupResult>()
                        .data
                        .toTrackSearch(trackerId)
                } catch (e: HttpException) {
                    if (e.code == 404) return@with null
                    throw e
                }
            }
        }
    }

    suspend fun getCurrentUser(): ComickUser {
        return withContext(Dispatchers.IO) {
            with(json) {
                authClient.newCall(GET("$RESOURCE_URL/me"))
                    .awaitSuccess()
                    .parseAs<ComickUser>()
            }
        }
    }

    /**
     * @throws ComickMissingScopesException when the user didn't grant offline_access or library:write
     */
    suspend fun getAccessToken(code: String, codeVerifier: String): ComickOAuth {
        return withContext(Dispatchers.IO) {
            val formBody = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("client_id", CLIENT_ID)
                .add("code", code)
                .add("redirect_uri", REDIRECT_URI)
                .add("code_verifier", codeVerifier)
                .add("resource", RESOURCE_URL)
                .build()

            val body = client.newCall(POST("$OAUTH_URL/token", body = formBody))
                .awaitSuccess()
                .use { it.body.string() }
            return@withContext ComickOAuth.decode(json, body)
        }
    }

    companion object {
        // Komikku registers its own app with each tracker rather than reusing Mihon's. The ID is supplied at build time
        // (-Pkmk.comick.clientId); without it Comick is hidden from Settings.
        private val CLIENT_ID: String = BuildConfig.COMICK_CLIENT_ID

        val isConfigured: Boolean
            get() = CLIENT_ID.isNotBlank()

        // Comick requires a reverse-domain scheme for native apps. Each build's package is unique, so the release,
        // the development build and other Komikku apps never answer each other's sign-in.
        internal val REDIRECT_URI: String = "${BuildConfig.APPLICATION_ID}:/comick-auth"

        internal fun isCallback(url: String): Boolean =
            url.substringBefore('?') == REDIRECT_URI && '#' !in url

        internal const val REQUESTS_PER_MINUTE = 55
        private const val MAX_QUERY_LENGTH = 100
        private const val SEARCH_LIMIT = 20

        internal const val LIBRARY_WRITE_SCOPE = "library:write"
        internal const val SCOPES = "library:read $LIBRARY_WRITE_SCOPE offline_access"

        private const val OAUTH_URL = "https://comick.dev/api/auth/oauth2"
        private const val API_BASE_URL = "https://api.comick.dev"
        private const val RESOURCE_URL = "$API_BASE_URL/integrations/v1"

        internal val pendingSignIn = PendingTrackerSignIn()

        fun authUrl(): Uri {
            val request = pendingSignIn.begin()
            return "$OAUTH_URL/authorize".toUri().buildUpon()
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("client_id", CLIENT_ID)
                .appendQueryParameter("redirect_uri", REDIRECT_URI)
                .appendQueryParameter("scope", SCOPES)
                .appendQueryParameter("resource", RESOURCE_URL)
                .appendQueryParameter("state", request.state)
                .appendQueryParameter("code_challenge", request.challenge)
                .appendQueryParameter("code_challenge_method", "S256")
                // KMK: once access was approved, Comick redirects straight to the app. Its service worker fails on that
                // redirect and shows "ComicK needs a reload" instead, so always ask for the approval page.
                .appendQueryParameter("prompt", "consent")
                .build()
        }

        fun refreshTokenRequest(refreshToken: String) = POST(
            "$OAUTH_URL/token",
            body = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("client_id", CLIENT_ID)
                .add("refresh_token", refreshToken)
                .add("resource", RESOURCE_URL)
                .build(),
            headers = headersOf("Accept", jsonMime.toString()),
        )

        // KMK: sign-out revokes the refresh token, as comick.dev/docs/refresh-and-disconnect asks.
        fun revokeRequests(token: ComickOAuth) = listOf(
            revokeRequest(token.refreshToken, "refresh_token"),
            revokeRequest(token.accessToken, "access_token"),
        )

        private fun revokeRequest(value: String, hint: String) = POST(
            "$OAUTH_URL/revoke",
            body = FormBody.Builder()
                .add("client_id", CLIENT_ID)
                .add("token", value)
                .add("token_type_hint", hint)
                .build(),
        )

        internal fun libraryPatch(track: Track, statusOnly: Boolean) = buildJsonObject {
            put("status", track.status.toApiListStatus())
            if (!statusOnly) {
                putRating(track.score)
                putJsonObject("progress") { put("number", track.last_chapter_read.toProgressNumber()) }
            }
        }

        /** Comick wants progress as a chapter number in text, such as "12.5" or "0". */
        internal fun Double.toProgressNumber(): String =
            toBigDecimal().setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

        /**
         * Ratings are whole numbers from 1 to 10, or null to clear. A decimal score imported from Comick isn't sent
         * back, so it stays as it is on Comick until the user picks a new score.
         */
        internal fun JsonObjectBuilder.putRating(score: Double) {
            when {
                score <= 0.0 -> put("rating", null)
                score % 1.0 == 0.0 -> put("rating", score.toInt().coerceIn(1, 10))
            }
        }
    }
}
// KMK <--
