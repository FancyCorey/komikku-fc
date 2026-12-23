package eu.kanade.domain.track.interactor

import android.app.Application
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.AutomaticTrackerBind
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.TrackerRegistrationResult
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.util.system.toast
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
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext

internal class TrackerBindNotStartedException(cause: Exception) : IOException(cause)

class AddTracks(
    private val insertTrack: InsertTrack,
    private val syncChapterProgressWithTrack: SyncChapterProgressWithTrack,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val trackerManager: TrackerManager,
    private val syncLocalTrackingFromExternal: SyncLocalTrackingFromExternal? = null,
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
                    if (hasReadChapters && (recipientIds == null || tracker.id != TrackerManager.MANGABAKA)) {
                        val latestLocalReadChapterNumber = allChapters
                            .sortedBy { it.chapterNumber }
                            .takeWhile { it.read }
                            .lastOrNull()
                            ?.chapterNumber ?: -1.0

                        // KMK --> v0.8.24: the start date is worked out first so that, when progress also needs
                        // uploading, both go to the tracker in one request instead of two in a row (the track sheet
                        // waits for these before it closes).
                        val startDate = if (track.startDate <= 0) {
                            Injekt.get<GetHistory>().await(mangaId)
                                .mapNotNull { it.readAt?.time?.takeIf { time -> time > 0L } }
                                .minOrNull()
                        } else {
                            null
                        }
                        val withStartDate = startDate?.let { track.copy(startDate = it) } ?: track
                        // KMK <--

                        if (latestLocalReadChapterNumber > track.lastChapterRead) {
                            /* KMK -->
                            // This code causes issue NOT settings remote-track's status
                            track = track.copy(
                                lastChapterRead = latestLocalReadChapterNumber,
                            )
                            KMK <-- */
                            checkAccount()
                            tracker.setRemoteLastChapterRead(withStartDate.toDbTrack(), latestLocalReadChapterNumber.toInt())
                                // KMK -->
                                .toDomainTrack(idRequired = false)
                                .let { track = it ?: withStartDate }
                            // KMK <--
                        } else if (startDate != null) {
                            track = withStartDate
                            checkAccount()
                            tracker.setRemoteStartDate(track.toDbTrack(), startDate)
                        }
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
