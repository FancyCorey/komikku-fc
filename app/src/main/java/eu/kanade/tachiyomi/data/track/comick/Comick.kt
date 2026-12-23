// KMK --> v0.9.6: Comick tracker ported from Mihon (mihonapp/mihon, Apache-2.0) and adapted to Komikku.
package eu.kanade.tachiyomi.data.track.comick

import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.AutomaticTrackerSearch
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.DeletableTracker
import eu.kanade.tachiyomi.data.track.KeystoreTrackerTokenCipher
import eu.kanade.tachiyomi.data.track.TrackerTokenCipher
import eu.kanade.tachiyomi.data.track.checkAutomaticBind
import eu.kanade.tachiyomi.data.track.comick.dto.ComickOAuth
import eu.kanade.tachiyomi.data.track.lookupBeforeBind
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.data.track.startNewEntry
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.i18n.MR
import uy.kohesive.injekt.injectLazy
import tachiyomi.domain.track.model.Track as DomainTrack

class Comick(id: Long) : BaseTracker(id, "Comick"), DeletableTracker {

    private val json: Json by injectLazy()

    private val interceptor by lazy {
        val restored = ComickInterceptor(this)
        // A transferred or damaged token cannot support the saved sign-in marker.
        if (restored.currentToken() == null && isLoggedIn) {
            super.logout()
            trackPreferences.trackToken(this).delete()
        }
        restored
    }

    override val isLoggedInFlow: Flow<Boolean> by lazy {
        super.isLoggedInFlow.onStart {
            if (isLoggedIn) withContext(Dispatchers.IO) { interceptor }
        }
    }

    private var loginAttempt = 0L

    // The token is encrypted with a Keystore key instead of being saved as plain text.
    internal var tokenCipher: TrackerTokenCipher = KeystoreTrackerTokenCipher("kmk_tracker_token_$id")
    private val api by lazy { ComickApi(id, client, interceptor) }

    // Comick keeps no reading dates and no private entries, so neither is offered.

    override fun getLogo(): Int = R.drawable.brand_comick

    override fun getStatusList(): List<Long> {
        return listOf(READING, COMPLETED, ON_HOLD, DROPPED, PLAN_TO_READ)
    }

    override fun getStatus(status: Long): StringResource? = when (status) {
        READING -> MR.strings.reading
        COMPLETED -> MR.strings.completed
        ON_HOLD -> MR.strings.on_hold
        DROPPED -> MR.strings.dropped
        PLAN_TO_READ -> MR.strings.plan_to_read
        else -> null
    }

    override fun getReadingStatus(): Long = READING

    // Comick has no rereading status.
    override fun getRereadingStatus(): Long = -1L

    override fun getCompletionStatus(): Long = COMPLETED

    override fun getScoreList(): ImmutableList<String> = IntRange(0, 10).map(Int::toString).toImmutableList()

    override fun displayScore(track: DomainTrack): String = track.score.toInt().toString()

    override suspend fun update(
        track: Track,
        didReadChapter: Boolean,
    ): Track {
        if (track.status != COMPLETED && didReadChapter) {
            track.status = if (track.total_chapters > 0 && track.last_chapter_read.toLong() == track.total_chapters) {
                COMPLETED
            } else {
                READING
            }
        }

        return api.updateLibManga(track)
    }

    override suspend fun bind(
        track: Track,
        hasReadChapters: Boolean,
    ): Track {
        val remoteTrack = lookupBeforeBind { api.findLibManga(track) }
        val automatic = checkAutomaticBind(existingEntry = remoteTrack != null)
        return if (remoteTrack != null) {
            track.copyRemoteProgress(remoteTrack)
            track.title = remoteTrack.title
            track.remote_id = remoteTrack.remote_id
            // An existing entry is adopted as it is. Linking many entries at once never writes to Comick.
            if (automatic || !hasReadChapters || track.status == COMPLETED || track.status == READING) return track

            // A manual link can resume reading without rewriting Comick's chapter label or rating.
            track.status = READING
            api.updateLibManga(track, statusOnly = true)
        } else {
            // Set default fields if it's not found in the list
            track.status = if (track.startNewEntry(hasReadChapters)) READING else PLAN_TO_READ
            track.score = 0.0

            api.addLibManga(track)
        }
    }

    override suspend fun search(query: String): List<TrackSearch> {
        if (query.startsWith(SEARCH_ID_PREFIX) && currentCoroutineContext()[AutomaticTrackerSearch] == null) {
            query.substringAfter(SEARCH_ID_PREFIX).trim().takeIf(::isHid)?.let { hid ->
                return api.getMangaDetails(hid)?.let { listOf(it) } ?: emptyList()
            }
        }

        return api.search(query)
    }

    override suspend fun refresh(track: Track): Track {
        val remoteTrack = api.findLibManga(track) ?: throw Exception("Could not find manga")
        track.copyRemoteProgress(remoteTrack)
        track.remote_id = remoteTrack.remote_id
        track.title = remoteTrack.title
        return track
    }

    // Comick has no reading dates or privacy, so only progress, score and status come from it. Local dates stay.
    private fun Track.copyRemoteProgress(remote: Track) {
        last_chapter_read = remote.last_chapter_read
        score = remote.score
        status = remote.status
    }

    override suspend fun login(username: String, password: String) {
        val verifier = consumeOAuthState(username) ?: return
        loginWithVerifier(password, verifier)
    }

    /**
     * @throws ComickMissingScopesException when the user approved the sign-in without a permission Komikku needs.
     * The sign-in screen shows it. A failed exchange leaves the current account untouched.
     */
    internal suspend fun loginWithVerifier(code: String, verifier: String) {
        val (attempt, revision) = synchronized(interceptor) {
            loginAttempt++
            loginAttempt to signInRevision
        }
        try {
            val oauth = api.getAccessToken(code, verifier)
            // Resolve the incoming account without replacing the active session during lookup.
            val login = ComickApi(id, client, ComickInterceptor(this, oauth))
            val currentUser = login.getCurrentUser()
            synchronized(interceptor) {
                if (attempt != loginAttempt || revision != signInRevision) return
                if (!interceptor.startSession(oauth)) return
                // The sign-in marker stands in for the token, which is kept only in its encrypted form.
                saveCredentials(currentUser.username?.takeIf { it.isNotBlank() } ?: currentUser.id, SIGNED_IN_MARKER)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ComickMissingScopesException) {
            throw e
        } catch (_: Exception) {
            // The account being resolved never became the active session.
            return
        }
    }

    /** False when [oauth] couldn't be stored encrypted. Nothing is stored then, and the caller signs out. */
    fun saveToken(oauth: ComickOAuth?): Boolean {
        if (oauth == null) {
            trackPreferences.trackToken(this).delete()
            return true
        }
        val sealed = TrackerTokenCipher.store(tokenCipher, json.encodeToString(oauth))
        if (sealed == null) {
            super.logout()
            trackPreferences.trackToken(this).delete()
            return false
        }
        trackPreferences.trackToken(this).set(sealed)
        return true
    }

    fun restoreToken(): ComickOAuth? {
        return try {
            val stored = trackPreferences.trackToken(this).get().takeIf { it.isNotEmpty() } ?: return null
            TrackerTokenCipher.restore(tokenCipher, stored)?.let { json.decodeFromString<ComickOAuth>(it) }
        } catch (_: Exception) {
            null
        }
    }

    /** Comick refused the session. Sign out so Settings shows Comick as signed out. */
    internal fun onSignInExpired() {
        synchronized(interceptor) {
            super.logout()
            trackPreferences.trackToken(this).delete()
            interceptor.startSession(null)
        }
    }

    internal fun consumeOAuthState(state: String?): String? = ComickApi.pendingSignIn.consume(state)

    override fun logout() {
        // Read under the same lock as a refresh, so this is the latest token. A refresh still in flight sees the new
        // session and revokes its own result.
        val previous = synchronized(interceptor) {
            val token = interceptor.currentToken() ?: restoreToken()
            super.logout()
            trackPreferences.trackToken(this).delete()
            interceptor.startSession(null)
            token
        }
        // Disconnect both credentials independently even if the first request fails.
        if (previous != null) {
            launchIO {
                ComickApi.revokeRequests(previous).forEach { request ->
                    runCatching { client.newCall(request).execute().close() }
                }
            }
        }
    }

    override suspend fun delete(track: DomainTrack) {
        api.deleteLibManga(track)
    }

    override fun hasNotStartedReading(status: Long): Boolean = status == PLAN_TO_READ

    override suspend fun searchById(id: String): TrackSearch? = id.trim().takeIf(::isHid)?.let { api.getMangaDetails(it) }

    companion object {
        const val READING = 1L
        const val COMPLETED = 2L
        const val ON_HOLD = 3L
        const val DROPPED = 4L
        const val PLAN_TO_READ = 5L

        // Marks the account as signed in. Never a token.
        internal const val SIGNED_IN_MARKER = "oauth"

        private const val SEARCH_ID_PREFIX = "id:"

        private val HID = Regex("^[A-Za-z0-9_-]{8}$")

        internal fun isHid(value: String): Boolean = HID.matches(value)
    }
}
// KMK <--
