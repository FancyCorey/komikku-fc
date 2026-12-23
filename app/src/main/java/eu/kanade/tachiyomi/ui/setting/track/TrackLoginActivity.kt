package eu.kanade.tachiyomi.ui.setting.track

import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import eu.kanade.tachiyomi.data.track.comick.Comick
import eu.kanade.tachiyomi.data.track.comick.ComickApi
import eu.kanade.tachiyomi.data.track.comick.ComickMissingScopesException
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

class TrackLoginActivity : BaseOAuthLoginActivity() {

    override fun handleResult(uri: Uri) {
        // KMK v0.9.6: Comick uses an authority-free native callback. Validate it before dispatch.
        val comick = ComickApi.isCallback(uri.toString())
        if (!comick && uri.scheme != "komikku" && uri.scheme != "mihon") {
            finish()
            return
        }
        val data = when {
            !uri.encodedQuery.isNullOrBlank() -> uri.encodedQuery
            !uri.encodedFragment.isNullOrBlank() -> uri.encodedFragment
            else -> null
        }
            ?.split("&")
            ?.filter { it.isNotBlank() }
            ?.associate {
                val parts = it.split("=", limit = 2).map<String, String>(Uri::decode)
                parts[0] to parts.getOrNull(1)
            }
            .orEmpty()

        lifecycleScope.launch {
            try {
                if (comick) {
                    handleComick(data["code"], data["state"])
                    return@launch
                }
                when (uri.host) {
                    "anilist-auth" -> handleAniList(data["access_token"])
                    "bangumi-auth" -> handleBangumi(data["code"])
                    // KMK v0.8.24
                    "mangabaka-auth" -> handleMangaBaka(data["code"], data["state"])
                    "myanimelist-auth" -> handleMyAnimeList(data["code"])
                    "shikimori-auth" -> handleShikimori(data["code"])
                }
            } finally {
                returnToSettings()
            }
        }
    }

    private suspend fun handleAniList(accessToken: String?) {
        if (accessToken != null) {
            trackerManager.aniList.login(accessToken)
        } else {
            trackerManager.aniList.logout()
        }
    }

    private suspend fun handleBangumi(code: String?) {
        if (code != null) {
            trackerManager.bangumi.login(code)
        } else {
            trackerManager.bangumi.logout()
        }
    }

    // KMK --> v0.9.6: from Mihon; a missing permission is shown so the user knows what to allow next time
    private suspend fun handleComick(code: String?, state: String?) {
        try {
            completeComickSignIn(trackerManager.comick, code, state)
        } catch (e: ComickMissingScopesException) {
            toast(e.message, Toast.LENGTH_LONG)
        }
    }
    // KMK <--

    // KMK --> v0.8.24: from Mihon; the state must match the one sent with the sign-in request
    private suspend fun handleMangaBaka(code: String?, state: String?) {
        completeMangaBakaSignIn(trackerManager.mangaBaka, code, state)
    }
    // KMK <--

    private suspend fun handleMyAnimeList(code: String?) {
        if (code != null) {
            trackerManager.myAnimeList.login(code)
        } else {
            trackerManager.myAnimeList.logout()
        }
    }

    private suspend fun handleShikimori(code: String?) {
        if (code != null) {
            trackerManager.shikimori.login(code)
        } else {
            trackerManager.shikimori.logout()
        }
    }
}

internal suspend fun completeMangaBakaSignIn(tracker: MangaBaka, code: String?, state: String?) {
    val verifier = tracker.consumeOAuthState(state)
    if (verifier == null) {
        tracker.logcat(LogPriority.WARN) { "No matching MangaBaka sign-in request" }
        return
    }
    // Cancelling browser sign-in leaves the existing account alone.
    if (!code.isNullOrBlank()) tracker.loginWithVerifier(code, verifier)
}

// KMK --> v0.9.6
internal suspend fun completeComickSignIn(tracker: Comick, code: String?, state: String?) {
    val verifier = tracker.consumeOAuthState(state)
    if (verifier == null) {
        tracker.logcat(LogPriority.WARN) { "No matching Comick sign-in request" }
        return
    }
    // Cancelling browser sign-in leaves the existing account alone.
    if (!code.isNullOrBlank()) tracker.loginWithVerifier(code, verifier)
}
// KMK <--
