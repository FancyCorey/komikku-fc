// KMK --> v0.8.24: MangaBaka tracker ported from Mihon (mihonapp/mihon, Apache-2.0) and adapted to Komikku.
package eu.kanade.tachiyomi.data.track.mangabaka

import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaOAuth
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import uy.kohesive.injekt.injectLazy
import java.io.IOException

class MangaBakaInterceptor(
    private val mangaBaka: MangaBaka,
    private val login: MangaBakaOAuth? = null,
) : Interceptor {

    private val json: Json by injectLazy()
    private val refreshLock = Any()
    private var oauth: MangaBakaOAuth? = login ?: mangaBaka.restoreToken()

    // KMK: changes on every sign-in and sign-out. A request only refreshes, retries or signs out within the session
    // it started in, so one account's request never runs as, or signs out, a later account.
    private var session = 0L

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val (current, started) = synchronized(this) { oauth to session }
        current ?: throw IOException("Not authenticated with MangaBaka")
        val active = if (login == null && current.isExpired()) refresh(chain, current, started) else current

        val response = chain.proceed(originalRequest.withToken(active))
        // KMK: a 401 before the expiry time means the user revoked access. Refresh once and retry once; if that
        // still fails, MangaBaka no longer accepts this sign-in.
        if (response.code != 401 || login != null) return response
        response.close()
        val renewed = refresh(chain, active, started)
        val retried = chain.proceed(originalRequest.withToken(renewed))
        if (retried.code == 401) {
            retried.close()
            expire(renewed, started)
        }
        return retried
    }

    private fun Request.withToken(token: MangaBakaOAuth) =
        newBuilder().header("Authorization", "Bearer ${token.accessToken}").build()

    // Never hold the session lock over network I/O. [stale] is the token to replace: an expired one, or one
    // MangaBaka just refused.
    private fun refresh(chain: Interceptor.Chain, stale: MangaBakaOAuth, started: Long): MangaBakaOAuth =
        synchronized(refreshLock) {
            val current = synchronized(this) {
                if (session != started) throw IOException("MangaBaka account changed")
                oauth
            } ?: throw IOException("Not authenticated with MangaBaka")
            // Another request in this session already replaced it.
            if (current !== stale && !current.isExpired()) return@synchronized current
            val refreshed = chain.proceed(MangaBakaApi.refreshTokenRequest(current.refreshToken)).use { response ->
                // 400 invalid_grant or 401: the refresh token was revoked or already used. Retrying can't help.
                if (response.code == 400 || response.code == 401) expire(current, started)
                if (!response.isSuccessful) throw IOException("MangaBaka refresh failed")
                with(json) { response.parseAs<MangaBakaOAuth>() }
            }
            val kept = synchronized(this) {
                if (session != started || oauth !== current) {
                    false
                } else {
                    oauth = refreshed
                    if (!mangaBaka.saveToken(refreshed)) {
                        oauth = null
                        session++
                        throw MangaBakaSignInExpired()
                    }
                    true
                }
            }
            if (!kept) {
                // Signed out or switched accounts during the refresh: revoke the token nobody will use.
                runCatching { chain.proceed(MangaBakaApi.revokeTokenRequest(refreshed.refreshToken)).close() }
                throw IOException("MangaBaka account changed")
            }
            refreshed
        }

    private fun expire(token: MangaBakaOAuth, started: Long): Nothing {
        // Only sign out the session that failed, never a newer sign-in. Checked and cleared under one lock.
        synchronized(this) {
            if (session == started && oauth === token) mangaBaka.onSignInExpired()
        }
        throw MangaBakaSignInExpired()
    }

    @Synchronized
    fun currentToken(): MangaBakaOAuth? = oauth

    /** Starts a new session, or ends it when [oauth] is null. False if the token couldn't be stored securely. */
    @Synchronized
    fun startSession(oauth: MangaBakaOAuth?): Boolean {
        session++
        val saved = mangaBaka.saveToken(oauth)
        this.oauth = oauth.takeIf { saved }
        return saved
    }
}

// KMK: shown where tracker errors appear. Settings also shows MangaBaka as signed out.
class MangaBakaSignInExpired : IOException("MangaBaka: sign in again")
// KMK <--
