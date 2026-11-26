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
import exh.util.groupUndoLinkConflicts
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
    ): GroupUndoOutcome = undoMutex.withLock {
        val entry = GroupUndoJournal.snapshot().find { it.id == entryId }
            ?: return@withLock GroupUndoOutcome(GroupUndoResult.FAILED)
        if (!entry.reversible) return@withLock GroupUndoOutcome(GroupUndoResult.CONFLICT, entry.actionType)
        var recovery = GroupUndoJournal.recoveryFor(entryId)
        var membershipRestored = recovery != null
        try {
            if (recovery == null) {
                val outcome = GroupTrackingMembershipCoordinator.withMembershipLock {
                    val current = entry.touchedKeys.associateWith { links.awaitBySourceUrl(it.source, it.url) }
                    val conflict = current.any { (key, link) -> groupUndoLinkConflicts(entry.expectedPostLinks[key], link) } ||
                        entry.touchedGroupIds.any { groupUndoPrimaryConflicts(entry.expectedPostPrimaries[it], primaries.awaitByGroupId(it)) }
                    if (conflict) return@withMembershipLock GroupUndoOutcome(GroupUndoResult.CONFLICT, entry.actionType)
                    if (entry.actionType != GroupJournalActionType.SET_PRIMARY) {
                        recovery = recoveryFor(entry)
                        separate(
                            current.filter { (key, link) -> link != null && link.groupId != entry.previousLinks[key]?.groupId }
                                .keys.map { it.source to it.url }.toSet(),
                        )
                    }
                    service.restore(entryId, recovery)
                }
                if (outcome.result != GroupUndoResult.RESTORED) return@withLock outcome
                membershipRestored = true
            }
            val pending = recovery ?: return@withLock GroupUndoOutcome(GroupUndoResult.RESTORED, entry.actionType)
            finish(entry, pending, confirmations)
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

    private suspend fun finish(
        entry: GroupJournalEntry,
        pending: GroupUndoRecovery,
        confirmations: GroupJoinConfirmations,
    ): GroupUndoOutcome {
        suspend fun isCurrentLocked(): Boolean =
            GroupUndoJournal.recoveryFor(entry.id) === pending &&
                entry.previousLinks.all { (key, expected) ->
                    links.awaitBySourceUrl(key.source, key.url)?.let(GroupLinkSnapshot::from) == expected
                } &&
                pending.members.all { (id, expected) ->
                    links.awaitByGroupId(id).map(GroupLinkSnapshot::from).toSet() == expected
                } &&
                pending.primaries.all { (id, expected) ->
                    primaries.awaitByGroupId(id)?.let(GroupPrimarySnapshot::from) == expected
                }

        fun stop(): GroupUndoOutcome {
            GroupUndoJournal.removeById(entry.id)
            return GroupUndoOutcome(GroupUndoResult.RECOVERY_CONFLICT, entry.actionType)
        }

        val current = GroupTrackingMembershipCoordinator.withMembershipLock {
            if (!isCurrentLocked()) return@withMembershipLock false
            if (!pending.confirmationsReversed) {
                confirmations.reverseForAction(entry.id, requireComplete = true)
                pending.confirmationsReversed = true
            }
            if (!pending.confirmationsRestored) {
                confirmations.restoreClearedBy(entry.id)
                pending.confirmationsRestored = true
            }
            true
        }
        if (!current) return stop()

        var complete = true
        for (groupId in entry.previousLinks.values.mapNotNull { it?.groupId }.distinct()) {
            val members = pending.members.getValue(groupId)
            if (members.size < 2) continue
            val progress = pending.sharing.getOrPut(groupId) { ConfirmedGroupJoinSynchronizer.JoinProgress() }
            val outcome = synchronizer.value.resumeUndo(groupId, members.map { it.source to it.url }, progress) {
                isCurrentLocked()
            }
            if (outcome.membershipChanged) return stop()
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
