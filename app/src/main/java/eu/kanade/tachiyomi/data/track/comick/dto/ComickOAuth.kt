// KMK --> v0.9.6: Comick tracker ported from Mihon (mihonapp/mihon, Apache-2.0) and adapted to Komikku.
package eu.kanade.tachiyomi.data.track.comick.dto

import eu.kanade.tachiyomi.data.track.comick.ComickMissingScopesException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ComickOAuth(
    @SerialName("access_token")
    val accessToken: String,
    @SerialName("expires_at")
    val expiresAt: Long,
    @SerialName("refresh_token")
    val refreshToken: String,
    val scope: String,
) {
    // Access tokens last 15 minutes. Refresh a minute early so a request never goes out with a token about to lapse.
    fun isExpired(nowSeconds: Long = System.currentTimeMillis() / 1000) = nowSeconds + 60 >= expiresAt

    companion object {
        // Convert the wire lifetime once. Restoring a saved session must never restart its lifetime.
        fun decode(json: Json, body: String, now: Long = System.currentTimeMillis() / 1000): ComickOAuth {
            val response = json.decodeFromString<TokenResponse>(body)
            val permissions = response.scope.split(' ')
            if (response.refreshToken.isNullOrBlank() || "offline_access" !in permissions) {
                throw ComickMissingScopesException("Comick: allow Komikku to stay connected, then sign in again")
            }
            if ("library:write" !in permissions || "library:read" !in permissions) {
                throw ComickMissingScopesException("Comick: allow Komikku to change your library, then sign in again")
            }
            val expiry = response.expiresAt ?: Math.addExact(now, requireNotNull(response.expiresIn))
            require(expiry > now && response.accessToken.isNotBlank())
            return ComickOAuth(response.accessToken, expiry, response.refreshToken, response.scope)
        }
    }
}

@Serializable
private data class TokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("expires_at") val expiresAt: Long? = null,
    val scope: String,
)
// KMK <--
