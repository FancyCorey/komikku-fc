package exh.util

import exh.recs.links.TrackedGroupCategoryStore
import tachiyomi.domain.taste.model.CrossSourceGroupChanges
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.tracker.repository.LocalTrackerRepository
import java.util.UUID

// KMK v0.8.20 -->
/**
 * Evaluation Mode Undo Journal for the cross-source link-group mutations (merge, remove-from-group,
 * ungroup) -- a sibling typed family in the broader Action History, kept separate rather than folded
 * into [EvaluationJournalEntry] because a group
 * mutation snapshots a different, richer shape: a set of complete link rows plus primary-version rows
 * spanning potentially several groups, not a single manga's rating.
 *
 * Same in-memory-only, bounded, typed-inverse design as [EvaluationModeUndoJournal]. It deliberately
 * avoids generic snapshot/rollback: every field below is a concrete, named
 * link/primary row, never an opaque blob.
 */
data class RatedLinkKey(val source: Long, val url: String)

enum class GroupJournalActionType { MERGE, REMOVE_FROM_GROUP, UNGROUP, SET_PRIMARY, ADD_MEMBER, MOVE_MEMBER }

/** Immutable snapshot of a `manga_cross_source_link` row, safe to re-upsert verbatim during restore. */
data class GroupLinkSnapshot(
    val source: Long,
    val url: String,
    val groupId: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
) {
    fun toLink() = CrossSourceMangaLink(source = source, url = url, groupId = groupId, title = title, createdAt = createdAt, updatedAt = updatedAt)

    companion object {
        fun from(link: CrossSourceMangaLink) = GroupLinkSnapshot(link.source, link.url, link.groupId, link.title, link.createdAt, link.updatedAt)
    }
}

/** Immutable snapshot of a `manga_cross_source_group_primary` row. */
data class GroupPrimarySnapshot(val groupId: String, val source: Long, val url: String, val updatedAt: Long) {
    fun toPrimary() = CrossSourceGroupPrimary(groupId = groupId, source = source, url = url, updatedAt = updatedAt)

    companion object {
        fun from(primary: CrossSourceGroupPrimary) = GroupPrimarySnapshot(primary.groupId, primary.source, primary.url, primary.updatedAt)
    }
}

/**
 * One reversible group mutation. [touchedKeys] is every `(source, url)` whose link row this action
 * changed; [previousLinks] holds that key's pre-action row (`null` = the key had no link row at all
 * before this action, e.g. a newly-grouped item). [expectedPostLinks] is what each key's row looks
 * like immediately after this action succeeded (`null` = the action deleted the row) -- used purely
 * for conflict detection, never written back directly. [touchedGroupIds]/[previousPrimaries]/
 * [expectedPostPrimaries] are the same idea for the `manga_cross_source_group_primary` table.
 *
 * A single entry always describes one whole operation (one merge, one remove-selection batch, one
 * ungroup) -- unlike [EvaluationJournalEntry]'s one-entry-per-manga model, there is no separate
 * "bulk" flag here because the entry itself is already the indivisible unit. This means eviction can
 * never split an operation: evicting the oldest entry always evicts the operation whole.
 */
data class GroupJournalEntry(
    val id: String,
    val timestamp: Long,
    val actionType: GroupJournalActionType,
    val touchedKeys: Set<RatedLinkKey>,
    val previousLinks: Map<RatedLinkKey, GroupLinkSnapshot?>,
    val expectedPostLinks: Map<RatedLinkKey, GroupLinkSnapshot?>,
    val touchedGroupIds: Set<String>,
    val previousPrimaries: Map<String, GroupPrimarySnapshot?>,
    val expectedPostPrimaries: Map<String, GroupPrimarySnapshot?>,
    val reversible: Boolean = true,
    val automaticExactNameJoin: Boolean = false,
    val foldTracking: GroupFoldTrackingUndo? = null,
    // Preserve undo ownership even after the bounded on-device log rolls over.
    val foldConfirmations: List<tachiyomi.domain.taste.model.CrossSourceIdentityDecision> = emptyList(),
) {
    companion object {
        fun newId(): String = UUID.randomUUID().toString()
    }
}

/**
 * The only source a fold may attach is its incoming title. Undo never detaches a donor version.
 */
data class GroupFoldTrackingUndo(
    val origin: CrossSourceRecordKey,
    val before: Map<CrossSourceRecordKey, String?>,
    val attachToWork: String?,
    val originalWorkSources: Set<CrossSourceRecordKey>,
) {
    /** Null means tracker membership changed and Undo/setup must stop. */
    internal suspend fun safeDetach(repository: LocalTrackerRepository, newWorkId: String): Set<Pair<Long, String>>? {
        val current = before.keys.associateWith { repository.getWorkIdBySourceUrl(it.source, it.url) }
        if (before.any { (key, work) -> key != origin && current[key] != work }) return null
        val currentOrigin = current[origin]
        val previousOrigin = before[origin]
        if (previousOrigin != null) return if (currentOrigin == previousOrigin) emptySet() else null
        if (attachToWork != null) {
            val expected = if (currentOrigin == attachToWork) originalWorkSources + origin else originalWorkSources
            val actual = repository.getSources(attachToWork).map { CrossSourceRecordKey(it.source, it.url) }.toSet()
            if (expected != actual) return null
        }
        return when (currentOrigin) {
            null -> emptySet()
            attachToWork -> setOf(origin.source to origin.url)
            newWorkId -> {
                if (attachToWork != null) return null
                val sources = repository.getSources(newWorkId).map { CrossSourceRecordKey(it.source, it.url) }.toSet()
                if (sources == setOf(origin)) emptySet() else null
            }
            else -> null
        }
    }
}

/** Exact rows expected after the membership transaction. Progress is kept only in this journal. */
internal class GroupUndoRecovery(
    val members: Map<String, Set<GroupLinkSnapshot>>,
    val primaries: Map<String, GroupPrimarySnapshot?>,
) {
    internal var confirmationsReversed = false
    internal var confirmationsRestored = false
    internal val sharing = mutableMapOf<String, exh.recs.matching.ConfirmedGroupJoinSynchronizer.JoinProgress>()
}

enum class GroupUndoResult {
    RESTORED,
    CONFLICT,
    FAILED,
    MEMBERSHIP_RESTORED,
    RECOVERY_CONFLICT,
    ;

    val membershipRestored: Boolean
        get() = this == RESTORED || this == MEMBERSHIP_RESTORED || this == RECOVERY_CONFLICT
}

data class GroupUndoOutcome(val result: GroupUndoResult, val actionType: GroupJournalActionType? = null)

/**
 * Bounded, thread-safe, in-memory journal for [GroupJournalEntry].
 *
 * KMK v0.9.0: large enough to keep a whole same-name merge batch (one entry per merged title, a few hundred at most) so the
 * batch can be undone in one step. An entry holds only the link and primary snapshots of the rows it touched.
 */
object GroupUndoJournal {
    const val MAX_ENTRIES = 300

    private val lock = Any()
    private val entries = ArrayDeque<GroupJournalEntry>()
    private val recoveries = mutableMapOf<String, GroupUndoRecovery>()

    fun record(entry: GroupJournalEntry) {
        val changedLinks = entry.touchedKeys
            .filter { entry.previousLinks[it]?.groupId != entry.expectedPostLinks[it]?.groupId }
            .mapTo(mutableSetOf()) { CrossSourceRecordKey(it.source, it.url) }
        val changedPrimaries = entry.touchedGroupIds.filter {
            val before = entry.previousPrimaries[it]
            val after = entry.expectedPostPrimaries[it]
            before?.source != after?.source || before?.url != after?.url
        }.toSet()
        val evicted = synchronized(lock) {
            CrossSourceGroupChanges.committed(changedLinks, changedPrimaries)
            watch(entry)
            entries.addLast(entry)
            if (entries.size > MAX_ENTRIES) {
                entries.removeFirst().id.also {
                    recoveries.remove(it)
                    CrossSourceGroupChanges.forget(it)
                }
            } else {
                null
            }
        }
        evicted?.let { exh.recs.matching.GroupJoinConfirmations.forgetClears(it) }
        // All merge writers, including Rated manga, record only committed changes here.
        if (entry.actionType == GroupJournalActionType.MERGE) {
            val undoable = snapshot().mapTo(mutableSetOf()) { it.id }
            TrackedGroupCategoryStore.fromApplication()?.update { it.recordMerge(entry, undoable) }
        }
        ActionHistoryDiagnosticTrace.recordCommitted(
            rowKey = entry.id,
            family = "group",
            operation = entry.actionType.name,
            readCount = entry.previousLinks.size + entry.previousPrimaries.size,
            writeCount = entry.expectedPostLinks.size + entry.expectedPostPrimaries.size,
            affectedCount = entry.touchedKeys.size + entry.touchedGroupIds.size,
            timestamp = entry.timestamp,
        )
    }

    private fun watch(entry: GroupJournalEntry) {
        CrossSourceGroupChanges.watch(
            entry.id,
            entry.touchedKeys.mapTo(mutableSetOf()) { CrossSourceRecordKey(it.source, it.url) },
            entry.touchedGroupIds,
        )
    }

    internal fun isSuperseded(id: String): Boolean = CrossSourceGroupChanges.hasChanged(id)

    /** Most recent first. */
    fun snapshot(): List<GroupJournalEntry> = synchronized(lock) { entries.toList().asReversed() }

    internal fun recoveryFor(id: String): GroupUndoRecovery? = synchronized(lock) { recoveries[id] }

    internal fun markMembershipRestored(id: String, recovery: GroupUndoRecovery) {
        synchronized(lock) {
            entries.find { it.id == id }?.let { entry ->
                // The committed Undo itself changed the watched rows. Start watching its restored state.
                watch(entry)
                recoveries[id] = recovery
            }
        }
    }

    fun removeById(id: String) {
        synchronized(lock) {
            entries.removeAll { it.id == id }
            recoveries.remove(id)
            CrossSourceGroupChanges.forget(id)
        }
        exh.recs.matching.GroupJoinConfirmations.forgetClears(id)
    }

    fun clear() {
        val ids = synchronized(lock) {
            val ids = entries.map { it.id }
            entries.clear()
            recoveries.clear()
            ids.forEach(CrossSourceGroupChanges::forget)
            ids
        }
        ids.forEach { exh.recs.matching.GroupJoinConfirmations.forgetClears(it) }
    }

    fun isEmpty(): Boolean = synchronized(lock) { entries.isEmpty() }
}
// KMK <--
