package eu.kanade.domain.track.interactor

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.matching.ConfirmedMangaGroupTargets
import exh.recs.matching.GroupTrackingMembershipCoordinator
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

// KMK v0.8.24 -->
/**
 * With "Track linked versions together" on, linking a tracker entry to one version also links the same entry to every
 * confirmed linked version that has no entry on that tracker yet. Local database only: no tracker request is made and no
 * chapter is marked on another source; each version syncs its chapters when it is opened or refreshed. A version already
 * linked to a different entry on that tracker is left alone. Any failure is logged and never affects the original link.
 */
class ShareTrackerBindingWithLinkedVersions(
    private val sourcePreferences: () -> SourcePreferences = { Injekt.get() },
    private val getManga: () -> GetManga = { Injekt.get() },
    private val confirmedTargets: () -> ConfirmedMangaGroupTargets = { Injekt.get() },
    private val getTracks: () -> GetTracks = { Injekt.get() },
    private val insertTrack: () -> InsertTrack = { Injekt.get() },
) {

    suspend fun await(bound: Track, recipientIds: Set<Long>? = null) {
        try {
            shareForGroupSetup(bound, recipientIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "KMK tracker: could not link the entry to other versions" }
        }
    }

    /** The retry owner needs database failures to leave this step pending. */
    internal suspend fun shareForGroupSetup(bound: Track) = shareForGroupSetup(bound, null)

    internal suspend fun shareForGroupSetup(bound: Track, recipientIds: Set<Long>?) {
        if (bound.remoteId <= 0L) return
        if (!sourcePreferences().confirmedTrackedVersionLocalTrackingPropagationEnabled().get()) return
        val origin = getManga().await(bound.mangaId) ?: return
        val siblingIds = confirmedTargets().await(origin).map { it.id }
            .filter { it != bound.mangaId && (recipientIds == null || it in recipientIds) }
            .distinct()
        if (siblingIds.isEmpty()) return
        val existing = getTracks().await(siblingIds)
        val writer = insertTrack()
        TrackerBindingSharePolicy.newBindings(bound, siblingIds, existing).forEach { writer.insertIfAbsent(it) }
    }
}

object TrackerBindingSharePolicy {

    /** Rows to insert: one per sibling that has no entry on [bound]'s tracker, each a copy of [bound] for that sibling. */
    fun newBindings(bound: Track, siblingMangaIds: List<Long>, existingBySibling: Map<Long, List<Track>>): List<Track> =
        siblingMangaIds
            .filter { it != bound.mangaId }
            .distinct()
            .filter { siblingId -> existingBySibling[siblingId].orEmpty().none { it.trackerId == bound.trackerId } }
            .map { siblingId -> bound.copy(id = 0L, mangaId = siblingId) }
}
// KMK <--

// KMK -->
/** Keep a bulk bind's progress follow-up inside the same account, title and recipient list. */
internal class BatchProgressScope(
    private val repository: TrackRepository,
    private val mangaId: Long,
    private val trackerId: Long,
    private val remoteId: Long,
    private val recipients: Set<Long>,
    private val eligible: suspend () -> Boolean = { true },
    private val group: GroupBinding? = null,
    private val validateLinks: suspend (Track?) -> Boolean = { true },
    private val guardMembership: Boolean = false,
    private val current: () -> Boolean,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<BatchProgressScope>

    class GroupBinding(
        val names: List<String>,
        val readingChapter: Int?,
        val persist: suspend (Track) -> Boolean,
        val stillLinked: suspend (Track) -> Boolean,
    )

    fun initialGroupChapter(total: Long): Int? = group?.readingChapter?.takeIf { total == 0L || it <= total }

    private var saved: Track? = null

    suspend fun persistGroup(bound: Track): Boolean {
        val binding = group ?: return false
        check(bound.mangaId == mangaId && bound.trackerId == trackerId && bound.remoteId == remoteId)
        check(current() && binding.persist(bound))
        return true
    }

    suspend fun checkFollowUp() {
        if (group != null) check(current() && group.stillLinked(checkNotNull(saved)) && current())
        if (guardMembership) check(current() && eligible() && current())
    }

    suspend fun persistSingle(save: suspend () -> Unit) {
        if (!guardMembership) return save()
        GroupTrackingMembershipCoordinator.withMembershipLock {
            checkFollowUp()
            check(validateLinks(null) && current())
            save()
        }
    }

    suspend fun validateDispatch() {
        val allowed = try {
            if (group != null && saved != null) {
                checkFollowUp()
                true
            } else {
                current() && eligible() && validateLinks(saved) && current()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw TrackerBindNotStartedException(e)
        }
        if (!allowed) throw TrackerBindNotStartedException(IllegalStateException("Tracker link no longer requested"))
    }

    suspend fun capture(bound: Track) {
        val row = repository.getTracksByMangaId(mangaId).single { it.trackerId == trackerId }
        check(row.copy(id = bound.id) == bound && current())
        saved = row
        checkFollowUp()
    }

    suspend fun send(target: Track, upload: suspend () -> Track) {
        check(target.mangaId == mangaId && target.trackerId == trackerId && target.remoteId == remoteId)
        val before = repository.getTracksByRemoteId(trackerId, remoteId).filter { it.mangaId in recipients }
        check(current() && before.any { it == saved })
        checkFollowUp()
        val updated = upload()
        checkFollowUp()
        check(updated.mangaId == mangaId && updated.trackerId == trackerId && updated.remoteId == remoteId)
        var complete = true
        for (row in before.sortedByDescending { it.mangaId == mangaId }) {
            check(current())
            val next = TrackLinkedVersionMirrorPolicy.mirror(row, updated) ?: continue
            if (!repository.updateIfUnchanged(row, next)) complete = false
        }
        check(complete)
    }
}
// KMK <--
