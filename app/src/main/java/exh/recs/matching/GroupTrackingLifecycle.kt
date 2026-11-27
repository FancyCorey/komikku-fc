package exh.recs.matching

import exh.util.GroupJournalActionType
import exh.util.GroupJournalEntry
import exh.util.GroupLinkSnapshot
import exh.util.GroupPrimarySnapshot
import exh.util.GroupUndoJournal
import exh.util.GroupUndoOutcome
import exh.util.GroupUndoRecovery
import exh.util.GroupUndoResult
import exh.util.GroupUndoService
import exh.util.RatedLinkKey
import exh.util.groupUndoPrimaryConflicts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Group membership changes retain current tracking data; no tracking snapshots are restored. */
class GroupTrackingLifecycle(
    private val links: GetCrossSourceMangaLinks = Injekt.get(),
    private val primaries: GetCrossSourceGroupPrimary = Injekt.get(),
    private val synchronizer: Lazy<ConfirmedGroupJoinSynchronizer> = lazy { ConfirmedGroupJoinSynchronizer() },
    private val repository: Lazy<LocalTrackerRepository> = lazy { Injekt.get() },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Caller holds the membership coordinator across this call and the corresponding link write. */
    suspend fun separate(sources: Set<Pair<Long, String>>) {
        if (sources.isNotEmpty()) repository.value.separateSources(sources, clock())
    }

    suspend fun undo(
        entryId: String,
        service: GroupUndoService,
        confirmations: GroupJoinConfirmations,
        suppressAutomaticJoin: (Set<Pair<Long, String>>) -> Unit = {},
    ): GroupUndoOutcome = undoMutex.withLock {
        val entry = GroupUndoJournal.snapshot().find { it.id == entryId }
            ?: return@withLock GroupUndoOutcome(GroupUndoResult.FAILED)
        if (!entry.reversible) return@withLock GroupUndoOutcome(GroupUndoResult.CONFLICT, entry.actionType)
        var recovery = GroupUndoJournal.recoveryFor(entryId)
        var membershipRestored = recovery != null
        try {
            val terminal = GroupTrackingMembershipCoordinator.withMembershipLock {
                if (recovery == null) {
                    if (entry.actionType == GroupJournalActionType.SET_PRIMARY) {
                        return@withMembershipLock service.restore(entryId)
                    }
                    if (GroupUndoJournal.isSuperseded(entryId)) {
                        return@withMembershipLock GroupUndoOutcome(GroupUndoResult.CONFLICT, entry.actionType)
                    }
                    val fold = entry.foldTracking
                    val foldDetach = if (fold == null) {
                        null
                    } else {
                        fold.safeDetach(repository.value, entry.id)
                            ?: return@withMembershipLock GroupUndoOutcome(GroupUndoResult.CONFLICT, entry.actionType)
                    }
                    val next = recoveryFor(entry)
                    val outcome = service.restore(entryId, next) { detached ->
                        val ungrouped = detached.filterTo(mutableSetOf()) { (source, url) -> entry.previousLinks[RatedLinkKey(source, url)] == null }
                        // Remember the explicit choice before the database write under the same membership lock.
                        if (ungrouped.isNotEmpty()) suppressAutomaticJoin(ungrouped)
                        separate(foldDetach?.intersect(detached) ?: detached)
                    }
                    if (outcome.result != GroupUndoResult.RESTORED) return@withMembershipLock outcome
                    recovery = next
                    membershipRestored = true
                }
                // Backup capture must see the restored links and their local identity decisions together.
                val pending = checkNotNull(recovery)
                if (!isCurrentLocked(entry, pending)) return@withMembershipLock stop(entry)
                if (!pending.confirmationsReversed) {
                    confirmations.reverseForAction(entry.id, requireComplete = true)
                    pending.confirmationsReversed = true
                }
                if (!pending.confirmationsRestored) {
                    confirmations.restoreClearedBy(entry.id)
                    pending.confirmationsRestored = true
                }
                null
            }
            terminal ?: finishSharing(entry, checkNotNull(recovery))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            GroupUndoOutcome(if (membershipRestored) GroupUndoResult.MEMBERSHIP_RESTORED else GroupUndoResult.FAILED, entry.actionType)
        }
    }

    /** Build the expected restored state before any write. Include peers and groups this operation moved rows out of. */
    private suspend fun recoveryFor(entry: GroupJournalEntry): GroupUndoRecovery {
        val groups = (entry.previousLinks.values + entry.expectedPostLinks.values).mapNotNull { it?.groupId }.toSet()
        val expectedMembers = groups.associateWith { id ->
            links.awaitByGroupId(id)
                .filterNot { RatedLinkKey(it.source, it.url) in entry.touchedKeys }
                .map(GroupLinkSnapshot::from)
                .toSet() + entry.previousLinks.values.filterNotNull().filter { it.groupId == id }
        }
        val expectedPrimaries = (groups + entry.touchedGroupIds).associateWith { id ->
            if (id in entry.touchedGroupIds) {
                entry.previousPrimaries[id]
            } else {
                primaries.awaitByGroupId(id)?.let(GroupPrimarySnapshot::from)
            }
        }
        return GroupUndoRecovery(expectedMembers, expectedPrimaries)
    }

    private suspend fun isCurrentLocked(entry: GroupJournalEntry, pending: GroupUndoRecovery): Boolean =
        GroupUndoJournal.recoveryFor(entry.id) === pending &&
            !GroupUndoJournal.isSuperseded(entry.id) &&
            entry.previousLinks.all { (key, expected) ->
                links.awaitBySourceUrl(key.source, key.url)?.let(GroupLinkSnapshot::from) == expected
            } &&
            pending.members.all { (id, expected) ->
                links.awaitByGroupId(id).map(GroupLinkSnapshot::from).toSet() == expected
            } &&
            pending.primaries.all { (id, expected) ->
                val current = primaries.awaitByGroupId(id)
                val watchedOnly = entry.foldTracking != null && id in entry.touchedGroupIds &&
                    entry.previousPrimaries[id] == entry.expectedPostPrimaries[id]
                if (watchedOnly) {
                    // Undo watches this edition but leaves its primary row untouched.
                    !groupUndoPrimaryConflicts(expected, current)
                } else {
                    current?.let(GroupPrimarySnapshot::from) == expected
                }
            }

    private fun stop(entry: GroupJournalEntry): GroupUndoOutcome {
        GroupUndoJournal.removeById(entry.id)
        return GroupUndoOutcome(GroupUndoResult.RECOVERY_CONFLICT, entry.actionType)
    }

    private suspend fun finishSharing(entry: GroupJournalEntry, pending: GroupUndoRecovery): GroupUndoOutcome {
        var complete = true
        // Fold Undo preserves donor tracker mappings, including links that predate this fold.
        val restoredGroups = if (entry.foldTracking == null) entry.previousLinks.values.mapNotNull { it?.groupId }.distinct() else emptyList()
        for (groupId in restoredGroups) {
            val members = pending.members.getValue(groupId)
            if (members.size < 2) continue
            val progress = pending.sharing.getOrPut(groupId) { ConfirmedGroupJoinSynchronizer.JoinProgress() }
            val outcome = synchronizer.value.resumeUndo(groupId, members.map { it.source to it.url }, progress) {
                isCurrentLocked(entry, pending)
            }
            if (outcome.membershipChanged) return stop(entry)
            complete = complete && outcome.sharingComplete
        }
        if (!complete) return GroupUndoOutcome(GroupUndoResult.MEMBERSHIP_RESTORED, entry.actionType)
        GroupUndoJournal.removeById(entry.id)
        return GroupUndoOutcome(GroupUndoResult.RESTORED, entry.actionType)
    }

    private companion object {
        val undoMutex = Mutex()
    }
}
