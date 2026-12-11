// KMK --> v0.8.24: MangaBaka tracker ported from Mihon (mihonapp/mihon, Apache-2.0) and adapted to Komikku.
package eu.kanade.tachiyomi.data.track.mangabaka

import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaOAuth
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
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

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val current = synchronized(this) { oauth } ?: throw IOException("Not authenticated with MangaBaka")
        val active = if (login == null && current.isExpired()) refresh(chain) else current

        return originalRequest.newBuilder()
            .addHeader("Authorization", "Bearer ${active.accessToken}")
            .build()
            .let(chain::proceed)
    }

    // Never hold the session lock over network I/O, or publish a previous account's refresh.
    private fun refresh(chain: Interceptor.Chain): MangaBakaOAuth = synchronized(refreshLock) {
        val current = synchronized(this) { oauth } ?: throw IOException("Not authenticated with MangaBaka")
        if (!current.isExpired()) return@synchronized current
        val token = current.refreshToken
        val refreshed = chain.proceed(MangaBakaApi.refreshTokenRequest(token)).use { response ->
            if (!response.isSuccessful) throw IOException("MangaBaka refresh failed")
            with(json) { response.parseAs<MangaBakaOAuth>() }
        }
        synchronized(this) {
            if (oauth !== current) throw IOException("Account changed during refresh")
            setAuth(refreshed)
            refreshed
        }
    }

    @Synchronized
    fun setAuth(oauth: MangaBakaOAuth?) {
        this.oauth = oauth

        mangaBaka.saveToken(oauth)
    }
}
// KMK <--
