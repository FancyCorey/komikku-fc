// KMK --> v0.9.6: Comick tracker ported from Mihon (mihonapp/mihon, Apache-2.0) and adapted to Komikku.
package eu.kanade.tachiyomi.data.track.comick

import eu.kanade.tachiyomi.data.track.comick.dto.ComickOAuth
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import uy.kohesive.injekt.injectLazy
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Adds the Comick sign-in to each request. Follows comick.dev/docs/refresh-and-disconnect: one refresh at a time,
 * the rotated tokens saved together, a refused API call refreshed and retried once, and a refused refresh treated as
 * signed out instead of retried.
 */
class ComickInterceptor(
    private val comick: Comick,
    private val login: ComickOAuth? = null,
) : Interceptor {

    private val json: Json by injectLazy()
    private val refreshLock = Any()
    private var oauth: ComickOAuth? = login ?: comick.restoreToken()

    // Changes on every sign-in and sign-out. A request only refreshes, retries or signs out within the session it
    // started in, so one account's request never runs as, or signs out, a later account.
    private var session = 0L

    @Volatile
    private var retryAt = 0L

    private fun checkBackoff() {
        if (System.currentTimeMillis() < retryAt) throw IOException("Comick is busy. Try again later.")
    }

    // Fail fast rather than sleeping on a network thread or replaying a library write.
    private fun Response.observeBackoff(): Response {
        if (code == 429 || code == 503) {
            val now = System.currentTimeMillis()
            val after = header("Retry-After")
            val until = after?.toLongOrNull()?.takeIf { it in 0L..Int.MAX_VALUE.toLong() }?.let { now + it * 1000 }
                ?: after?.let {
                    runCatching {
                        ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                    }.getOrNull()
                }
            synchronized(this@ComickInterceptor) {
                retryAt = maxOf(retryAt, until ?: (now + 60_000))
            }
        }
        return this
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        checkBackoff()
        val originalRequest = chain.request()
        val (current, started) = synchronized(this) { oauth to session }
        current ?: throw IOException("Not authenticated with Comick")
        val active = if (login == null && current.isExpired()) refresh(chain, current, started) else current

        val response = chain.proceed(originalRequest.withToken(active)).observeBackoff()
        // A 401 before the expiry time means access was revoked. Refresh once and retry once; if that still fails,
        // Comick no longer accepts this sign-in.
        if (response.code != 401 || login != null) return response
        response.close()
        val renewed = refresh(chain, active, started)
        val retried = chain.proceed(originalRequest.withToken(renewed)).observeBackoff()
        if (retried.code == 401) {
            retried.close()
            expire(renewed, started)
        }
        return retried
    }

    private fun Request.withToken(token: ComickOAuth) =
        newBuilder().header("Authorization", "Bearer ${token.accessToken}").build()

    // Never hold the session lock over network I/O. [stale] is the token to replace: an expired one, or one Comick
    // just refused.
    private fun refresh(chain: Interceptor.Chain, stale: ComickOAuth, started: Long): ComickOAuth =
        synchronized(refreshLock) {
            val current = synchronized(this) {
                if (session != started) throw IOException("Comick account changed")
                oauth
            } ?: throw IOException("Not authenticated with Comick")
            // Another request in this session already replaced it.
            if (current !== stale && !current.isExpired()) return@synchronized current
            // A lost response may already have consumed the refresh token. Never submit it again.
            checkBackoff()
            val request = ComickApi.refreshTokenRequest(current.refreshToken)
            val result = try {
                chain.proceed(request).observeBackoff()
            } catch (_: IOException) {
                expire(current, started)
            }
            val refreshed = result.use { response ->
                if (response.code == 400 || response.code == 401 || response.code == 403) expire(current, started)
                if (!response.isSuccessful) throw IOException("Comick refresh failed (HTTP ${response.code})")
                try {
                    ComickOAuth.decode(json, response.body.string())
                } catch (_: Exception) {
                    expire(current, started)
                }
            }
            val kept = synchronized(this) {
                if (session != started || oauth !== current) {
                    false
                } else {
                    oauth = refreshed
                    if (!comick.saveToken(refreshed)) {
                        oauth = null
                        session++
                        throw ComickSignInExpired()
                    }
                    true
                }
            }
            if (!kept) {
                // Signed out or switched accounts during the refresh: revoke the token nobody will use.
                ComickApi.revokeRequests(refreshed).forEach { revoke ->
                    runCatching { chain.proceed(revoke).close() }
                }
                throw IOException("Comick account changed")
            }
            refreshed
        }

    private fun expire(token: ComickOAuth, started: Long): Nothing {
        // Only sign out the session that failed, never a newer sign-in. Checked and cleared under one lock.
        synchronized(this) {
            if (session == started && oauth === token) {
                oauth = null
                session++
                comick.onSignInExpired()
            }
        }
        throw ComickSignInExpired()
    }

    @Synchronized
    fun currentToken(): ComickOAuth? = oauth

    /** Starts a new session, or ends it when [oauth] is null. False if the token couldn't be stored securely. */
    @Synchronized
    fun startSession(oauth: ComickOAuth?): Boolean {
        session++
        val saved = comick.saveToken(oauth)
        this.oauth = oauth.takeIf { saved }
        return saved
    }
}

// Shown where tracker errors appear. Settings also shows Comick as signed out.
class ComickSignInExpired : IOException("Comick: sign in again")
// KMK <--
