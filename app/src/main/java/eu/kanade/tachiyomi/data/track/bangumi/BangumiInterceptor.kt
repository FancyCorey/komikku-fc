package eu.kanade.tachiyomi.data.track.bangumi

import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.track.bangumi.dto.BGMOAuth
import eu.kanade.tachiyomi.data.track.bangumi.dto.isExpired
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.Response
import uy.kohesive.injekt.injectLazy
import java.io.IOException

class BangumiInterceptor(
    private val bangumi: Bangumi,
    private val login: BGMOAuth? = null,
) : Interceptor {

    private val json: Json by injectLazy()
    private val refreshLock = Any()
    private var oauth: BGMOAuth? = login ?: bangumi.restoreToken()

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val current = synchronized(this) { oauth } ?: throw IOException("Not authenticated with Bangumi")
        val active = if (login == null && current.isExpired()) refresh(chain) else current

        return originalRequest.newBuilder()
            .header(
                "User-Agent",
                "Komikku v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})",
            )
            .apply {
                addHeader("Authorization", "Bearer ${active.accessToken}")
            }
            .build()
            .let(chain::proceed)
    }

    // Never hold the session lock over network I/O, or publish a previous account's refresh.
    private fun refresh(chain: Interceptor.Chain): BGMOAuth = synchronized(refreshLock) {
        val current = synchronized(this) { oauth } ?: throw IOException("Not authenticated with Bangumi")
        if (!current.isExpired()) return@synchronized current
        val token = current.refreshToken ?: throw IOException("Missing refresh token")
        val refreshed = chain.proceed(BangumiApi.refreshTokenRequest(token)).use { response ->
            if (!response.isSuccessful) throw IOException("Bangumi refresh failed")
            json.decodeFromString<BGMOAuth>(response.body.string())
        }
        synchronized(this) {
            if (oauth !== current) throw IOException("Account changed during refresh")
            newAuth(refreshed)
            refreshed
        }
    }

    @Synchronized
    fun newAuth(oauth: BGMOAuth?) {
        this.oauth = if (oauth == null) {
            null
        } else {
            BGMOAuth(
                oauth.accessToken,
                oauth.tokenType,
                System.currentTimeMillis() / 1000,
                oauth.expiresIn,
                oauth.refreshToken,
                oauth.userId ?: this.oauth?.userId,
            )
        }

        bangumi.saveToken(oauth)
    }
}
