// KMK -->
package eu.kanade.tachiyomi.data.track

import eu.kanade.tachiyomi.util.PkceUtil
import java.security.SecureRandom
import java.util.Base64

/** One outstanding browser request per tracker. Keep the verifier paired with its original state. */
internal class PendingTrackerSignIn {
    class Request(val state: String, val challenge: String)

    private var pending: Pair<String, String>? = null

    @Synchronized
    fun begin(): Request {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val codes = PkceUtil.generateS256Codes()
        pending = state to codes.codeVerifier
        return Request(state, codes.codeChallenge)
    }

    @Synchronized
    fun consume(state: String?): String? {
        val (expected, verifier) = pending ?: return null
        if (state != expected) return null
        pending = null
        return verifier
    }
}
// KMK <--
