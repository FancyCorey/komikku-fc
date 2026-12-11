package exh.recs.links

import eu.kanade.domain.source.interactor.GetIncognitoState
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.service.TrackPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->
/** A save receipt, never a feed impression. Each action is scoped to the accounts present at save time. */
internal data class LocalLinkRequest(
    val id: Long,
    val workId: String?,
    val groupId: String?,
    val revisions: Map<Long, Long>,
)

/** Only one worker drains a burst. Enqueuing another title during a lookup never loses it. */
internal class LocalLinkDrain(
    private val scope: CoroutineScope,
    private val consume: suspend (LocalLinkRequest) -> Unit,
) {
    private val pending = linkedSetOf<LocalLinkRequest>()
    private var draining = false

    @Synchronized
    fun offer(request: LocalLinkRequest) {
        if (request.id <= 0L || request.revisions.isEmpty()) return
        if (pending.add(request) && !draining) {
            draining = true
            scope.launch { drain() }
        }
    }

    private suspend fun drain() {
        while (true) {
            val request = synchronized(this) {
                pending.firstOrNull() ?: run {
                    draining = false
                    return
                }
            }
            try {
                consume(request)
            } catch (e: CancellationException) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
            } catch (_: Exception) {
                // Local tracking already succeeded. The explicit tracker sheet remains available.
            } finally {
                synchronized(this) { pending.remove(request) }
            }
        }
    }
}

internal object LocalTrackerAutoQueue {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val preferences by lazy { Injekt.get<TrackPreferences>() }
    private val sources by lazy { Injekt.get<SourcePreferences>() }
    private val incognito by lazy { Injekt.get<GetIncognitoState>() }
    private val repository by lazy { Injekt.get<LocalTrackerRepository>() }
    private val titles by lazy { Injekt.get<GetManga>() }
    private val groups by lazy { Injekt.get<GetCrossSourceMangaLinks>() }
    private val worker = LocalLinkDrain(scope, ::consume)

    private fun enabled() = preferences.autoLinkExternalTrackersFromLocalTracking().get() &&
        !sources.evaluationMode().get() && !incognito.await(null)

    suspend fun enqueue(mangaId: Long, workId: String? = null, expectedGroupId: String? = null) {
        try {
            if (mangaId <= 0L || !enabled()) return
            val manga = titles.await(mangaId) ?: return
            if (incognito.await(manga.source) || !enabled()) return
            val revisions = linkableTrackers().associate { it.id to it.signInRevision }
            if (revisions.isEmpty()) return
            val request = LocalLinkRequest(mangaId, workId, expectedGroupId, revisions)
            if (expectedGroupId == null) {
                worker.offer(request)
            } else {
                // Give the reader time to undo automatic joins without holding up manual tracking.
                scope.launch {
                    delay(12_000L)
                    worker.offer(request)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Never turn a successful local save into a failed one if optional trackers are unavailable.
        }
    }

    private suspend fun consume(request: LocalLinkRequest) {
        if (!enabled()) return
        val manga = titles.await(request.id) ?: return
        val work = request.workId ?: repository.getWorkIdBySourceUrl(manga.source, manga.url) ?: return
        suspend fun stillTracked(): Boolean {
            val current = titles.await(request.id) ?: return false
            if (current.source != manga.source || current.url != manga.url || incognito.await(current.source)) return false
            if (repository.isLocalTrackingExcluded(current.source, current.url)) return false
            if (repository.getWorkIdBySourceUrl(current.source, current.url) != work) return false
            val expected = request.groupId ?: return true
            return groups.awaitBySourceUrl(current.source, current.url)?.groupId == expected
        }
        TrackerAutoLinker.linkSaved(
            request,
            TrackerAutoLinker.Linker(allowAlias = { !incognito.await(it) }),
            ::enabled,
            ::stillTracked,
        )
    }
}
// KMK <--
