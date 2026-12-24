package eu.kanade.domain.track.interactor

import android.app.Application
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.domain.track.model.toDomainTrack
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import logcat.LogPriority
import logcat.logcat
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.i18n.kmk.KMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class RefreshTracks(
    private val getTracks: GetTracks,
    private val trackerManager: TrackerManager,
    private val insertTrack: InsertTrack,
    private val syncChapterProgressWithTrack: SyncChapterProgressWithTrack,
    private val syncLocalTrackingFromExternal: SyncLocalTrackingFromExternal? = null,
) {

    /**
     * Fetches updated tracking data from all logged in trackers.
     * Also sync chapter progress with the [EnhancedTracker] or all trackers based on [enhancedTrackersOnly].
     *
     * @return Failed updates.
     */
    suspend fun await(
        mangaId: Long,
        // KMK -->
        enhancedTrackersOnly: Boolean = true,
        // KMK --> v0.8.24: refresh the remote record and upload newer local progress, but do not mark local
        // chapters or the local tracker from the remote record (that stays behind the sync-from-trackers setting).
        uploadOnly: Boolean = false,
        // Import status independently when chapter marking is disabled. Only a manual pull uploads.
        localStatusOnly: Boolean = false,
        // KMK <--
    ): List<Pair<Tracker?, Throwable>> {
        return supervisorScope {
            return@supervisorScope getTracks.await(mangaId)
                .map { it to trackerManager.get(it.trackerId) }
                .filter { (_, service) -> service?.isLoggedIn == true }
                .map { (track, service) ->
                    async {
                        return@async try {
                            checkNotNull(service)
                            val revision = service.signInRevision
                            if (!service.isLoggedIn || !insertTrack.isCurrent(track) || service.signInRevision != revision) {
                                return@async null
                            }
                            val response = checkNotNull(service.refresh(track.toDbTrack()).toDomainTrack(idRequired = false))
                            val updatedTrack = response.copy(
                                id = track.id,
                                remoteUrl = track.remoteUrl,
                                libraryId = response.libraryId?.takeIf { it > 0 } ?: track.libraryId,
                            )
                            if (!service.isLoggedIn || service.signInRevision != revision ||
                                !insertTrack.updateIfUnchanged(track, updatedTrack)
                            ) {
                                return@async null
                            }
                            // KMK --> v0.8.24: the tracker entry is universal across versions of a manga
                            MirrorTrackToLinkedVersions({ getTracks }, { insertTrack }).await(updatedTrack, authoritative = true)
                            // KMK <--
                            // KMK -->
                            if (!uploadOnly || localStatusOnly) {
                                // KMK <--
                                try {
                                    if (localStatusOnly) {
                                        syncLocalTrackingFromExternal?.syncStatus(updatedTrack, service)
                                    } else {
                                        syncLocalTrackingFromExternal?.sync(updatedTrack, service)
                                    }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Throwable) {
                                    logcat(LogPriority.ERROR) {
                                        "Local tracking sync after tracker refresh failed: ${error.message}"
                                    }
                                }
                            }
                            // KMK -->
                            if (localStatusOnly && !uploadOnly) return@async null
                            if (uploadOnly) {
                                syncChapterProgressWithTrack.sync(mangaId, updatedTrack, service, applyRemoteToLocal = false)
                            } else {
                                if (!enhancedTrackersOnly) {
                                    syncChapterProgressWithTrack.sync(mangaId, updatedTrack, service)
                                } else {
                                    // KMK <--
                                    syncChapterProgressWithTrack.await(mangaId, updatedTrack, service)
                                }
                                    // KMK -->
                                    ?.let {
                                        val context = Injekt.get<Application>()
                                        withUIContext {
                                            context.toast(context.stringResource(KMR.strings.sync_progress_from_trackers_up_to_chapter, it))
                                        }
                                    }
                            }
                            // KMK <--
                            null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            service to e
                        }
                    }
                }
                .awaitAll()
                .filterNotNull()
                .also {
                    if (localStatusOnly) return@also
                    try {
                        // KMK v0.8.25: this manga's record only, not every tracked work in the library
                        syncLocalTrackingFromExternal?.synchronizeForMangaId(mangaId)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        logcat(LogPriority.ERROR) {
                            "Local tracking reconciliation after tracker refresh failed: ${error.message}"
                        }
                    }
                }
        }
    }
}
