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
                if (before == null || sourcePreferences.evaluationMode().get()) return@onEach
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
                saved += RememberedStatus(taste.mangaId, RememberedStatus.Kind.TRACKER, track.trackerId.toString(), track.status.toString()).encode()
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
            remembered.set(remembered.get().filterNot { RememberedStatus.decode(it)?.mangaId == taste.mangaId }.toSet() + saved)
        }
    }

    private suspend fun restore(mangaId: Long) {
        val all = remembered.get()
        val mine = all.mapNotNull(RememberedStatus::decode).filter { it.mangaId == mangaId }
        if (mine.isEmpty()) return
        remembered.set(all.filterNot { RememberedStatus.decode(it)?.mangaId == mangaId }.toSet())
        var tracks = emptyList<tachiyomi.domain.track.model.Track>()
        guarded { tracks = getTracks.await(mangaId) }
        mine.forEach { entry ->
            guarded {
                when (entry.kind) {
                    RememberedStatus.Kind.TRACKER -> {
                        val trackerId = entry.key.toLongOrNull() ?: return@guarded
                        val tracker = trackerManager.get(trackerId) ?: return@guarded
                        val track = tracks.firstOrNull { it.trackerId == trackerId } ?: return@guarded
                        val dropped = tracker.getStatusList().firstOrNull { tracker.getStatus(it) == MR.strings.dropped }
                        if (!tracker.isLoggedIn || track.status != dropped) return@guarded
                        tracker.setRemoteStatus(track.toDbTrack(), entry.previous.toLongOrNull() ?: return@guarded)
                    }
                    RememberedStatus.Kind.LOCAL -> {
                        val work = localTrackerRepository.getWork(entry.key) ?: return@guarded
                        if (work.status != LocalTrackedWorkStatus.DROPPED) return@guarded
                        val status = LocalTrackedWorkStatus.entries.firstOrNull { it.name == entry.previous } ?: return@guarded
                        localTrackerRepository.upsertWork(work.copy(status = status, updatedAt = System.currentTimeMillis()))
                    }
                }
            }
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

/** A status Dropped replaced, kept so taking the reaction back can restore it. */
internal data class RememberedStatus(val mangaId: Long, val kind: Kind, val key: String, val previous: String) {
    enum class Kind { TRACKER, LOCAL }

    fun encode(): String = listOf(mangaId, kind.name, key, previous).joinToString(SEPARATOR)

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

    private val dropping = setOf(MangaRating.DISLIKE.value, MangaRating.NOT_INTERESTED.value)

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
