package exh.recs.matching

import eu.kanade.domain.source.service.SourcePreferences
import exh.recs.loved.RatedGroupMergePlanner
import exh.recs.loved.RatedMangaKey
import exh.util.GroupJournalEntry
import exh.util.GroupUndoJournal
import exh.util.GroupUndoRecorder
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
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

/**
 * KMK v0.9.0: how Track it on other sources splits a selection before saving. [kept] joins this manga's group; [otherGroup]
 * already belongs to a different group and stays there; [notSame] has a saved "Not the same manga" decision and is skipped.
 * [alreadyInGroup] are kept sources that were in the group before.
 */
data class AutomaticTrackPlan(
    val kept: List<Manga>,
    val otherGroup: List<Manga>,
    val notSame: List<Manga>,
    val alreadyInGroup: List<Manga>,
    val originInGroup: Boolean,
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

    // KMK v0.9.0 -->
    /**
     * Splits [targets] so tracking can always move forward: sources in another group stay there, sources marked "Not the same
     * manga" are skipped. Returns null when this manga itself cannot join the destination group (a saved "Not the same manga"
     * between a new member and the group), so the caller shows that decision instead.
     */
    suspend fun planAutomatic(origin: Manga, targets: List<Manga>): AutomaticTrackPlan? =
        GroupTrackingMembershipCoordinator.withMembershipLock {
            val originGroup = links.awaitBySourceUrl(origin.source, origin.url)?.groupId
            val groupOf = targets.associate { it.recordKey() to links.awaitBySourceUrl(it.source, it.url)?.groupId }
            val destination = originGroup ?: targets.firstNotNullOfOrNull { groupOf[it.recordKey()] }
            val otherGroup = targets.filter { groupOf[it.recordKey()].let { group -> group != null && group != destination } }
            val candidates = targets - otherGroup.toSet()
            val memberKeys = destination?.let { links.awaitByGroupId(it) }.orEmpty().map { it.recordKey() }.toSet()
            val candidateKeys = candidates.map { it.recordKey() }.toSet()
            val rejected = identity.rejectedPairs(memberKeys + candidateKeys + origin.recordKey())
            if (originGroup == null && rejected.any { pair ->
                    (pair.left == origin.recordKey() && pair.right in memberKeys) ||
                        (pair.right == origin.recordKey() && pair.left in memberKeys)
                }
            ) {
                return@withMembershipLock null
            }
            val notSame = candidates.filter { candidate ->
                val key = candidate.recordKey()
                rejected.any { pair ->
                    val other = when (key) {
                        pair.left -> pair.right
                        pair.right -> pair.left
                        else -> return@any false
                    }
                    // A source already in the group only conflicts with this manga or another selected source.
                    key !in memberKeys || other == origin.recordKey() || other in candidateKeys
                }
            }
            val kept = candidates - notSame.toSet()
            AutomaticTrackPlan(
                kept = kept,
                otherGroup = otherGroup,
                notSame = notSame,
                alreadyInGroup = kept.filter { destination != null && groupOf[it.recordKey()] == destination },
                originInGroup = originGroup != null,
            )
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

    /** Only the neutral Group button grants admission for these concrete records and their covered peers. */
    suspend fun applyConfirmedGrouping(
        origin: Manga,
        targets: List<Manga>,
        preferences: SourcePreferences,
        repo: TasteRepository,
        inTransaction: suspend (suspend () -> Boolean) -> Boolean,
        recordConfirmations: (List<CrossSourceIdentityDecision>, String) -> Unit,
        onSaved: (String, Set<CrossSourceRecordKey>) -> Unit,
    ): MatchGroupWrite = GroupTrackingMembershipCoordinator.withMembershipLock {
        val selected = (listOf(origin) + targets).distinctBy { it.recordKey() }
        if (selected.size < 2 || selected.any { it.source <= 0 || it.url.isBlank() }) {
            return@withMembershipLock MatchGroupWrite.STALE
        }
        val current = selected.associate { it.recordKey() to links.awaitBySourceUrl(it.source, it.url) }
        val groups = current.values.mapNotNull { it?.groupId }.distinct()
        val membersByGroup = groups.associateWith { links.awaitByGroupId(it) }
        val members = membersByGroup.values.flatten()
        if (current.values.any { it != null && it !in members }) return@withMembershipLock MatchGroupWrite.STALE
        val selectedKeys = selected.map { it.recordKey() }
        val affected = (members.map { it.recordKey() } + selectedKeys).toSet()
        if (affected.any { it.source <= 0 || it.url.isBlank() }) return@withMembershipLock MatchGroupWrite.REVIEW_REQUIRED
        if (identity.hasRejectedPair(affected)) return@withMembershipLock MatchGroupWrite.REJECTED
        if (groups.size > 1 && preferences.sameNameGroupsKeptApart().get().any { savedSet ->
                savedSet.split(',').count { it in groups } > 1
            }
        ) {
            return@withMembershipLock MatchGroupWrite.KEPT_APART
        }
        if (membersByGroup.values.any { !identity.selectionCovers(it, selectedKeys) }) {
            return@withMembershipLock MatchGroupWrite.REVIEW_REQUIRED
        }

        val now = System.currentTimeMillis()
        val plan = checkNotNull(
            RatedGroupMergePlanner.plan(
                selected.map { manga ->
                    RatedGroupMergePlanner.SelectedEntry(
                        RatedMangaKey(manga.source, manga.url),
                        manga.title,
                        current[manga.recordKey()]?.groupId,
                    )
                },
                membersByGroup,
                now,
                preferredGroupId = current[origin.recordKey()]?.groupId,
            ) { UUID.randomUUID().toString() },
        )
        // The planner also emits rows for already-selected destination members. Keep those rows byte-for-byte.
        val previous = members.associateBy { it.recordKey() }
        val writes = plan.writes.filter { current[it.recordKey()]?.groupId != plan.targetGroupId }
            .map { it.copy(updatedAt = maxOf(it.updatedAt, previous[it.recordKey()]?.updatedAt ?: now)) }
        val pairs = selectedKeys.drop(1).map { CrossSourceIdentityDecisionPolicy.canonicalPair(origin.recordKey(), it) }

        // A committed fold must always publish its undo metadata even if the screen closes mid-write.
        coroutineContext.ensureActive()
        withContext(NonCancellable) {
            var savedEntry: GroupJournalEntry? = null
            val confirmed = identity.confirmAndFoldGroupsLocked(pairs, inTransaction, recordUndo = writes.isEmpty()) {
                val fold = GroupUndoRecorder.prepareFold(
                    preferences,
                    plan.copy(writes = writes),
                    membersByGroup,
                    now,
                    repo::getCrossSourceGroupPrimary,
                )
                if (writes.isNotEmpty()) {
                    repo.restoreCrossSourceGroupState(writes, emptyList(), fold.primaryUpserts, fold.primaryDeletes)
                }
                savedEntry = fold.entry
            }
            when {
                confirmed.rejected.isNotEmpty() -> return@withContext MatchGroupWrite.REJECTED
                confirmed.result == CrossSourceIdentityMutationResult.CONFLICT ||
                    confirmed.result == CrossSourceIdentityMutationResult.FAILED -> return@withContext MatchGroupWrite.FAILED
            }
            savedEntry?.let {
                GroupUndoJournal.record(it)
                recordConfirmations(confirmed.written, it.id)
            }
            onSaved(plan.targetGroupId, affected)
            MatchGroupWrite.SAVED
        }
    }

    /**
     * KMK v0.9.0: like [apply], a group whose other versions have no confirmed path to the chosen one reports them through
     * [onReview]. Called again with the reader's [choice], the ticked versions are confirmed as the same manga as [origin] and the
     * rest stay in the group but are reported through [onLeftOut], so sharing skips them.
     */
    suspend fun joinSuggested(
        origin: Manga,
        groupId: String,
        shown: List<CrossSourceRecordKey>,
        choice: GroupConfirmationChoice? = null,
        onReview: (GroupConfirmationReview) -> Unit = {},
        onLeftOut: (Set<CrossSourceRecordKey>) -> Unit = {},
    ): MatchGroupWrite =
        GroupTrackingMembershipCoordinator.withMembershipLock {
            val current = links.awaitBySourceUrl(origin.source, origin.url)
            if (current?.groupId == groupId) return@withMembershipLock MatchGroupWrite.ALREADY_JOINED
            if (current != null) return@withMembershipLock MatchGroupWrite.STALE
            val members = links.awaitByGroupId(groupId)
            val keys = members.map { it.recordKey() }
            if (shown.isEmpty() || keys.toSet() != shown.toSet()) return@withMembershipLock MatchGroupWrite.STALE
            if (identity.hasRejectedPair(keys + origin.recordKey())) {
                return@withMembershipLock MatchGroupWrite.REJECTED
            }
            // Choosing a group authorizes one attachment. Its other members need a confirmed path to the anchor.
            val anchor = shown.first()
            val unconfirmed = identity.uncoveredMembers(members, listOf(anchor))
            if (choice == null) {
                if (unconfirmed.isNotEmpty()) {
                    onReview(GroupConfirmationReview(groupId, keys.toSet(), members.filter { it.recordKey() in unconfirmed }, emptyList()))
                    return@withMembershipLock MatchGroupWrite.REVIEW_REQUIRED
                }
            } else if (choice.expectedMembers != keys.toSet() || !choice.reviewed.containsAll(unconfirmed) ||
                choice.confirmed.any { it !in keys }
            ) {
                // The group or its decisions changed while the reader chose. Never confirm or leave out an unseen version.
                return@withMembershipLock MatchGroupWrite.STALE
            }
            val now = System.currentTimeMillis()
            val joined = CrossSourceMangaLink(origin.source, origin.url, groupId, origin.title, now, now)
            confirmAndSave(origin.recordKey(), listOf(anchor) + choice?.confirmed.orEmpty().filter { it in unconfirmed }, listOf(joined))
                ?.let { return@withMembershipLock it }
            val leftOut = if (unconfirmed.isEmpty()) {
                emptySet()
            } else {
                identity.uncoveredMembers(members + joined, listOf(origin.recordKey()))
            }
            onLeftOut(leftOut)
            MatchGroupWrite.SAVED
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
