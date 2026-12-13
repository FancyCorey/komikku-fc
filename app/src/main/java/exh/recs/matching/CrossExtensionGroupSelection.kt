package exh.recs.matching

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.links.preservesKeptApart
import exh.recs.loved.RatedGroupMergePlanner
import exh.recs.loved.RatedMangaKey
import exh.util.GroupJournalEntry
import exh.util.GroupUndoJournal
import exh.util.GroupUndoRecorder
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.taste.interactor.GetCrossSourceMangaLinks
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import tachiyomi.domain.taste.repository.TasteRepository
import java.util.UUID
import kotlin.coroutines.coroutineContext

internal enum class MatchGroupWrite { SAVED, ALREADY_JOINED, MERGE_REQUIRED, REVIEW_REQUIRED, KEPT_APART, STALE, REJECTED, FAILED }

internal suspend fun GetManga.isCurrentRecord(expected: Manga): Boolean {
    val row = await(expected.url, expected.source) ?: return false
    return row.id > 0L && row.id == expected.id && row.recordKey() == expected.recordKey()
}

internal fun Manga.recordKey() = CrossSourceRecordKey(source, url)
internal fun CrossSourceMangaLink.recordKey() = CrossSourceRecordKey(source, url)

// KMK v0.9.0 -->
/**
 * Saved versions that block sharing. [unconfirmed] have no confirmed connection to the selection yet; [notSame] are in a saved
 * "Not the same manga" decision and can only stay out. [expectedMembers] is the group as shown, so a later change is detected.
 */
data class GroupConfirmationReview(
    val groupId: String,
    val expectedMembers: Set<CrossSourceRecordKey>,
    val unconfirmed: List<CrossSourceMangaLink>,
    val notSame: List<CrossSourceMangaLink>,
) {
    val reviewed: Set<CrossSourceRecordKey> get() = (unconfirmed + notSame).mapTo(mutableSetOf()) { it.recordKey() }
}

/** The membership the reader acted on, including rows without a local manga. */
internal data class SelectionMembership(
    val selected: Map<CrossSourceRecordKey, CrossSourceMangaLink?>,
    val groups: Map<String, Set<CrossSourceMangaLink>>,
)

/** The reader's answer to a [GroupConfirmationReview]: [confirmed] are the same manga, every other reviewed version stays out. */
data class GroupConfirmationChoice(
    val expectedMembers: Set<CrossSourceRecordKey>,
    val reviewed: Set<CrossSourceRecordKey>,
    val confirmed: Set<CrossSourceRecordKey>,
)
// KMK <--

/** Only local membership and identity reads/writes belong under the non-reentrant membership lock. */
internal class CrossExtensionGroupSelection(
    private val links: GetCrossSourceMangaLinks,
    private val identity: CrossSourceIdentityDecisionController,
    private val save: suspend (List<CrossSourceMangaLink>) -> Unit,
    // KMK v0.9.0: a "same manga" decision and the membership it allows commit together, so a failed save leaves neither
    private val transaction: suspend (suspend () -> Boolean) -> Boolean = { it() },
    private val isCurrentSelection: suspend () -> Boolean = { true },
) {
    /**
     * KMK v0.9.0: a saved group with versions that are not confirmed as the same manga stops here and reports them through
     * [onReview]. Called again with the reader's [choice], the confirmed versions get a "same manga" decision, and the rest stay in
     * the group but are reported through [onLeftOut] so sharing skips them. A new member is never put next to a version it was
     * marked "Not the same manga" as.
     */
    suspend fun apply(
        origin: Manga,
        selected: List<Manga>,
        targets: List<Manga>,
        onSaved: (String, Set<CrossSourceRecordKey>) -> Unit = { _, _ -> },
        choice: GroupConfirmationChoice? = null,
        onReview: (GroupConfirmationReview) -> Unit = {},
        onLeftOut: (Set<CrossSourceRecordKey>) -> Unit = {},
    ): MatchGroupWrite =
        GroupTrackingMembershipCoordinator.withMembershipLock {
            val state = when (val inspected = inspectLocked(origin, selected, targets)) {
                is Inspection.Blocked -> return@withMembershipLock inspected.write
                is Inspection.Ready -> inspected
            }
            val existingId = state.existingId
            if (choice != null && (existingId == null || state.memberKeys != choice.expectedMembers)) {
                return@withMembershipLock MatchGroupWrite.STALE
            }
            var unconfirmed = state.unconfirmed
            if (choice == null) {
                state.review?.let {
                    onReview(it)
                    return@withMembershipLock MatchGroupWrite.REVIEW_REQUIRED
                }
            } else {
                // Decisions can change while the reader chooses. Never leave out or confirm a version they were not shown.
                if (!choice.reviewed.containsAll(unconfirmed + state.notSame) ||
                    choice.confirmed.any { it in state.notSame || it !in state.memberKeys }
                ) {
                    return@withMembershipLock MatchGroupWrite.STALE
                }
            }
            val toConfirm = choice?.confirmed.orEmpty().filter { it in unconfirmed }

            val id = existingId ?: UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val additions = state.participants.filter { state.current[it.recordKey()] == null }
                .map { CrossSourceMangaLink(it.source, it.url, id, it.title, now, now) }
            confirmAndSave(origin.recordKey(), toConfirm + targets.map { it.recordKey() }, additions)
                ?.let { return@withMembershipLock it }
            if (toConfirm.isNotEmpty()) unconfirmed = identity.uncoveredMembers(state.eligible, state.participantKeys)
            onLeftOut(unconfirmed + state.notSame)
            onSaved(id, state.memberKeys + state.participantKeys)
            MatchGroupWrite.SAVED
        }

    private sealed interface Inspection {
        data class Blocked(val write: MatchGroupWrite) : Inspection
        data class Ready(
            val current: Map<CrossSourceRecordKey, CrossSourceMangaLink?>,
            val participants: List<Manga>,
            val participantKeys: Set<CrossSourceRecordKey>,
            val existingId: String?,
            val memberKeys: Set<CrossSourceRecordKey>,
            val eligible: List<CrossSourceMangaLink>,
            val notSame: Set<CrossSourceRecordKey>,
            val unconfirmed: Set<CrossSourceRecordKey>,
            val review: GroupConfirmationReview?,
        ) : Inspection
    }

    private suspend fun inspectLocked(origin: Manga, selected: List<Manga>, targets: List<Manga>): Inspection {
        val current = (selected + origin).associate { it.recordKey() to links.awaitBySourceUrl(it.source, it.url) }
        if (current.values.mapNotNull { it?.groupId }.distinct().size > 1) return Inspection.Blocked(MatchGroupWrite.MERGE_REQUIRED)
        if (targets.isEmpty()) return Inspection.Blocked(MatchGroupWrite.SAVED)
        val participants = (listOf(origin) + targets).distinctBy { it.recordKey() }
        val participantKeys = participants.mapTo(mutableSetOf()) { it.recordKey() }
        // Already-rated candidates remain excluded from both the writes and the destination choice.
        val existingId = participants.firstNotNullOfOrNull { current[it.recordKey()]?.groupId }
        val members = existingId?.let { links.awaitByGroupId(it) }.orEmpty()
        val memberKeys = members.mapTo(mutableSetOf()) { it.recordKey() }
        val newKeys = participants.filter { current[it.recordKey()] == null }.mapTo(mutableSetOf()) { it.recordKey() }
        val rejected = identity.rejectedPairs(memberKeys + participantKeys)
        if (rejected.any { pair ->
                pair.left in newKeys || pair.right in newKeys || (pair.left in participantKeys && pair.right in participantKeys)
            }
        ) {
            return Inspection.Blocked(MatchGroupWrite.REJECTED)
        }
        // A decision that predates this action only keeps that saved version out of sharing.
        val notSame = rejected.flatMap { listOf(it.left, it.right) }.filterNot { it in participantKeys }.toSet()
        val eligible = members.filterNot { it.recordKey() in notSame }
        val unconfirmed = identity.uncoveredMembers(eligible, participantKeys)
        val review = if (existingId != null && (unconfirmed.isNotEmpty() || notSame.isNotEmpty())) {
            GroupConfirmationReview(
                groupId = existingId,
                expectedMembers = memberKeys,
                unconfirmed = members.filter { it.recordKey() in unconfirmed },
                notSame = members.filter { it.recordKey() in notSame },
            )
        } else {
            null
        }
        return Inspection.Ready(current, participants, participantKeys, existingId, memberKeys, eligible, notSame, unconfirmed, review)
    }
    // KMK <--

    suspend fun snapshot(selected: List<Manga>): SelectionMembership =
        GroupTrackingMembershipCoordinator.withMembershipLock { readMembership(selected.map { it.recordKey() }) }

    private suspend fun readMembership(keys: List<CrossSourceRecordKey>): SelectionMembership {
        val current = keys.associateWith { links.awaitBySourceUrl(it.source, it.url) }
        val ids = current.values.mapNotNull { it?.groupId }.distinct()
        return SelectionMembership(current, ids.associateWith { links.awaitByGroupId(it).toSet() })
    }

    /** Explicitly selecting a version confirms its saved group. Discovery alone never calls this writer. */
    suspend fun applyConfirmedGrouping(
        origin: Manga,
        targets: List<Manga>,
        preferences: SourcePreferences,
        repo: TasteRepository,
        inTransaction: suspend (suspend () -> Boolean) -> Boolean,
        recordConfirmations: (List<CrossSourceIdentityDecision>, String) -> Unit,
        onSaved: (String, Set<CrossSourceRecordKey>) -> Unit,
    ): MatchGroupWrite = applySelection(origin, targets, preferences, repo, inTransaction, recordConfirmations, onSaved)

    suspend fun applySelection(
        origin: Manga,
        targets: List<Manga>,
        preferences: SourcePreferences,
        repo: TasteRepository,
        inTransaction: suspend (suspend () -> Boolean) -> Boolean,
        recordConfirmations: (List<CrossSourceIdentityDecision>, String) -> Unit,
        onSaved: (String, Set<CrossSourceRecordKey>) -> Unit,
        expected: SelectionMembership? = null,
    ): MatchGroupWrite = GroupTrackingMembershipCoordinator.withMembershipLock {
        val titles = (listOf(origin) + targets).associate { it.recordKey() to it.title }
        foldLocked(origin.recordKey(), titles, expected, null, preferences, repo, inTransaction, recordConfirmations) { destination, members, _ ->
            onSaved(destination, members)
        }
    }

    /** Add here authorizes exactly the two groups shown. Never infer membership from a title match. */
    suspend fun joinSuggested(
        origin: Manga,
        groupId: String,
        shown: List<CrossSourceRecordKey>,
        originGroup: String?,
        originMembers: Set<CrossSourceRecordKey>,
        preferences: SourcePreferences,
        repo: TasteRepository,
        recordConfirmations: (List<CrossSourceIdentityDecision>, String) -> Unit,
        onSaved: (String, Set<CrossSourceRecordKey>, CrossSourceMangaLink) -> Unit,
    ): MatchGroupWrite = GroupTrackingMembershipCoordinator.withMembershipLock {
        val key = origin.recordKey()
        val anchor = shown.firstOrNull() ?: return@withMembershipLock MatchGroupWrite.STALE
        val expected = readMembership(listOf(key, anchor))
        val destination = expected.groups[groupId].orEmpty()
        if (expected.selected[key]?.groupId != originGroup || groupId == originGroup ||
            expected.selected[anchor]?.groupId != groupId || destination.map { it.recordKey() }.toSet() != shown.toSet() ||
            originGroup?.let { expected.groups[it] }.orEmpty().map { it.recordKey() }.toSet() != originMembers
        ) {
            return@withMembershipLock MatchGroupWrite.STALE
        }
        val titles = mapOf(key to origin.title, anchor to destination.first { it.recordKey() == anchor }.title)
        foldLocked(key, titles, expected, groupId, preferences, repo, transaction, recordConfirmations, onSaved)
    }

    private suspend fun foldLocked(
        origin: CrossSourceRecordKey,
        titles: Map<CrossSourceRecordKey, String>,
        expected: SelectionMembership?,
        preferred: String?,
        preferences: SourcePreferences,
        repo: TasteRepository,
        inTransaction: suspend (suspend () -> Boolean) -> Boolean,
        recordConfirmations: (List<CrossSourceIdentityDecision>, String) -> Unit,
        onSaved: (String, Set<CrossSourceRecordKey>, CrossSourceMangaLink) -> Unit,
    ): MatchGroupWrite {
        val selectedKeys = titles.keys.toList()
        if (selectedKeys.size < 2 || selectedKeys.any { it.source <= 0 || it.url.isBlank() }) return MatchGroupWrite.STALE
        val snapshot = readMembership(selectedKeys)
        if (expected != null && snapshot != expected) return MatchGroupWrite.STALE
        val current = snapshot.selected
        val membersByGroup = snapshot.groups.mapValues { it.value.toList() }
        val groups = membersByGroup.keys
        val members = membersByGroup.values.flatten()
        val previous = members.associateBy { it.recordKey() }
        if (previous.size != members.size || current.any { (key, row) -> previous[key] != row }) return MatchGroupWrite.STALE
        val affected = previous.keys + selectedKeys
        if (affected.any { it.source <= 0 || it.url.isBlank() }) return MatchGroupWrite.REVIEW_REQUIRED
        if (identity.hasRejectedPair(affected)) return MatchGroupWrite.REJECTED

        // Keep the ID referenced by a separation from a third group. Undo then restores the other
        // IDs without rewriting preferences or erasing a later Keep apart choice.
        if (!preferences.groupSafeguardsReadable()) return MatchGroupWrite.FAILED
        val apart = preferences.sameNameGroupsKeptApart().get()
        val separation = apart.map { it.split(',').toSet() }
        val destination = if (groups.size > 1) {
            (listOfNotNull(preferred, current[origin]?.groupId) + groups).firstOrNull {
                preservesKeptApart(groups, it, separation)
            } ?: return MatchGroupWrite.KEPT_APART
        } else {
            groups.singleOrNull()
        }
        val alreadyGrouped = identity.uncoveredMembers(members, selectedKeys)

        val now = System.currentTimeMillis()
        val plan = checkNotNull(
            RatedGroupMergePlanner.plan(
                titles.map { (key, title) ->
                    RatedGroupMergePlanner.SelectedEntry(RatedMangaKey(key.source, key.url), title, current[key]?.groupId)
                },
                membersByGroup,
                now,
                preferredGroupId = destination,
            ) { UUID.randomUUID().toString() },
        )
        // The planner also emits rows for already-selected destination members. Keep those rows byte-for-byte.
        val writes = plan.writes.filter { previous[it.recordKey()]?.groupId != plan.targetGroupId }
            .map { it.copy(updatedAt = maxOf(it.updatedAt, previous[it.recordKey()]?.updatedAt ?: now)) }
        val savedOrigin = writes.firstOrNull { it.recordKey() == origin } ?: previous.getValue(origin)
        val pairs = (selectedKeys + alreadyGrouped).distinct().filterNot { it == origin }
            .map { CrossSourceIdentityDecisionPolicy.canonicalPair(origin, it) }

        // Group undo needs one ownership record for each new confirmation.
        if (writes.isNotEmpty() && pairs.size > GroupJoinConfirmations.MAX_RECORDS) return MatchGroupWrite.FAILED

        // A committed fold must always publish its undo metadata even if the screen closes mid-write.
        coroutineContext.ensureActive()
        return withContext(NonCancellable) {
            var savedEntry: GroupJournalEntry? = null
            var blocked: MatchGroupWrite? = null
            val guarded: suspend (suspend () -> Boolean) -> Boolean = { write ->
                inTransaction {
                    blocked = when {
                        readMembership(selectedKeys) != snapshot -> MatchGroupWrite.STALE
                        preferences.sameNameGroupsKeptApart().get() != apart -> MatchGroupWrite.STALE
                        identity.hasRejectedPair(affected) -> MatchGroupWrite.REJECTED
                        // Membership reads can suspend. Check the caller's selection last, before either write.
                        !isCurrentSelection() -> MatchGroupWrite.STALE
                        else -> null
                    }
                    blocked == null && write()
                }
            }
            val confirmed = identity.confirmAndFoldGroupsLocked(pairs, guarded, recordUndo = writes.isEmpty()) {
                val fold = GroupUndoRecorder.prepareFold(
                    preferences,
                    plan.copy(writes = writes),
                    membersByGroup,
                    now,
                    repo::getCrossSourceGroupPrimary,
                    watchDestination = groups.size > 1,
                )
                if (writes.isNotEmpty()) {
                    repo.restoreCrossSourceGroupState(writes, emptyList(), fold.primaryUpserts, fold.primaryDeletes)
                }
                savedEntry = fold.entry
            }
            blocked?.let { return@withContext it }
            when {
                confirmed.rejected.isNotEmpty() -> return@withContext MatchGroupWrite.REJECTED
                confirmed.result == CrossSourceIdentityMutationResult.CONFLICT ||
                    confirmed.result == CrossSourceIdentityMutationResult.FAILED -> return@withContext MatchGroupWrite.FAILED
            }
            savedEntry?.let {
                GroupUndoJournal.record(it.copy(foldConfirmations = confirmed.written))
                recordConfirmations(confirmed.written, it.id)
            }
            onSaved(plan.targetGroupId, affected, savedOrigin)
            MatchGroupWrite.SAVED
        }
    }

    /** Confirms [targets] as the same manga as [origin] and saves [additions] in one transaction; null when both were written. */
    private suspend fun confirmAndSave(
        origin: CrossSourceRecordKey,
        targets: List<CrossSourceRecordKey>,
        additions: List<CrossSourceMangaLink>,
    ): MatchGroupWrite? {
        val pairs = targets.map { CrossSourceIdentityDecisionPolicy.canonicalPair(origin, it) }
        val confirmation = identity.confirmAndFoldGroupsLocked(pairs, transaction, recordUndo = true) {
            if (additions.isNotEmpty()) save(additions)
        }
        return when {
            confirmation.rejected.isNotEmpty() -> MatchGroupWrite.REJECTED
            confirmation.result == CrossSourceIdentityMutationResult.CONFLICT ||
                confirmation.result == CrossSourceIdentityMutationResult.FAILED -> MatchGroupWrite.FAILED
            else -> null
        }
    }
}
