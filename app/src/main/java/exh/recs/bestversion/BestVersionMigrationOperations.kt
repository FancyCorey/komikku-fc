package exh.recs.bestversion

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface BestVersionMigrationResult {
    data class Running(val replace: Boolean) : BestVersionMigrationResult
    data class Success(val targetId: Long, val replace: Boolean) : BestVersionMigrationResult
    data class Failure(
        val reason: BestVersionErrorReason,
        val linkSaved: Boolean = false,
        val mayHavePartialChanges: Boolean = false,
    ) : BestVersionMigrationResult
}

/** Keeps a confirmed operation and its result across screen disposal within this app process. */
class BestVersionMigrationOperations(private val scope: CoroutineScope) {
    class Operation internal constructor(val result: StateFlow<BestVersionMigrationResult>, val job: Job)

    private val operations = mutableMapOf<Long, Operation>()

    @Synchronized
    fun current(originId: Long): Operation? = operations[originId]

    fun start(originId: Long, replace: Boolean, run: suspend ((BestVersionMigrationResult) -> Unit) -> Unit): Operation {
        val operation = synchronized(this) {
            operations[originId]?.let { return it }
            val result = MutableStateFlow<BestVersionMigrationResult>(BestVersionMigrationResult.Running(replace))
            val job = scope.launch(start = CoroutineStart.LAZY) { run { result.value = it } }
            Operation(result.asStateFlow(), job).also { operations[originId] = it }
        }
        operation.job.start()
        return operation
    }

    fun acknowledge(originId: Long, operation: Operation) {
        if (operation.result.value is BestVersionMigrationResult.Running) return
        operation.job.invokeOnCompletion {
            synchronized(this) { if (operations[originId] === operation) operations.remove(originId) }
        }
    }

    companion object {
        val shared = BestVersionMigrationOperations(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    }
}
