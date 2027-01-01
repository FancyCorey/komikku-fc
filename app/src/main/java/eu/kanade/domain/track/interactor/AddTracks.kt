package eu.kanade.domain.track.interactor

import android.app.Application
import android.widget.Toast
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.presentation.track.toLocalTrackingDate
import eu.kanade.presentation.track.toTrackerDateMillis
import eu.kanade.presentation.track.toTrackingPickerMillis
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.AutomaticTrackerBind
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.TrackerRegistrationResult
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.util.system.toast
import exh.util.TrackWriteField
import exh.util.recordSuccessfulTrackWrite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withNonCancellableContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext
import tachiyomi.domain.track.model.Track as DomainTrack

internal class TrackerBindNotStartedException(cause: Exception) : IOException(cause)

class AddTracks(
    private val insertTrack: InsertTrack,
    private val syncChapterProgressWithTrack: SyncChapterProgressWithTrack,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val trackerManager: TrackerManager,
    private val syncLocalTrackingFromExternal: SyncLocalTrackingFromExternal? = null,
    private val getKnownStartDate: GetKnownStartDate? = null,
) {

    // TODO: update all trackers based on common data
    suspend fun bind(
        tracker: Tracker,
        item: Track,
        mangaId: Long,
        recipientIds: Set<Long>? = null,
        expectedRevision: Long? = null,
    ) = withNonCancellableContext {
        fun checkAccount() {
            if (recipientIds != null) check(tracker.isLoggedIn && tracker.signInRevision == expectedRevision)
        }
        val bindContext = if (recipientIds == null) {
            EmptyCoroutineContext
        } else {
            val revision = expectedRevision ?: throw TrackerBindNotStartedException(
                IllegalArgumentException("Missing tracker account revision"),
            )
            AutomaticTrackerBind(tracker, revision)
        }
        withContext(Dispatchers.IO + bindContext) {
            val allChapters = try {
                getChaptersByMangaId.await(mangaId).also { checkAccount() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (recipientIds != null) throw TrackerBindNotStartedException(e)
                throw e
            }
            val hasReadChapters = allChapters.any { it.read }
            val boundItem = tracker.bind(item, hasReadChapters)

            val convertedTrack = boundItem.toDomainTrack(idRequired = false)
            if (convertedTrack == null) {
                logcat(LogPriority.ERROR) { "Tracker accepted the binding but the result could not be converted locally" }
                val context = Injekt.get<Application>()
                withUIContext {
                    context.toast(context.stringResource(KMR.strings.tracking_remote_added_local_save_failed))
                }
                return@withContext TrackerRegistrationResult.RemoteAcceptedLocalSaveFailed
            }
            var track = checkNotNull(convertedTrack)

            runTrackerBindingFollowUps(
                persistLocalTrack = {
                    checkAccount()
                    val progress = kotlin.coroutines.coroutineContext[BatchProgressScope]
                    if (progress?.persistGroup(track) == true) {
                        progress.capture(track)
                    } else {
                        suspend fun save() {
                            insertTrack.saveBinding(track, onlyIfMissing = recipientIds != null)
                            progress?.capture(track)
                        }
                        if (progress == null) save() else progress.persistSingle(::save)
                        ShareTrackerBindingWithLinkedVersions().await(track, recipientIds)
                    }
                },
                synchronize = {
                    checkAccount()
                    syncLocalTrackingFromExternal?.sync(track, tracker)

                    // Existing automatic links only import the remote snapshot. Even a date-only
                    // update or a chapter sync could write stale fields back to the tracker.
                    if (bindContext is AutomaticTrackerBind && bindContext.existingEntry) {
                        return@runTrackerBindingFollowUps
                    }

                    // TODO: merge into [SyncChapterProgressWithTrack]?
                    // Update chapter progress if newer chapters marked read locally
                    // MangaBaka only accepts a full replacement, including the reader's privacy choice.
                    if (recipientIds == null || tracker.id != TrackerManager.MANGABAKA) {
                        val latestLocalReadChapterNumber = allChapters
                            .sortedBy { it.chapterNumber }
                            .takeWhile { it.read }
                            .lastOrNull()
                            ?.chapterNumber ?: -1.0

                        // KMK --> v0.8.24: the start date is worked out first so that, when progress also needs
                        // uploading, both go to the tracker in one request instead of two in a row (the track sheet
                        // waits for these before it closes).
                        val startDate = knownStartDate(tracker, track, boundItem, mangaId, hasReadChapters)
                        val withStartDate = startDate?.let { track.copy(startDate = it) } ?: track
                        // KMK <--

                        if (hasReadChapters && latestLocalReadChapterNumber > track.lastChapterRead) {
                            /* KMK -->
                            // This code causes issue NOT settings remote-track's status
                            track = track.copy(
                                lastChapterRead = latestLocalReadChapterNumber,
                            )
                            KMK <-- */
                            checkAccount()
                            tracker.setRemoteLastChapterRead(
                                withStartDate.toDbTrack().also {
                                    it.start_date_changed = startDate != null
                                    it.finish_date_partial = boundItem.finish_date_partial
                                },
                                latestLocalReadChapterNumber.toInt(),
                            )
                                // KMK -->
                                .toDomainTrack(idRequired = false)
                                .let { track = it ?: withStartDate }
                            // KMK <--
                        } else if (startDate != null) {
                            track = withStartDate
                            checkAccount()
                            tracker.setRemoteStartDate(track.toDbTrack(), startDate)
                        }
                        if (startDate != null) startDateFilled(tracker, mangaId, startDate) // KMK
                    }

                    kotlin.coroutines.coroutineContext[BatchProgressScope]?.checkFollowUp()
                    syncChapterProgressWithTrack.await(mangaId, track, tracker)
                        // KMK -->
                        ?.let {
                            val context = Injekt.get<Application>()
                            withUIContext {
                                context.toast(context.stringResource(KMR.strings.sync_progress_from_trackers_up_to_chapter, it))
                            }
                        }
                    // KMK <--
                },
                onLocalPersistenceFailure = { failure ->
                    logcat(LogPriority.ERROR, failure) { "Tracker accepted the binding but local persistence failed" }
                    val context = Injekt.get<Application>()
                    withUIContext {
                        context.toast(context.stringResource(KMR.strings.tracking_remote_added_local_save_failed))
                    }
                },
                onSynchronizationFailure = { failure ->
                    logcat(LogPriority.ERROR, failure) { "Track saved but post-bind synchronization failed" }
                    val context = Injekt.get<Application>()
                    withUIContext {
                        context.toast(context.stringResource(KMR.strings.tracking_added_sync_failed))
                    }
                },
            )
        }
    }

    // KMK -->
    /** The start date to give a new link whose own is empty, or null to leave it that way. */
    private suspend fun knownStartDate(
        tracker: Tracker,
        track: DomainTrack,
        bound: Track,
        mangaId: Long,
        hasReadChapters: Boolean,
    ): Long? {
        if (getKnownStartDate == null || track.startDate > 0L || bound.start_date_partial || bound.finish_date_partial) return null
        if (!tracker.supportsReadingDates) return null
        val started = hasReadChapters ||
            track.status in setOf(tracker.getReadingStatus(), tracker.getRereadingStatus(), tracker.getCompletionStatus())
        if (!started) return null
        return try {
            getKnownStartDate.await(mangaId, tracker.id, track.finishDate.takeIf { it > 0L }?.toLocalTrackingDate())
                ?.toTrackingPickerMillis()?.toTrackerDateMillis()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Adding the tracker matters more than its date
            logcat(LogPriority.WARN, e) { "Could not look up the oldest start date" }
            null
        }
    }

    /** Linking filled in a date the reader didn't choose, so say so and let them take it back. */
    private suspend fun startDateFilled(tracker: Tracker, mangaId: Long, startDate: Long) {
        recordSuccessfulTrackWrite(
            evaluationModeEnabled = Injekt.get<SourcePreferences>().evaluationMode().get(),
            mangaId = mangaId,
            trackerId = tracker.id,
            field = TrackWriteField.START_DATE,
            previousStartDate = 0L,
        )
        // One message for each manga would be too many when several are added together
        if (kotlin.coroutines.coroutineContext[BatchProgressScope] != null) return
        val context = Injekt.get<Application>()
        val format = UiPreferences.dateFormat(Injekt.get<UiPreferences>().dateFormat.get())
        withUIContext {
            context.toast(
                context.stringResource(
                    KMR.strings.tracking_start_date_filled,
                    tracker.name,
                    format.format(startDate.toLocalTrackingDate()),
                ),
                Toast.LENGTH_LONG,
            )
        }
    }
    // KMK <--

    suspend fun bindEnhancedTrackers(manga: Manga, source: Source) = withNonCancellableContext {
        withIOContext {
            trackerManager.loggedInTrackers()
                .filterIsInstance<EnhancedTracker>()
                .filter { it.accept(source) }
                .forEach { service ->
                    try {
                        service.match(manga)?.let { track ->
                            track.manga_id = manga.id
                            val revision = (service as Tracker).signInRevision
                            val bound = checkNotNull(service.bind(track).toDomainTrack(idRequired = false))
                            if (!service.isLoggedIn || service.signInRevision != revision || !insertTrack.insertIfAbsent(bound)) {
                                return@let
                            }
                            syncLocalTrackingFromExternal?.sync(bound, service)

                            syncChapterProgressWithTrack.await(manga.id, bound, service)
                                // KMK -->
                                ?.let {
                                    val context = Injekt.get<Application>()
                                    withUIContext {
                                        context.toast(context.stringResource(KMR.strings.sync_progress_from_trackers_up_to_chapter, it))
                                    }
                                }
                            // KMK <--
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(
                            LogPriority.WARN,
                            e,
                        ) { "Could not match manga: ${manga.title} with service $service" }
                    }
                }
        }
    }
}
