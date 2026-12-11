package eu.kanade.tachiyomi.data.track.shikimori

import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.track.shikimori.dto.SMOAuth
import eu.kanade.tachiyomi.data.track.shikimori.dto.isExpired
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.Response
import uy.kohesive.injekt.injectLazy
import java.io.IOException

class ShikimoriInterceptor(
    private val shikimori: Shikimori,
    private val login: SMOAuth? = null,
) : Interceptor {

    private val json: Json by injectLazy()
    private val refreshLock = Any()
    private var oauth: SMOAuth? = login ?: shikimori.restoreToken()

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val current = synchronized(this) { oauth } ?: throw IOException("Not authenticated with Shikimori")
        val active = if (login == null && current.isExpired()) refresh(chain) else current

        val authRequest = originalRequest.newBuilder()
            .addHeader("Authorization", "Bearer ${active.accessToken}")
            .header("User-Agent", "Komikku v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
            .build()

        return chain.proceed(authRequest)
    }

    // Never hold the session lock over network I/O, or publish a previous account's refresh.
    private fun refresh(chain: Interceptor.Chain): SMOAuth = synchronized(refreshLock) {
        val current = synchronized(this) { oauth } ?: throw IOException("Not authenticated with Shikimori")
        if (!current.isExpired()) return@synchronized current
        val token = current.refreshToken ?: throw IOException("Missing refresh token")
        val refreshed = chain.proceed(ShikimoriApi.refreshTokenRequest(token)).use { response ->
            if (!response.isSuccessful) throw IOException("Shikimori refresh failed")
            json.decodeFromString<SMOAuth>(response.body.string())
        }
        synchronized(this) {
            if (oauth !== current) throw IOException("Account changed during refresh")
            newAuth(refreshed)
            refreshed
        }
    }

    @Synchronized
    fun newAuth(oauth: SMOAuth?) {
        this.oauth = oauth
        shikimori.saveToken(oauth)
    }
}
