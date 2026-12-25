package exh.util

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.loved.RatedGroupMergePlanner
import tachiyomi.domain.taste.model.CrossSourceGroupPrimary
import tachiyomi.domain.taste.model.CrossSourceMangaLink

// KMK v0.8.20 -->
/**
 * Builds not-yet-committed [GroupJournalEntry] snapshots for the three group mutations (merge,
 * remove-from-group, ungroup). Mirrors [EvaluationModeJournalRecorder]'s build-before/commit-after
 * contract: every `build*` function here only reads pre-action state and returns an entry -- callers
 * must call [GroupUndoJournal.record] themselves, and only after their write actually succeeds, so a
 * failed mutation can never leave a stale journal entry describing a change that never happened.
 *
 * The journal is a normal-user recovery surface. Evaluation Mode does not
 * suppress group undo capture; the snapshots remain bounded and contain only
 * the local link state needed for a guarded inverse.
 */
object GroupUndoRecorder {

    /**
     * @param plan the already-computed merge plan (see `RatedGroupMergePlanner`); [plan]'s `writes`
     * are exactly the post-action expected state for every touched key.
     * @param existingGroupMembers the same pre-merge `groupId -> members` map the caller already
     * fetched to build [plan] -- reused here as the source of pre-action link snapshots so no extra
     * database read is needed.
     */
    fun buildMergeEntry(
        sourcePreferences: SourcePreferences,
        plan: exh.recs.loved.RatedGroupMergePlanner.MergePlan,
        existingGroupMembers: Map<String, List<CrossSourceMangaLink>>,
    ): GroupJournalEntry? {
        if (plan.writes.isEmpty()) return null
        val previousByKey: Map<RatedLinkKey, CrossSourceMangaLink> = existingGroupMembers.values
            .flatten()
            .associateBy { RatedLinkKey(it.source, it.url) }

        val touchedKeys = plan.writes.map { RatedLinkKey(it.source, it.url) }.toSet()
        val previousLinks = touchedKeys.associateWith { key -> previousByKey[key]?.let { GroupLinkSnapshot.from(it) } }
        val expectedPostLinks = plan.writes.associate { RatedLinkKey(it.source, it.url) to GroupLinkSnapshot.from(it) }

        return GroupJournalEntry(
            id = GroupJournalEntry.newId(),
            timestamp = System.currentTimeMillis(),
            actionType = GroupJournalActionType.MERGE,
            touchedKeys = touchedKeys,
            previousLinks = previousLinks,
            expectedPostLinks = expectedPostLinks,
            // KMK v0.8.20: mergeSelectedIntoGroup() never touches primary-version rows, so there is
            // nothing to snapshot/restore there for a merge.
            touchedGroupIds = emptySet(),
            previousPrimaries = emptyMap(),
            expectedPostPrimaries = emptyMap(),
        )
    }

    internal data class FoldWrite(
        val entry: GroupJournalEntry?,
        val primaryUpserts: List<CrossSourceGroupPrimary>,
        val primaryDeletes: List<String>,
    )

    /** Capture the existing journal inverse and primary transfer for a single membership transaction. */
    internal suspend fun prepareFold(
        preferences: SourcePreferences,
        plan: RatedGroupMergePlanner.MergePlan,
        members: Map<String, List<CrossSourceMangaLink>>,
        now: Long,
        readPrimary: suspend (String) -> CrossSourceGroupPrimary?,
        watchDestination: Boolean = false,
    ): FoldWrite {
        val entry = buildMergeEntry(preferences, plan, members)
        val removed = plan.mergedGroupIds.mapNotNull { readPrimary(it) }
        if (removed.isEmpty() && !watchDestination) return FoldWrite(entry, emptyList(), emptyList())
        val destination = readPrimary(plan.targetGroupId)?.let(GroupPrimarySnapshot::from)
        val promoted = if (destination == null) {
            removed.firstOrNull { primary ->
                members.getValue(primary.groupId).any { it.source == primary.source && it.url == primary.url }
            }?.let { it.copy(groupId = plan.targetGroupId, updatedAt = maxOf(now, it.updatedAt)) }
        } else {
            null
        }
        val watch = watchDestination || promoted != null
        val before = removed.associate { it.groupId to GroupPrimarySnapshot.from(it) } +
            if (watch) mapOf(plan.targetGroupId to destination) else emptyMap()
        val after = removed.associate { it.groupId to null } +
            if (watch) mapOf(plan.targetGroupId to (promoted?.let(GroupPrimarySnapshot::from) ?: destination)) else emptyMap()
        val journal = entry?.copy(touchedGroupIds = before.keys, previousPrimaries = before, expectedPostPrimaries = after)
        return FoldWrite(journal, listOfNotNull(promoted), removed.map { it.groupId })
    }

    /** @param removals each removed key paired with its full pre-removal link row (read before the delete). */
    fun buildRemoveFromGroupEntry(
        sourcePreferences: SourcePreferences,
        removals: List<Pair<RatedLinkKey, CrossSourceMangaLink>>,
    ): GroupJournalEntry? {
        if (removals.isEmpty()) return null
        val touchedKeys = removals.map { it.first }.toSet()
        val previousLinks = removals.associate { (key, link) -> key to GroupLinkSnapshot.from(link) }
        val expectedPostLinks = touchedKeys.associateWith { null as GroupLinkSnapshot? }
        return GroupJournalEntry(
            id = GroupJournalEntry.newId(),
            timestamp = System.currentTimeMillis(),
            actionType = GroupJournalActionType.REMOVE_FROM_GROUP,
            touchedKeys = touchedKeys,
            previousLinks = previousLinks,
            expectedPostLinks = expectedPostLinks,
            touchedGroupIds = emptySet(),
            previousPrimaries = emptyMap(),
            expectedPostPrimaries = emptyMap(),
        )
    }

    /** @param previousLinks every link row the group had, read before the ungroup delete. */
    fun buildUngroupEntry(
        sourcePreferences: SourcePreferences,
        groupId: String,
        previousLinks: List<CrossSourceMangaLink>,
        previousPrimary: CrossSourceGroupPrimary?,
    ): GroupJournalEntry? {
        if (previousLinks.isEmpty()) return null
        val touchedKeys = previousLinks.map { RatedLinkKey(it.source, it.url) }.toSet()
        val previousLinkSnapshots = previousLinks.associate { RatedLinkKey(it.source, it.url) to GroupLinkSnapshot.from(it) }
        val expectedPostLinks = touchedKeys.associateWith { null as GroupLinkSnapshot? }
        return GroupJournalEntry(
            id = GroupJournalEntry.newId(),
            timestamp = System.currentTimeMillis(),
            actionType = GroupJournalActionType.UNGROUP,
            touchedKeys = touchedKeys,
            previousLinks = previousLinkSnapshots,
            expectedPostLinks = expectedPostLinks,
            touchedGroupIds = setOf(groupId),
            previousPrimaries = mapOf(groupId to previousPrimary?.let { GroupPrimarySnapshot.from(it) }),
            expectedPostPrimaries = mapOf(groupId to null),
        )
    }

    /** Builds the narrow inverse for changing only a group's selected primary version. */
    fun buildSetPrimaryEntry(
        sourcePreferences: SourcePreferences,
        groupId: String,
        previousPrimary: CrossSourceGroupPrimary?,
        newPrimary: RatedLinkKey,
    ): GroupJournalEntry? = buildSetPrimariesEntry(
        previous = previousPrimary?.let { mapOf(groupId to it) }.orEmpty(),
        chosen = mapOf(groupId to newPrimary),
    )

    /** One inverse for changing the main source of several groups together. Groups that keep their main are left out. */
    fun buildSetPrimariesEntry(
        previous: Map<String, CrossSourceGroupPrimary>,
        chosen: Map<String, RatedLinkKey>,
    ): GroupJournalEntry? {
        val changed = chosen.filter { (id, key) -> previous[id]?.let { it.source == key.source && it.url == key.url } != true }
        if (changed.isEmpty()) return null
        return GroupJournalEntry(
            id = GroupJournalEntry.newId(),
            timestamp = System.currentTimeMillis(),
            actionType = GroupJournalActionType.SET_PRIMARY,
            touchedKeys = emptySet(),
            previousLinks = emptyMap(),
            expectedPostLinks = emptyMap(),
            touchedGroupIds = changed.keys.toSet(),
            previousPrimaries = changed.keys.associateWith { id -> previous[id]?.let { GroupPrimarySnapshot.from(it) } },
            expectedPostPrimaries = changed.mapValues { (id, key) ->
                GroupPrimarySnapshot(groupId = id, source = key.source, url = key.url, updatedAt = previous[id]?.updatedAt ?: 0L)
            },
        )
    }
}
// KMK <--
