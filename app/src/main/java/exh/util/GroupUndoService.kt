package exh.util

import exh.recs.links.TrackedGroupCategoryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.taste.interactor.GetCrossSourceGroupPrimary
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.interactor.RestoreCrossSourceGroupState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.coroutines.coroutineContext

// KMK v0.8.20 -->
/**
 * Pure conflict check for a single touched link key: true when the link row currently in the
 * database no longer matches what this entry's own action produced (i.e. something else re-grouped,
 * merged, or ungrouped this manga after the journal entry was recorded). Only `groupId` is compared --
 * `title`/timestamps do not change grouping semantics and comparing them would produce false conflicts
 * on no-op writes.
 */
fun groupUndoLinkConflicts(expected: GroupLinkSnapshot?, current: tachiyomi.domain.taste.model.CrossSourceMangaLink?): Boolean =
    expected?.groupId != current?.groupId

/** Pure conflict check for a single touched group's primary-version row: compares `(source, url)` only. */
fun groupUndoPrimaryConflicts(expected: GroupPrimarySnapshot?, current: tachiyomi.domain.taste.model.CrossSourceGroupPrimary?): Boolean =
    expected?.source != current?.source || expected?.url != current?.url

/**
 * Restore logic for [GroupUndoJournal] entries (merge / remove-from-group / ungroup).
 *
 * Restore contract, per entry:
 * 1. Re-read the *current* link row for every [GroupJournalEntry.touchedKeys] and the current primary
 *    row for every [GroupJournalEntry.touchedGroupIds].
 * 2. If any current row no longer matches the entry's own recorded post-action state
 *    ([GroupJournalEntry.expectedPostLinks]/[expectedPostPrimaries]) -- something else changed the
 *    grouping after this entry was recorded -- the whole restore is refused as a conflict. **Never
 *    partially restored, never force-restored.**
 * 3. Otherwise, separate tracking and restore the previous link/primary rows in the same
 *    database transaction. A failed restore rolls back the split as well.
 * 4. After commit, finish the entry or publish its pending recovery phase.
 */
class GroupUndoService(
    private val getCrossSourceMangaLinks: GetCrossSourceMangaLinks = Injekt.get(),
    private val getCrossSourceGroupPrimary: GetCrossSourceGroupPrimary = Injekt.get(),
    private val restoreCrossSourceGroupState: RestoreCrossSourceGroupState = Injekt.get(),
    private val inTransaction: suspend (suspend () -> Boolean) -> Boolean = { block ->
        Injekt.get<DatabaseHandler>().await(inTransaction = true) { block() }
    },
) {
    internal suspend fun restore(
        entryId: String,
        recovery: GroupUndoRecovery? = null,
        separate: (suspend (Set<Pair<Long, String>>) -> Unit)? = null,
    ): GroupUndoOutcome {
        val entry = GroupUndoJournal.snapshot().find { it.id == entryId } ?: return GroupUndoOutcome(GroupUndoResult.FAILED)
        if (!entry.reversible || GroupUndoJournal.isSuperseded(entryId) || GroupUndoJournal.recoveryFor(entryId) != null) {
            return GroupUndoOutcome(GroupUndoResult.CONFLICT, entry.actionType)
        }
        return try {
            val linkUpserts = entry.previousLinks.values.filterNotNull().map { it.toLink() }
            val linkDeletes = entry.touchedKeys.filter { entry.previousLinks[it] == null }.map { it.source to it.url }
            val restoredPrimaryIds = if (entry.foldTracking == null) {
                entry.touchedGroupIds
            } else {
                entry.touchedGroupIds.filter { entry.previousPrimaries[it] != entry.expectedPostPrimaries[it] }
            }
            val primaryUpserts = restoredPrimaryIds.mapNotNull { entry.previousPrimaries[it]?.toPrimary() }
            val primaryDeletes = restoredPrimaryIds.filter { entry.previousPrimaries[it] == null }

            coroutineContext.ensureActive()
            val restore: suspend () -> Boolean = restore@{
                if (GroupUndoJournal.isSuperseded(entryId)) return@restore false
                val current = entry.touchedKeys.associateWith { getCrossSourceMangaLinks.awaitBySourceUrl(it.source, it.url) }
                if (current.any { (key, link) -> groupUndoLinkConflicts(entry.expectedPostLinks[key], link) } ||
                    entry.touchedGroupIds.any { groupId ->
                        groupUndoPrimaryConflicts(entry.expectedPostPrimaries[groupId], getCrossSourceGroupPrimary.awaitByGroupId(groupId))
                    }
                ) {
                    return@restore false
                }
                separate?.invoke(
                    current.filter { (key, link) -> link != null && link.groupId != entry.previousLinks[key]?.groupId }
                        .keys.map { it.source to it.url }.toSet(),
                )
                restoreCrossSourceGroupState.await(linkUpserts, linkDeletes, primaryUpserts, primaryDeletes)
                true
            }

            // Publish the new phase after the outer transaction commits, even if the screen goes away.
            val restored = withContext(NonCancellable) {
                val committed = inTransaction(restore)
                if (committed) {
                    if (entry.actionType == GroupJournalActionType.MERGE) {
                        TrackedGroupCategoryStore.fromApplication()?.update { it.undoMerge(entry.id) }
                    }
                    if (recovery == null) {
                        GroupUndoJournal.removeById(entry.id)
                    } else {
                        GroupUndoJournal.markMembershipRestored(entryId, recovery)
                    }
                }
                committed
            }
            GroupUndoOutcome(if (restored) GroupUndoResult.RESTORED else GroupUndoResult.CONFLICT, entry.actionType)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GroupUndoOutcome(GroupUndoResult.FAILED, entry.actionType)
        }
    }
}
// KMK <--
