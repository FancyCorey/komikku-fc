// KMK --> v0.8.24: MangaBaka tracker ported from Mihon (mihonapp/mihon, Apache-2.0) and adapted to Komikku.
package eu.kanade.tachiyomi.data.track.mangabaka

import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.AutomaticTrackerSearch
import eu.kanade.tachiyomi.data.track.BaseTracker
import eu.kanade.tachiyomi.data.track.DeletableTracker
import eu.kanade.tachiyomi.data.track.KeystoreTrackerTokenCipher
import eu.kanade.tachiyomi.data.track.TrackerTokenCipher
import eu.kanade.tachiyomi.data.track.checkAutomaticBind
import eu.kanade.tachiyomi.data.track.lookupBeforeBind
import eu.kanade.tachiyomi.data.track.mangabaka.dto.MangaBakaOAuth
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

class MangaBaka(id: Long) : BaseTracker(id, "MangaBaka"), DeletableTracker {

    private val json: Json by injectLazy()

    private val interceptor by lazy {
        val restored = MangaBakaInterceptor(this)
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

    // KMK: the token is encrypted with a Keystore key instead of being saved as plain text.
    internal var tokenCipher: TrackerTokenCipher = KeystoreTrackerTokenCipher("kmk_tracker_token_$id")
    private val api by lazy { MangaBakaApi(id, client, interceptor) }

    override val supportsReadingDates: Boolean = true
    override val supportsPrivateTracking: Boolean = true

    private val scorePreference = trackPreferences.mangabakaScoreType()

    override fun getLogo(): Int = R.drawable.brand_mangabaka

    override fun getStatusList(): List<Long> {
        return listOf(READING, COMPLETED, PAUSED, DROPPED, PLAN_TO_READ, REREADING, CONSIDERING)
    }

    override fun getStatus(status: Long): StringResource? = statusNames[status]

    override fun getReadingStatus(): Long = READING

    override fun getRereadingStatus(): Long = REREADING

    override fun getCompletionStatus(): Long = COMPLETED

    override fun getScoreList(): ImmutableList<String> = getScoreRange().map(Int::toString).toImmutableList()

    // score preference only dictates step size, scores are always 0-100
    override fun get10PointScore(track: DomainTrack): Double = track.score / 10.0

    override fun indexToScore(index: Int): Double = getScoreRange().toList()[index].toDouble()

    override fun displayScore(track: DomainTrack): String = track.score.toInt().toString()

    override suspend fun update(
        track: Track,
        didReadChapter: Boolean,
    ): Track {
        if (track.status != COMPLETED && didReadChapter) {
            if (track.total_chapters > 0 && track.last_chapter_read.toLong() == track.total_chapters) {
                track.status = COMPLETED
                track.finished_reading_date = System.currentTimeMillis()
            } else if (track.status != REREADING) {
                track.status = READING
                if (track.last_chapter_read == 1.0) {
                    track.started_reading_date = System.currentTimeMillis()
                }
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
            track.copyPersonalFrom(remoteTrack, copyRemotePrivate = automatic)
            track.title = remoteTrack.title
            track.remote_id = remoteTrack.remote_id
            // The full PUT also replaces privacy. An existing link needs no remote write.
            if (automatic) return track

            if (track.status != COMPLETED) {
                val isRereading = track.status == REREADING
                track.status = if (!isRereading && hasReadChapters) READING else track.status
            }

            update(track)
        } else {
            // Set default fields if it's not found in the list
            track.status = if (track.startNewEntry(hasReadChapters)) READING else PLAN_TO_READ
            track.score = 0.0

            api.addLibManga(track)
        }
    }

    override suspend fun search(query: String): List<TrackSearch> {
        if (query.startsWith(SEARCH_ID_PREFIX) && currentCoroutineContext()[AutomaticTrackerSearch] == null) {
            query.substringAfter(SEARCH_ID_PREFIX).trim().toIntOrNull()?.let { id ->
                return api.getMangaDetails(id)?.let { listOf(it) } ?: emptyList()
            }
        }

        return api.search(query)
    }

    override suspend fun refresh(track: Track): Track {
        val remoteTrack = api.findLibManga(track) ?: throw Exception("Could not find manga")
        track.copyPersonalFrom(remoteTrack)
        track.remote_id = remoteTrack.remote_id
        track.title = remoteTrack.title
        return track
    }

    override suspend fun login(username: String, password: String) {
        val verifier = consumeOAuthState(username) ?: return
        loginWithVerifier(password, verifier)
    }

    internal suspend fun loginWithVerifier(code: String, verifier: String) {
        val (attempt, revision) = synchronized(interceptor) {
            loginAttempt++
            loginAttempt to signInRevision
        }
        try {
            val oauth = api.getAccessToken(code, verifier)
            // Resolve the incoming account without replacing the active session during lookup.
            val login = MangaBakaApi(id, client, MangaBakaInterceptor(this, oauth))
            val currentUser = login.getCurrentUser()
            val scoreType = when (currentUser.ratingSteps) {
                1 -> STEP_1
                5 -> STEP_5
                10 -> STEP_10
                20 -> STEP_20
                25 -> STEP_25
                else -> throw Exception("Unknown score step size ${currentUser.ratingSteps}")
            }
            synchronized(interceptor) {
                if (attempt != loginAttempt || revision != signInRevision) return
                if (!interceptor.startSession(oauth)) return
                scorePreference.set(scoreType)
                // The sign-in marker stands in for the token, which is kept only in its encrypted form.
                saveCredentials(currentUser.displayName(), SIGNED_IN_MARKER)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The account being resolved never became the active session.
            return
        }
    }

    /** False when [oauth] couldn't be stored encrypted. Nothing is stored then, and the caller signs out. */
    fun saveToken(oauth: MangaBakaOAuth?): Boolean {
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
        // Older versions saved the access token as the sign-in marker. Replace it on the next save.
        val marker = trackPreferences.trackPassword(this)
        if (marker.get().isNotEmpty() && marker.get() != SIGNED_IN_MARKER) marker.set(SIGNED_IN_MARKER)
        return true
    }

    fun restoreToken(): MangaBakaOAuth? {
        return try {
            val stored = trackPreferences.trackToken(this).get().takeIf { it.isNotEmpty() } ?: return null
            TrackerTokenCipher.restore(tokenCipher, stored)?.let { json.decodeFromString<MangaBakaOAuth>(it) }
        } catch (_: Exception) {
            null
        }
    }

    /** MangaBaka refused the session. Sign out so Settings shows MangaBaka as signed out. */
    internal fun onSignInExpired() {
        synchronized(interceptor) {
            super.logout()
            trackPreferences.trackToken(this).delete()
            interceptor.startSession(null)
        }
    }

    internal fun consumeOAuthState(state: String?): String? = MangaBakaApi.pendingSignIn.consume(state)

    override fun logout() {
        // Read under the same lock as a refresh, so this is the latest token. A refresh still in flight sees the new
        // session and revokes its own result.
        val refreshToken = synchronized(interceptor) {
            val token = interceptor.currentToken()?.refreshToken ?: restoreToken()?.refreshToken
            super.logout()
            trackPreferences.trackToken(this).delete()
            interceptor.startSession(null)
            token
        }
        // Revoke the refresh token so it stops working on MangaBaka too. Best effort: sign-out never waits for it.
        if (!refreshToken.isNullOrEmpty()) {
            launchIO {
                runCatching { client.newCall(MangaBakaApi.revokeTokenRequest(refreshToken)).execute().close() }
            }
        }
    }

    override suspend fun delete(track: DomainTrack) {
        api.deleteLibManga(track)
    }

    override fun hasNotStartedReading(status: Long): Boolean = status == PLAN_TO_READ || status == CONSIDERING

    override suspend fun searchById(id: String): TrackSearch? = id.trim().toIntOrNull()?.let { api.getMangaDetails(it) }

    private fun getScoreRange(): IntProgression = when (scorePreference.get()) {
        STEP_1 -> STEP_1_SCORES
        STEP_5 -> STEP_5_SCORES
        STEP_10 -> STEP_10_SCORES
        STEP_20 -> STEP_20_SCORES
        STEP_25 -> STEP_25_SCORES
        else -> throw Exception("Unknown score type")
    }

    companion object {
        const val READING = 1L
        const val COMPLETED = 2L
        const val PAUSED = 3L
        const val DROPPED = 4L
        const val PLAN_TO_READ = 5L
        const val REREADING = 6L
        const val CONSIDERING = 7L

        val statusNames = mapOf(
            CONSIDERING to MR.strings.considering,
            COMPLETED to MR.strings.completed,
            DROPPED to MR.strings.dropped,
            PAUSED to MR.strings.paused,
            PLAN_TO_READ to MR.strings.plan_to_read,
            READING to MR.strings.reading,
            REREADING to MR.strings.repeating,
        )

        // KMK: marks the account as signed in. Never a token.
        internal const val SIGNED_IN_MARKER = "oauth"

        const val STEP_1 = "STEP_1"
        const val STEP_5 = "STEP_5"
        const val STEP_10 = "STEP_10"
        const val STEP_20 = "STEP_20"
        const val STEP_25 = "STEP_25"

        // 1, 2, ..., 99, 100
        private val STEP_1_SCORES = IntRange(0, 100)

        // 5, 10, ..., 95, 100
        private val STEP_5_SCORES = IntRange(0, 100).step(5)

        // 10, 20, ..., 90, 100
        private val STEP_10_SCORES = IntRange(0, 100).step(10)

        // 20, 40, ..., 80, 100
        private val STEP_20_SCORES = IntRange(0, 100).step(20)

        // 25, 50, 75, 100
        private val STEP_25_SCORES = IntRange(0, 100).step(25)

        private const val SEARCH_ID_PREFIX = "id:"
    }
}
// KMK <--
