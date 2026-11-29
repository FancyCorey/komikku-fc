package exh.recs.links

import exh.recs.links.SameNameGroupPlanner.GroupFacts
import exh.recs.links.SameNameGroupPlanner.SameNameSet
import exh.util.GroupUndoJournal
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

data class SameNameMergeRun(
    val id: String,
    val sets: List<SameNameSet>,
    val results: List<LinkGroupMutationResult>,
    val running: Boolean,
    val deferred: List<SameNameSet> = emptyList(),
) {
    val finishedCount: Int get() = results.size
    val activeName: String? get() = if (running) sets.getOrNull(finishedCount)?.name else null
}

/** One active confirmed batch per process. The latest run remains observable after its screen goes away. */
class SameNameMergeRunner(private val scope: CoroutineScope) {
    private val current = MutableStateFlow<SameNameMergeRun?>(null)
    val run: StateFlow<SameNameMergeRun?> = current.asStateFlow()

    internal fun start(
        sets: List<SameNameSet>,
        groups: List<LinkGroup>,
        writes: LinkGroupMembershipWrites,
        allowNameVariants: Boolean,
        deferred: List<SameNameSet>,
    ): Boolean {
        val previous = current.value
        if (sets.isEmpty() || previous?.running == true || !scope.isActive) return false
        val requests = sets.map { set ->
            set.copy(
                kept = set.kept.frozen(),
                others = set.others.map { it.frozen() }.toPersistentList(),
                ticked = set.ticked.toPersistentSet(),
                blocked = set.blocked.toPersistentSet(),
            )
        }.toPersistentList()
        val uses = requests.flatMap { it.mergeIds }.groupingBy { it }.eachCount()
        val reviewed = groups.filter { it.groupId in uses }.associateBy { it.groupId }
        val initial = SameNameMergeRun(UUID.randomUUID().toString(), requests, persistentListOf(), running = true, deferred = deferred.toPersistentList())
        if (!current.compareAndSet(previous, initial)) return false
        scope.launch {
            var results = persistentListOf<LinkGroupMutationResult>()
            val undoPositions = mutableMapOf<String, Int>()
            for ((index, set) in requests.withIndex()) {
                currentCoroutineContext().ensureActive()
                val result = try {
                    if (set.mergeIds.any { uses[it] != 1 }) {
                        LinkGroupMutationResult(false, stale = true)
                    } else {
                        writes.mergeSameNameSet(set, reviewed, allowNameVariants)
                    }
                } catch (e: CancellationException) {
                    // A timed-out collaborator need not cancel the rest of the batch.
                    currentCoroutineContext().ensureActive()
                    LinkGroupMutationResult(false)
                } catch (_: Exception) {
                    LinkGroupMutationResult(false)
                }
                results = results.adding(result.copy(groupId = set.kept.groupId))
                result.undoEntryId?.let { undoPositions[it] = index }
                val retained = GroupUndoJournal.snapshot().mapTo(HashSet()) { it.id }
                val positions = undoPositions.iterator()
                while (positions.hasNext()) {
                    val (id, position) = positions.next()
                    if (id !in retained) {
                        results = results.replacingAt(position, results[position].copy(undoEntryId = null))
                        positions.remove()
                    }
                }
                current.value = initial.copy(results = results, running = results.size < requests.size)
                currentCoroutineContext().ensureActive()
            }
        }.invokeOnCompletion {
            // Covers scope cancellation even before dispatch. Never finish a subsequently admitted run.
            current.update { if (it?.id == initial.id && it.running) it.copy(running = false) else it }
        }
        return true
    }

    private fun GroupFacts.frozen() = copy(names = names.toPersistentSet(), members = members.toPersistentList())

    companion object {
        internal val process = SameNameMergeRunner(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }
}
