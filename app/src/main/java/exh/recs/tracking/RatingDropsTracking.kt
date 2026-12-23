package exh.recs.tracking

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.model.toDbTrack
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import logcat.LogPriority
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.taste.model.MangaRating
import tachiyomi.domain.taste.model.MangaTaste
import tachiyomi.domain.taste.repository.TasteRepository
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.tracker.model.LocalTrackedWorkStatus
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import tachiyomi.i18n.MR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->

/**
 * Dislike or Not interested on a tracked manga that isn't finished sets it to Dropped, on the in-app tracker and on every
 * linked online tracker. Taking the reaction back (undo, clear, or a different rating) puts back the status it had before,
 * as long as it is still Dropped.
 *
 * Watches every rating write, so it works the same from the manga screen, For You, the reader prompt and bulk actions.
 */
class RatingDropsTracking(
    private val tasteRepository: TasteRepository = Injekt.get(),
    private val getTracks: GetTracks = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
    private val localTrackerRepository: LocalTrackerRepository = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    preferenceStore: PreferenceStore = Injekt.get(),
) {
    private val remembered = preferenceStore.getStringSet("rating_dropped_previous_statuses", emptySet())

    fun start(scope: CoroutineScope) {
        var previous: Map<Long, MangaTaste>? = null
        tasteRepository.getAllMangaTastesAsFlow()
            .onEach { tastes ->
                val current = tastes.associateBy { it.mangaId }
                val before = previous
                previous = current
                if (sourcePreferences.evaluationMode().get()) return@onEach
                if (before == null) {
                    // KMK: put back statuses an earlier undo could not restore, once the title is no longer disliked.
                    retryPendingRestores(current)
                    return@onEach
                }
                val changes = RatingDropDecision.changes(before, current, System.currentTimeMillis())
                changes.toDrop.forEach { drop(it) }
                changes.toRestore.forEach { restore(it) }
            }
            .flowOn(Dispatchers.IO)
            .launchIn(scope)
    }

    private suspend fun drop(taste: MangaTaste) {
        val saved = mutableSetOf<String>()
        guarded {
            getTracks.await(taste.mangaId).forEach { track ->
                val tracker = trackerManager.get(track.trackerId) ?: return@forEach
                if (!tracker.isLoggedIn || track.status == tracker.getCompletionStatus()) return@forEach
                val dropped = tracker.getStatusList().firstOrNull { tracker.getStatus(it) == MR.strings.dropped } ?: return@forEach
                if (track.status == dropped) return@forEach
                // KMK: key "trackerId/remoteId" so a later relink to another entry is never overwritten.
                // URL-only adapters have no positive remote ID; their entry URL identifies the entry instead.
                // With neither, save the tracker alone: such an entry is kept but never written back.
                val entry = when {
                    track.remoteId > 0 -> "/${track.remoteId}"
                    track.remoteUrl.isNotBlank() -> "/$URL_PREFIX${track.remoteUrl}"
                    else -> ""
                }
                val key = "${track.trackerId}$entry"
                saved += RememberedStatus(taste.mangaId, RememberedStatus.Kind.TRACKER, key, track.status.toString()).encode()
                guarded { tracker.setRemoteStatus(track.toDbTrack(), dropped) }
            }
        }
        guarded {
            val workId = localTrackerRepository.getWorkIdBySourceUrl(taste.source, taste.url) ?: return@guarded
            val work = localTrackerRepository.getWork(workId) ?: return@guarded
            if (work.status == LocalTrackedWorkStatus.COMPLETED || work.status == LocalTrackedWorkStatus.DROPPED) return@guarded
            saved += RememberedStatus(taste.mangaId, RememberedStatus.Kind.LOCAL, workId, work.status.name).encode()
            localTrackerRepository.upsertWork(work.copy(status = LocalTrackedWorkStatus.DROPPED, updatedAt = System.currentTimeMillis()))
        }
        if (saved.isNotEmpty()) {
            // KMK: keep earlier unresolved entries (e.g. a logged-out tracker) that this drop did not replace.
            val replaced = saved.mapNotNullTo(mutableSetOf()) { RememberedStatus.decode(it)?.slot }
            remembered.set(
                remembered.get().filterNot { raw ->
                    RememberedStatus.decode(raw)?.let { it.mangaId == taste.mangaId && it.slot in replaced } ?: false
                }.toSet() + saved,
            )
        }
    }

    private suspend fun retryPendingRestores(current: Map<Long, MangaTaste>) {
        remembered.get()
            .mapNotNullTo(mutableSetOf()) { RememberedStatus.decode(it)?.mangaId }
            .filter { current[it]?.rating !in RatingDropDecision.dropping }
            .forEach { restore(it) }
    }

    // KMK: keep each saved status until it is put back or no longer applies, so a failed tracker can be retried.
    private suspend fun restore(mangaId: Long) {
        val mine = remembered.get().mapNotNull(RememberedStatus::decode).filter { it.mangaId == mangaId }
        if (mine.isEmpty()) return
        var tracks: List<tachiyomi.domain.track.model.Track>? = null
        // KMK: getByMangaId propagates a lookup failure; await() would turn it into "no links" and forget the entries.
        guarded { tracks = getTracks.getByMangaId(mangaId) }
        val loaded = tracks
        // KMK: local works never need the online lookup, so a failed lookup only keeps the tracker entries.
        val unresolved = mine.filterNot { entry ->
            if (loaded == null) entry.kind == RememberedStatus.Kind.LOCAL && resolved(entry, emptyList()) else resolved(entry, loaded)
        }
        remembered.set(
            remembered.get().filterNot { RememberedStatus.decode(it)?.mangaId == mangaId }.toSet() +
                unresolved.map(RememberedStatus::encode),
        )
    }

    /** True once [entry] needs no more work: its status was put back, or it is no longer Dropped. */
    private suspend fun resolved(entry: RememberedStatus, tracks: List<tachiyomi.domain.track.model.Track>): Boolean {
        try {
            when (entry.kind) {
                RememberedStatus.Kind.TRACKER -> {
                    val trackerId = entry.key.substringBefore('/').toLongOrNull() ?: return true
                    val saved = entry.key.substringAfter('/', "") // empty for entries saved by 0.9.5
                    val remoteId = saved.toLongOrNull()?.takeIf { it > 0 }
                    val remoteUrl = saved.takeIf { it.startsWith(URL_PREFIX) }?.removePrefix(URL_PREFIX)?.takeIf { it.isNotBlank() }
                    // A suffix that names no valid entry cannot be matched safely; forget it.
                    if (saved.isNotEmpty() && remoteId == null && remoteUrl == null) return true
                    val tracker = trackerManager.get(trackerId) ?: return true
                    // KMK: an entry that names no remote entry (0.9.5) may now be linked to a different one, so
                    // never write to it; keep it while that link stays Dropped.
                    val verified = remoteId != null || remoteUrl != null
                    val track = tracks.firstOrNull {
                        it.trackerId == trackerId &&
                            (!verified || if (remoteId != null) it.remoteId == remoteId else it.remoteId <= 0 && it.remoteUrl == remoteUrl)
                    } ?: return true
                    val dropped = tracker.getStatusList().firstOrNull { tracker.getStatus(it) == MR.strings.dropped }
                    if (track.status != dropped) return true
                    if (!verified) return false
                    if (!tracker.isLoggedIn) return false
                    tracker.setRemoteStatus(track.toDbTrack(), entry.previous.toLongOrNull() ?: return true)
                }
                RememberedStatus.Kind.LOCAL -> {
                    val work = localTrackerRepository.getWork(entry.key) ?: return true
                    if (work.status != LocalTrackedWorkStatus.DROPPED) return true
                    val status = LocalTrackedWorkStatus.entries.firstOrNull { it.name == entry.previous } ?: return true
                    localTrackerRepository.upsertWork(work.copy(status = status, updatedAt = System.currentTimeMillis()))
                }
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Could not restore a tracking status after a rating change" }
            return false
        }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Could not update tracking status after a rating change" }
        }
    }
}

private const val URL_PREFIX = "url:"

/** A status Dropped replaced, kept so taking the reaction back can restore it. */
internal data class RememberedStatus(val mangaId: Long, val kind: Kind, val key: String, val previous: String) {
    enum class Kind { TRACKER, LOCAL }

    fun encode(): String = listOf(mangaId, kind.name, key, previous).joinToString(SEPARATOR)

    /** KMK: the tracker or local work this entry restores, ignoring which remote entry it was. */
    val slot: String get() = "${kind.name}:${key.substringBefore('/')}"

    companion object {
        private const val SEPARATOR = "\u001F"

        fun decode(raw: String): RememberedStatus? {
            val parts = raw.split(SEPARATOR)
            if (parts.size != 4) return null
            val kind = Kind.entries.firstOrNull { it.name == parts[1] } ?: return null
            return RememberedStatus(parts[0].toLongOrNull() ?: return null, kind, parts[2], parts[3])
        }
    }
}

/** Which rating changes should drop a manga, and which should put its old status back. Pure, so it can be tested alone. */
internal object RatingDropDecision {
    /** Only fresh, hand-made changes count. A restore or sync rewrites many ratings at once with old timestamps. */
    const val FRESH_WINDOW_MS = 2 * 60 * 1000L
    const val MAX_CHANGES = 50

    internal val dropping = setOf(MangaRating.DISLIKE.value, MangaRating.NOT_INTERESTED.value)

    data class Changes(val toDrop: List<MangaTaste>, val toRestore: List<Long>)

    fun changes(before: Map<Long, MangaTaste>, after: Map<Long, MangaTaste>, now: Long): Changes {
        val toDrop = after.values.filter { taste ->
            taste.rating in dropping && before[taste.mangaId]?.rating !in dropping && now - taste.updatedAt in 0..FRESH_WINDOW_MS
        }
        val toRestore = before.values
            .filter { it.rating in dropping && after[it.mangaId]?.rating !in dropping }
            .map { it.mangaId }
        if (toDrop.size + toRestore.size > MAX_CHANGES) return Changes(emptyList(), emptyList())
        return Changes(toDrop, toRestore)
    }
}

// KMK <--
