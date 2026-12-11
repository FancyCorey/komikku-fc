package exh.recs.matching

import eu.kanade.tachiyomi.data.preference.DatabaseBackedPreferenceStore
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.taste.interactor.GetCrossSourceIdentityDecisions
import tachiyomi.domain.taste.model.CrossSourceIdentityDecision
import tachiyomi.domain.taste.model.CrossSourceIdentityDecisionPolicy
import tachiyomi.domain.taste.model.CrossSourceIdentityPair
import tachiyomi.domain.taste.model.CrossSourceRecordKey
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK v0.8.25 -->
/**
 * Which "same manga" confirmations were written by grouping, so removing or undoing that grouping can take them back.
 *
 * A confirmation saved by Add title, Create group, Move, Merge, Share rating and progress or Track other versions looks exactly like
 * one the user made in Review same-manga matches. Without this record a title removed from a group, or a join that was undone, kept
 * its confirmation, and with it the reader still offered that version to continue from and still shared ratings and progress with it.
 *
 * Only a confirmation that is still exactly the one grouping wrote is taken back (same decision, same time). A confirmation that
 * existed before the grouping, or a decision the user made later, is never touched. The record lives on this device only; if it is
 * lost, nothing is taken back, which is the safe direction.
 *
 * Taking a confirmation back stops future sharing between the two versions. What was already copied (a rating, a chapter, a tracker
 * entry) stays, because the user may have changed it since.
 */
class GroupJoinConfirmations(
    private val preferenceStore: PreferenceStore = Injekt.get(),
    private val getDecisions: GetCrossSourceIdentityDecisions = Injekt.get(),
    private val controller: CrossSourceIdentityDecisionController = CrossSourceIdentityDecisionController(),
) {
    @Serializable
    private data class Record(
        val leftSource: Long,
        val leftUrl: String,
        val rightSource: Long,
        val rightUrl: String,
        val updatedAt: Long,
        val actionId: String? = null,
    ) {
        val pair get() = CrossSourceIdentityPair(CrossSourceRecordKey(leftSource, leftUrl), CrossSourceRecordKey(rightSource, rightUrl))
    }

    private val pref = preferenceStore.getString(PREFERENCE_KEY, "").also { current ->
        // The database store imports both names in the same transaction before removing either copy.
        if (preferenceStore is DatabaseBackedPreferenceStore) return@also
        synchronized(lock) {
            val legacy = preferenceStore.getString(LEGACY_PREFERENCE_KEY, "")
            if (legacy.isSet() && (current.isSet() || current.commit(legacy.get()))) legacy.delete()
        }
    }
    private val serializer = ListSerializer(Record.serializer())

    private fun records(): List<Record>? {
        if (preferenceStore is DatabaseBackedPreferenceStore && !preferenceStore.isReadable(PREFERENCE_KEY)) return null
        val raw = pref.get().takeIf { it.isNotBlank() } ?: return emptyList()
        return runCatching { Json.decodeFromString(serializer, raw) }.getOrNull()
    }

    private fun save(records: List<Record>) = pref.set(Json.encodeToString(serializer, records.takeLast(MAX_RECORDS)))

    /** Remembers the confirmations a group action just wrote. */
    fun recordWritten(decisions: List<CrossSourceIdentityDecision>, actionId: String?) {
        if (decisions.isEmpty()) return
        synchronized(lock) {
            val written = decisions.filter(CrossSourceIdentityDecisionPolicy::isAuthoritativeConfirmation).map {
                Record(it.pair.left.source, it.pair.left.url, it.pair.right.source, it.pair.right.url, it.updatedAt, actionId)
            }
            val current = records() ?: return
            val existingByPair = current.associateBy { it.pair }
            val applicable = written.filter { record -> (existingByPair[record.pair]?.updatedAt ?: Long.MIN_VALUE) <= record.updatedAt }
            val pairs = applicable.mapTo(mutableSetOf()) { it.pair }
            save(current.filterNot { it.pair in pairs } + applicable)
        }
    }

    /** Pairs among [keys] the user marked as not the same manga, checked before titles are linked together. */
    suspend fun rejectedAmong(joining: Collection<CrossSourceRecordKey>, existing: Collection<CrossSourceRecordKey>): List<CrossSourceIdentityPair> {
        val pairs = joining.flatMap { joiner -> (existing + joining).filter { it != joiner }.map { CrossSourceIdentityDecisionPolicy.canonicalPair(joiner, it) } }
            .distinct()
        return pairs.filter { CrossSourceIdentityDecisionPolicy.isCurrentRejection(getDecisions.await(it)) }
    }

    /** The user said these are the same manga after all. This is the user's own decision, so it is not recorded as grouping's. */
    suspend fun confirmAsUser(pairs: List<CrossSourceIdentityPair>): Boolean =
        controller.mutateAll(pairs, CrossSourceIdentityMutation.CONFIRM).let {
            it == CrossSourceIdentityMutationResult.APPLIED || it == CrossSourceIdentityMutationResult.UNCHANGED
        }

    /** Undo of a join: takes back what that action confirmed. */
    suspend fun reverseForAction(actionId: String, requireComplete: Boolean = false): List<CrossSourceIdentityPair> =
        reverse(requireComplete = requireComplete, actionId = actionId) { it.actionId == actionId }

    /**
     * A title left a group (Remove, Move, Ungroup all): takes back the confirmations grouping made between it and its former group.
     * [actionId] lets an Undo of that removal put them back.
     */
    suspend fun reverseBetween(
        member: CrossSourceRecordKey,
        formerPeers: Collection<CrossSourceRecordKey>,
        actionId: String?,
    ): List<CrossSourceIdentityPair> {
        val peers = formerPeers.toSet() - member
        return reverse(onCleared = { cleared ->
            if (actionId != null) synchronized(lock) { clearedByAction.getOrPut(actionId) { mutableListOf() } += cleared }
        }) { record ->
            val pair = record.pair
            (pair.left == member && pair.right in peers) || (pair.right == member && pair.left in peers)
        }
    }

    /** Undo of a removal: confirms again what that removal took back, unless the user decided something since. */
    suspend fun restoreClearedBy(actionId: String) {
        val cleared = synchronized(lock) { clearedByAction[actionId]?.toList() }.orEmpty()
        if (cleared.isEmpty()) return
        controller.restoreGroupingClears(cleared) { written ->
            synchronized(lock) {
                if (actionId in clearedByAction) restoredByAction.getOrPut(actionId) { mutableListOf() } += written
            }
        }
        val restored = synchronized(lock) { restoredByAction[actionId]?.toList() }.orEmpty()
        recordWritten(restored.filter { getDecisions.await(it.pair) == it }, actionId)
        forgetClears(actionId)
    }

    private suspend fun reverse(
        requireComplete: Boolean = false,
        actionId: String? = null,
        onCleared: (List<CrossSourceIdentityDecision>) -> Unit = {},
        matches: (Record) -> Boolean,
    ): List<CrossSourceIdentityPair> {
        val owned = actionId?.let { id ->
            exh.util.GroupUndoJournal.snapshot().firstOrNull { it.id == id }?.foldConfirmations
        }.orEmpty().map { decision ->
            val pair = decision.pair
            Record(pair.left.source, pair.left.url, pair.right.source, pair.right.url, decision.updatedAt, actionId)
        }
        val stored = synchronized(lock) { records()?.filter(matches) }
        if (stored == null && owned.isEmpty()) {
            check(!requireComplete) { "Group ownership is unavailable" }
            return emptyList()
        }
        val candidates = (stored.orEmpty() + owned).distinct()
        if (candidates.isEmpty()) return emptyList()
        val stillOurs = candidates.mapNotNull { record ->
            getDecisions.await(record.pair)?.takeIf { current ->
                CrossSourceIdentityDecisionPolicy.isAuthoritativeConfirmation(current) && current.updatedAt == record.updatedAt
            }
        }
        val cleared = if (stillOurs.isEmpty()) {
            emptyList()
        } else {
            val result = try {
                controller.clearExpected(stillOurs, onCleared)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "KMK group: could not take back a grouping confirmation" }
                CrossSourceIdentityMutationResult.FAILED
            }
            if (requireComplete) check(result == CrossSourceIdentityMutationResult.APPLIED)
            if (result == CrossSourceIdentityMutationResult.APPLIED) stillOurs.map { it.pair } else emptyList()
        }
        // A record whose confirmation the user changed since is no longer grouping's; a failed clear keeps its record to retry later.
        val keep = stillOurs.filter { it.pair !in cleared }.map { it.pair }.toSet()
        val drop = candidates.map { it.pair }.toSet() - keep
        val obsolete = candidates.filter { it.pair in drop }.toSet()
        synchronized(lock) { records()?.let { current -> save(current.filterNot { it in obsolete }) } }
        return cleared
    }

    companion object {
        internal fun forgetClears(actionId: String) {
            synchronized(lock) {
                clearedByAction.remove(actionId)
                restoredByAction.remove(actionId)
            }
        }

        internal fun isValidLog(raw: String): Boolean = raw.isBlank() ||
            runCatching { Json.decodeFromString(ListSerializer(Record.serializer()), raw) }.isSuccess

        const val LEGACY_PREFERENCE_KEY = "kmk_group_join_confirmations"
        val PREFERENCE_KEY = Preference.appStateKey(LEGACY_PREFERENCE_KEY)

        fun isOwnershipPreference(key: String): Boolean = key == LEGACY_PREFERENCE_KEY || key == PREFERENCE_KEY
        const val MAX_RECORDS = 2_000
        private val lock = Any()

        // Undo lives only as long as the in-memory group undo journal, so what a removal cleared is kept the same way.
        private val clearedByAction = HashMap<String, MutableList<CrossSourceIdentityDecision>>()
        private val restoredByAction = HashMap<String, MutableList<CrossSourceIdentityDecision>>()
    }
}
// KMK <--
