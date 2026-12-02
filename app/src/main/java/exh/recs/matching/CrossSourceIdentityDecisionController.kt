package exh.recs.matching

import exh.util.CrossSourceIdentityUndoJournal
import exh.util.CrossSourceIdentityUndoRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.interactor.ReplaceCrossSourceIdentityDecisions
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionValue
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceIdentityReplacement
import tachiyomi.domain.taste.model.CrossSourceMangaLink
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.coroutines.coroutineContext

enum class CrossSourceIdentityMutation { CONFIRM, REJECT, CLEAR }

enum class CrossSourceIdentityMutationResult { APPLIED, UNCHANGED, CONFLICT, FAILED }

/**
 * KMK v0.8.25: result of [CrossSourceIdentityDecisionController.confirmUnlessRejected]. [written] are the decisions this call saved
 * (pairs that were already confirmed are not rewritten); [rejected] are the pairs left alone because the user said they are not the
 * same manga.
 */
data class CrossSourceIdentityConfirmOutcome(
    val result: CrossSourceIdentityMutationResult,
    val written: List<CrossSourceIdentityDecision> = emptyList(),
    val rejected: List<CrossSourceIdentityPair> = emptyList(),
)

class CrossSourceIdentityDecisionController(
    private val getDecisions: GetCrossSourceIdentityDecisions = Injekt.get(),
    private val replaceDecisions: ReplaceCrossSourceIdentityDecisions = Injekt.get(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun mutate(
        pair: CrossSourceIdentityPair,
        mutation: CrossSourceIdentityMutation,
    ): CrossSourceIdentityMutationResult {
        return mutateAll(listOf(pair), mutation)
    }

    suspend fun mutateAll(
        pairs: List<CrossSourceIdentityPair>,
        mutation: CrossSourceIdentityMutation,
    ): CrossSourceIdentityMutationResult = GroupTrackingMembershipCoordinator.withMembershipLock {
        mutateAllLocked(pairs, mutation)
    }

    private suspend fun mutateAllLocked(
        pairs: List<CrossSourceIdentityPair>,
        mutation: CrossSourceIdentityMutation,
    ): CrossSourceIdentityMutationResult {
        return try {
            val canonicalPairs = pairs.map { CrossSourceIdentityDecisionPolicy.canonicalPair(it.left, it.right) }.distinct()
            val replacements = canonicalPairs.mapNotNull { pair ->
                val previous = getDecisions.await(pair)
                replacementFor(pair, previous, mutation)?.let { CrossSourceIdentityReplacement(previous, it) }
            }
            if (replacements.isEmpty()) return CrossSourceIdentityMutationResult.UNCHANGED
            val entry = CrossSourceIdentityUndoRecorder.build(replacements, mutation)
            if (!replaceDecisions.await(replacements)) return CrossSourceIdentityMutationResult.CONFLICT
            CrossSourceIdentityUndoJournal.record(entry)
            CrossSourceIdentityMutationResult.APPLIED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrossSourceIdentityMutationResult.FAILED
        }
    }

    /**
     * KMK v0.8.25: confirms what grouping implies without overruling the user. A pair the user marked "Not the same manga" is
     * never turned into a confirmation here; any rejected pair leaves the complete batch unchanged so the caller can ask.
     */
    suspend fun confirmUnlessRejected(pairs: List<CrossSourceIdentityPair>): CrossSourceIdentityConfirmOutcome =
        confirmUnlessRejected(pairs) { replacements -> replacements.isEmpty() || replaceDecisions.await(replacements) }

    /** Caller holds the membership lock. Publish identity Undo only after the group transaction commits. */
    internal suspend fun confirmAndFoldGroupsLocked(
        pair: CrossSourceIdentityPair,
        transaction: suspend (suspend () -> Boolean) -> Boolean,
        writeGroup: suspend () -> Unit,
    ): CrossSourceIdentityConfirmOutcome = confirmAndFoldGroupsLocked(listOf(pair), transaction, true, writeGroup)

    internal suspend fun confirmAndFoldGroupsLocked(
        pairs: List<CrossSourceIdentityPair>,
        transaction: suspend (suspend () -> Boolean) -> Boolean,
        recordUndo: Boolean,
        writeGroup: suspend () -> Unit,
    ): CrossSourceIdentityConfirmOutcome = confirmUnlessRejected(pairs, recordUndo) { replacements ->
        transaction {
            if (replacements.isNotEmpty() && !replaceDecisions.await(replacements)) {
                false
            } else {
                writeGroup()
                true
            }
        }
    }

    private suspend fun confirmUnlessRejected(
        pairs: List<CrossSourceIdentityPair>,
        recordUndo: Boolean = true,
        commit: suspend (List<CrossSourceIdentityReplacement>) -> Boolean,
    ): CrossSourceIdentityConfirmOutcome {
        return try {
            val canonicalPairs = pairs.map { CrossSourceIdentityDecisionPolicy.canonicalPair(it.left, it.right) }.distinct()
            val rejected = mutableListOf<CrossSourceIdentityPair>()
            val replacements = canonicalPairs.mapNotNull { pair ->
                val previous = getDecisions.await(pair)
                if (CrossSourceIdentityDecisionPolicy.isCurrentRejection(previous)) {
                    rejected += pair
                    null
                } else {
                    replacementFor(pair, previous, CrossSourceIdentityMutation.CONFIRM)
                        ?.let { CrossSourceIdentityReplacement(previous, it) }
                }
            }
            // Do not create indirect confirmation paths around a rejected pair in this batch.
            if (rejected.isNotEmpty()) {
                return CrossSourceIdentityConfirmOutcome(CrossSourceIdentityMutationResult.UNCHANGED, rejected = rejected)
            }
            if (!commit(replacements)) {
                return CrossSourceIdentityConfirmOutcome(CrossSourceIdentityMutationResult.CONFLICT, rejected = rejected)
            }
            if (replacements.isEmpty()) {
                return CrossSourceIdentityConfirmOutcome(CrossSourceIdentityMutationResult.UNCHANGED, rejected = rejected)
            }
            if (recordUndo) {
                CrossSourceIdentityUndoJournal.record(
                    CrossSourceIdentityUndoRecorder.build(replacements, CrossSourceIdentityMutation.CONFIRM),
                )
            }
            CrossSourceIdentityConfirmOutcome(
                CrossSourceIdentityMutationResult.APPLIED,
                written = replacements.mapNotNull { it.replacement },
                rejected = rejected,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrossSourceIdentityConfirmOutcome(CrossSourceIdentityMutationResult.FAILED)
        }
    }

    /** Validate the entire destination without promoting existing legacy links to identity confirmations. */
    internal suspend fun hasRejectedPair(keys: Collection<CrossSourceRecordKey>): Boolean {
        val distinct = keys.distinct()
        return distinct.indices.any { i ->
            (0 until i).any { j ->
                val pair = CrossSourceIdentityDecisionPolicy.canonicalPair(distinct[i], distinct[j])
                CrossSourceIdentityDecisionPolicy.isCurrentRejection(getDecisions.await(pair))
            }
        }
    }

    // KMK v0.9.0 -->
    /** The saved "Not the same manga" pairs among [keys]. */
    internal suspend fun rejectedPairs(keys: Collection<CrossSourceRecordKey>): List<CrossSourceIdentityPair> {
        val distinct = keys.distinct()
        return distinct.indices.flatMap { i ->
            (0 until i).mapNotNull { j ->
                CrossSourceIdentityDecisionPolicy.canonicalPair(distinct[i], distinct[j])
                    .takeIf { CrossSourceIdentityDecisionPolicy.isCurrentRejection(getDecisions.await(it)) }
            }
        }
    }

    /** Members not reachable from any selected record through existing confirmations. */
    internal suspend fun uncoveredMembers(
        members: List<CrossSourceMangaLink>,
        selected: Collection<CrossSourceRecordKey>,
    ): Set<CrossSourceRecordKey> {
        val remaining = members.mapTo(mutableSetOf()) { it.recordKey() }
        remaining.removeAll(selected.toSet())
        if (remaining.isEmpty()) return remaining
        val resolver = CrossSourceIdentityAuthorizationResolver(getDecisions)
        for (anchor in selected) {
            val connected = resolver.confirmedGroupMembers(anchor.source, anchor.url, members)
            remaining.removeAll(connected.map { it.recordKey() }.toSet())
            if (remaining.isEmpty()) break
        }
        return remaining
    }
    // KMK <--

    /** Each unseen legacy member must be reachable from a selected record through existing confirmations. */
    internal suspend fun selectionCovers(members: List<CrossSourceMangaLink>, selected: Collection<CrossSourceRecordKey>): Boolean =
        uncoveredMembers(members, selected).isEmpty()

    /** Clears only the exact decisions whose grouping ownership the caller checked. */
    suspend fun clearExpected(
        decisions: List<CrossSourceIdentityDecision>,
        onCleared: (List<CrossSourceIdentityDecision>) -> Unit = {},
    ): CrossSourceIdentityMutationResult {
        if (decisions.isEmpty()) return CrossSourceIdentityMutationResult.UNCHANGED
        return try {
            val replacements = decisions.map { previous ->
                CrossSourceIdentityReplacement(previous, CrossSourceIdentityDecisionPolicy.clearedDecision(previous, clock()))
            }
            if (!replaceForGroupUndo(replacements, onCleared)) return CrossSourceIdentityMutationResult.CONFLICT
            CrossSourceIdentityUndoJournal.record(CrossSourceIdentityUndoRecorder.build(replacements, CrossSourceIdentityMutation.CLEAR))
            CrossSourceIdentityMutationResult.APPLIED
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CrossSourceIdentityMutationResult.FAILED
        }
    }

    // KMK -->
    /** Re-confirm only exact tombstones written by the group removal. */
    internal suspend fun restoreGroupingClears(
        expected: List<CrossSourceIdentityDecision>,
        onRestored: (List<CrossSourceIdentityDecision>) -> Unit,
    ) {
        val replacements = expected.mapNotNull { cleared ->
            if (getDecisions.await(cleared.pair) != cleared) return@mapNotNull null
            replacementFor(cleared.pair, cleared, CrossSourceIdentityMutation.CONFIRM)
                ?.let { CrossSourceIdentityReplacement(cleared, it) }
        }
        if (replacements.isEmpty()) return
        check(replaceForGroupUndo(replacements, onRestored))
        CrossSourceIdentityUndoJournal.record(CrossSourceIdentityUndoRecorder.build(replacements, CrossSourceIdentityMutation.CONFIRM))
    }

    private suspend fun replaceForGroupUndo(
        replacements: List<CrossSourceIdentityReplacement>,
        onCommitted: (List<CrossSourceIdentityDecision>) -> Unit,
    ): Boolean {
        coroutineContext.ensureActive()
        return withContext(NonCancellable) {
            if (!replaceDecisions.await(replacements)) return@withContext false
            onCommitted(replacements.mapNotNull { it.replacement })
            true
        }
    }
    // KMK <--

    private fun replacementFor(
        pair: CrossSourceIdentityPair,
        previous: CrossSourceIdentityDecision?,
        mutation: CrossSourceIdentityMutation,
    ): CrossSourceIdentityDecision? = when (mutation) {
        CrossSourceIdentityMutation.CONFIRM -> {
            if (CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(previous)) {
                null
            } else {
                CrossSourceIdentityDecisionPolicy.userDecision(
                    pair,
                    CrossSourceIdentityDecisionValue.USER_CONFIRMED,
                    previous,
                    clock(),
                )
            }
        }
        CrossSourceIdentityMutation.REJECT -> {
            if (CrossSourceIdentityDecisionPolicy.isCurrentRejection(previous)) {
                null
            } else {
                CrossSourceIdentityDecisionPolicy.userDecision(
                    pair,
                    CrossSourceIdentityDecisionValue.USER_REJECTED,
                    previous,
                    clock(),
                )
            }
        }
        CrossSourceIdentityMutation.CLEAR -> {
            previous?.takeIf { it.deletedAt == null }?.let {
                CrossSourceIdentityDecisionPolicy.clearedDecision(it, clock())
            }
        }
    }
}
