package eu.kanade.tachiyomi.data.track

import android.app.Application
import androidx.annotation.CallSuper
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.presentation.util.formattedMessage
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.model.TrackMangaMetadata
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import logcat.LogPriority
import okhttp3.OkHttpClient
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import java.util.concurrent.atomic.AtomicLong
import tachiyomi.domain.track.model.Track as DomainTrack

abstract class BaseTracker(
    override val id: Long,
    override val name: String,
) : Tracker {

    val trackPreferences: TrackPreferences by injectLazy()
    val networkService: NetworkHelper by injectLazy()
    private val addTracks: AddTracks by injectLazy()
    private val insertTrack: InsertTrack by injectLazy()

    override val client: OkHttpClient
        get() = networkService.client

    // Application and remote support for reading dates
    override val supportsReadingDates: Boolean = false

    override val supportsPrivateTracking: Boolean = false

    // TODO: Store all scores as 10 point in the future maybe?
    override fun get10PointScore(track: DomainTrack): Double {
        return track.score
    }

    override fun indexToScore(index: Int): Double {
        return index.toDouble()
    }

    private val signInChanges = AtomicLong()
    final override val signInRevision: Long get() = signInChanges.get()

    @CallSuper
    override fun logout() {
        signInChanges.incrementAndGet()
        trackPreferences.setCredentials(this, "", "")
    }

    override val isLoggedIn: Boolean
        get() = getUsername().isNotEmpty() &&
            getPassword().isNotEmpty()

    override val isLoggedInFlow: Flow<Boolean> by lazy {
        combine(
            trackPreferences.trackUsername(this).changes(),
            trackPreferences.trackPassword(this).changes(),
        ) { username, password ->
            username.isNotEmpty() && password.isNotEmpty()
        }
    }

    override fun getUsername() = trackPreferences.trackUsername(this).get()

    override fun getPassword() = trackPreferences.trackPassword(this).get()

    override fun saveCredentials(username: String, password: String) {
        signInChanges.incrementAndGet()
        trackPreferences.setCredentials(this, username, password)
    }

    override suspend fun register(item: Track, mangaId: Long): TrackerRegistrationResult {
        item.manga_id = mangaId
        try {
            return addTracks.bind(this, item, mangaId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            withUIContext {
                with(Injekt.get<Application>()) { toast(e.formattedMessage) }
            }
            throw e
        }
    }

    // KMK -->
    /** Today's date, only when the tracker has no start date at all. */
    protected suspend fun fillBlankStartDate(track: Track) {
        if (track.started_reading_date != 0L || hasPartialDate(track, start = true)) return
        track.started_reading_date = System.currentTimeMillis()
        track.start_date_changed = true
    }

    /** Today's date, only when the tracker has no finish date at all. */
    protected suspend fun fillBlankFinishDate(track: Track) {
        if (track.finished_reading_date != 0L || hasPartialDate(track, start = false)) return
        track.finished_reading_date = System.currentTimeMillis()
        track.finish_date_changed = true
    }

    /** Whether a date that reads as blank here is really a year or month the tracker holds. */
    protected open suspend fun hasPartialDate(track: Track, start: Boolean): Boolean =
        if (start) track.start_date_partial else track.finish_date_partial
    // KMK <--

    // KMK: unlike the ordinary Complete action, this must not also send the final chapter.
    override suspend fun setRemoteStatusOnly(track: Track, status: Long) {
        track.status = status
        updateRemote(track, importStatus = true)
    }

    override suspend fun setRemoteStatus(track: Track, status: Long) {
        track.status = status
        if (track.status == getCompletionStatus() && track.total_chapters != 0L) {
            track.last_chapter_read = track.total_chapters.toDouble()
        }
        updateRemote(track, importStatus = true)
    }

    override suspend fun setRemoteLastChapterRead(track: Track, chapterNumber: Int): /* KMK --> */ Track /* KMK <-- */ {
        if (
            track.last_chapter_read == 0.0 &&
            track.last_chapter_read < chapterNumber &&
            track.status != getRereadingStatus()
        ) {
            track.status = getReadingStatus()
        }
        track.last_chapter_read = chapterNumber.toDouble()
        if (track.total_chapters != 0L && track.last_chapter_read.toLong() == track.total_chapters) {
            track.status = getCompletionStatus()
            fillBlankFinishDate(track)
        }
        return updateRemote(track)
    }

    override suspend fun setRemoteScore(track: Track, scoreString: String) {
        track.score = indexToScore(getScoreList().indexOf(scoreString))
        updateRemote(track)
    }

    override suspend fun setRemoteStartDate(track: Track, epochMillis: Long) {
        track.started_reading_date = epochMillis
        track.start_date_changed = true // KMK
        updateRemote(track)
    }

    override suspend fun setRemoteFinishDate(track: Track, epochMillis: Long) {
        track.finished_reading_date = epochMillis
        track.finish_date_changed = true // KMK
        updateRemote(track)
    }

    override suspend fun setRemotePrivate(track: Track, private: Boolean) {
        track.private = private
        updateRemote(track)
    }

    override suspend fun getMangaMetadata(track: DomainTrack): TrackMangaMetadata {
        throw NotImplementedError("Not implemented.")
    }

    // SY -->
    override suspend fun searchById(id: String): TrackSearch? {
        throw NotImplementedError("Not implemented.")
    }
    // SY <--

    private suspend fun updateRemote(track: Track, importStatus: Boolean = false): Track = withIOContext {
        val request = checkNotNull(track.toDomainTrack(idRequired = false))
        val batch = kotlin.coroutines.coroutineContext[eu.kanade.domain.track.interactor.BatchProgressScope]
        if (batch != null) {
            var result = track
            batch.send(request) {
                result = update(track)
                checkNotNull(result.toDomainTrack(idRequired = false))
            }
            return@withIOContext result
        }
        try {
            val revision = signInRevision
            fun bindingChanged() = Injekt.get<Application>().stringResource(KMR.strings.tracker_binding_changed)
            val expected = checkNotNull(insertTrack.findSavedBinding(request)) { bindingChanged() }
            check(isLoggedIn && signInRevision == revision)
            track.id = expected.id
            val result = update(track)
            val updated = checkNotNull(result.toDomainTrack(idRequired = false)).copy(id = expected.id)
            check(isLoggedIn && signInRevision == revision && insertTrack.updateIfUnchanged(expected, updated)) {
                bindingChanged()
            }
            updated.let {
                eu.kanade.domain.track.interactor.MirrorTrackToLinkedVersions(insertTrack = { insertTrack })
                    .await(it, authoritative = true)
            }
            // KMK --> A confirmed status edit is already saved. Never retry a remote write for a local error.
            if (importStatus && isLoggedIn && signInRevision == revision) {
                try {
                    if (insertTrack.isCurrent(updated)) {
                        Injekt.get<eu.kanade.domain.track.interactor.SyncLocalTrackingFromExternal>()
                            .syncStatus(updated, this@BaseTracker)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    logcat(LogPriority.WARN) { "Local status update deferred to tracker refresh" }
                }
            }
            // KMK <--
            result
        } catch (e: CancellationException) {
            throw e
            // KMK -->
            // Throwable, not Exception: Komga and Suwayomi update through the extension (its client, its headers),
            // where an Error (TODO(), a class missing from the app) would crash the app when editing the track
        } catch (e: Throwable) {
            logcat(LogPriority.ERROR) { "Remote tracker update failed" }
            withUIContext {
                with(Injekt.get<Application>()) { toast(e.formattedMessage) }
            }
            // Callers still see the failure. An Error is passed on as an Exception so it cannot crash the app.
            throw e as? Exception ?: IllegalStateException(e.message, e)
            // KMK <--
        }
    }
}
