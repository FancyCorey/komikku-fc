package eu.kanade.tachiyomi.data.track

import eu.kanade.domain.track.interactor.BatchProgressScope
import eu.kanade.domain.track.interactor.TrackerBindNotStartedException
import eu.kanade.tachiyomi.data.database.models.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** A search may need a second request after fetching a service key. */
internal class AutomaticTrackerSearch(
    val eligible: suspend () -> Boolean,
) : AbstractCoroutineContextElement(Key) {
    // Search adapters may shorten the query or receive only a partial result set.
    var submittedQuery: String? = null
    var hasMoreResults = false

    companion object Key : CoroutineContext.Key<AutomaticTrackerSearch>
}

/** Only installed for bulk linking. Never retain credentials or put them in a request tag. */
internal class AutomaticTrackerBind(
    private val tracker: Tracker,
    private val revision: Long,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<AutomaticTrackerBind>

    var existingEntry = false
        private set

    suspend fun preserveExistingEntry() {
        // A lookup-only bind skips the mutation interceptor. Recheck eligibility before local adoption.
        currentCoroutineContext()[BatchProgressScope]?.validateDispatch()
        checkAccount()
        existingEntry = true
    }

    fun checkAccount(service: Tracker = tracker) {
        if (service !== tracker || !tracker.isLoggedIn || tracker.signInRevision != revision) {
            throw TrackerBindNotStartedException(IllegalStateException("Tracker account changed before dispatch"))
        }
    }
}

/** Only called after the service confirms that the current account has no existing entry. */
internal suspend fun Track.startNewEntry(hasReadChapters: Boolean): Boolean {
    val context = currentCoroutineContext()
    val bind = context[AutomaticTrackerBind] ?: return hasReadChapters
    check(!bind.existingEntry)
    val chapter = context[BatchProgressScope]?.initialGroupChapter(total_chapters) ?: return hasReadChapters
    last_chapter_read = chapter.toDouble()
    return true
}

internal suspend fun Tracker.checkAutomaticBind(existingEntry: Boolean = false): Boolean {
    val bind = currentCoroutineContext()[AutomaticTrackerBind] ?: return false
    bind.checkAccount(this)
    if (existingEntry) bind.preserveExistingEntry()
    return true
}

/**
 * The auth interceptor can wait for a refresh and AniList can queue behind its rate limiter.
 * Check again once the Authorization header is fixed, before handing the mutation to OkHttp.
 */
internal suspend fun OkHttpClient.newTrackerMutation(request: Request): Call {
    val bind = currentCoroutineContext()[AutomaticTrackerBind] ?: return newCall(request)
    val progress = currentCoroutineContext()[BatchProgressScope]
    progress?.validateDispatch()
    bind.checkAccount()
    return newBuilder()
        .addInterceptor { chain ->
            // This runs on OkHttp's worker after authentication. Only local eligibility reads are allowed here.
            if (progress != null) runBlocking { progress.validateDispatch() }
            bind.checkAccount()
            chain.proceed(chain.request())
        }
        .build()
        .newCall(request)
}

internal suspend fun <T> Tracker.lookupBeforeBind(lookup: suspend () -> T): T = try {
    lookup()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    if (checkAutomaticBind()) throw TrackerBindNotStartedException(e)
    throw e
}

internal fun Throwable.isTrackerBindNotStarted(): Boolean = generateSequence(this) { it.cause }
    .take(12)
    .takeWhile { it is java.io.IOException }
    .any { it is TrackerBindNotStartedException }
