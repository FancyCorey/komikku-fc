package eu.kanade.tachiyomi.data.track.kitsu

import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.track.kitsu.dto.KitsuOAuth
import eu.kanade.tachiyomi.data.track.kitsu.dto.isExpired
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.Response
import uy.kohesive.injekt.injectLazy
import java.io.IOException

class KitsuInterceptor(
    private val kitsu: Kitsu,
    private val login: KitsuOAuth? = null,
) : Interceptor {

    private val json: Json by injectLazy()
    private val refreshLock = Any()
    private var oauth: KitsuOAuth? = login ?: kitsu.restoreToken()

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val current = synchronized(this) { oauth } ?: throw IOException("Not authenticated with Kitsu")
        val active = if (login == null && current.isExpired()) refresh(chain) else current

        val authRequest = originalRequest.newBuilder()
            .addHeader("Authorization", "Bearer ${active.accessToken}")
            .header("User-Agent", "Komikku v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
            .header("Accept", "application/vnd.api+json")
            .header("Content-Type", "application/vnd.api+json")
            .build()

        return chain.proceed(authRequest)
    }

    // Never hold the session lock over network I/O, or publish a previous account's refresh.
    private fun refresh(chain: Interceptor.Chain): KitsuOAuth = synchronized(refreshLock) {
        val current = synchronized(this) { oauth } ?: throw IOException("Not authenticated with Kitsu")
        if (!current.isExpired()) return@synchronized current
        val token = current.refreshToken ?: throw IOException("Missing refresh token")
        val refreshed = chain.proceed(KitsuApi.refreshTokenRequest(token)).use { response ->
            if (!response.isSuccessful) throw IOException("Kitsu refresh failed")
            json.decodeFromString<KitsuOAuth>(response.body.string())
        }
        synchronized(this) {
            if (oauth !== current) throw IOException("Account changed during refresh")
            newAuth(refreshed)
            refreshed
        }
    }

    @Synchronized
    fun newAuth(oauth: KitsuOAuth?) {
        this.oauth = oauth
        kitsu.saveToken(oauth)
    }
}
