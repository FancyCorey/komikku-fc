package mihon.core.migration

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job

object Migrator {

    private val result = java.util.concurrent.atomic.AtomicReference<Deferred<Boolean>?>()
    val scope = CoroutineScope(Dispatchers.IO + Job())

    fun initialize(
        old: Int,
        new: Int,
        migrations: List<Migration>,
        dryrun: Boolean = false,
        onMigrationComplete: () -> Unit,
    ) {
        val migrationContext = MigrationContext(dryrun)
        val migrationJobFactory = MigrationJobFactory(migrationContext, scope)
        val migrationStrategyFactory = MigrationStrategyFactory(migrationJobFactory, onMigrationComplete)
        val strategy = migrationStrategyFactory.create(old, new)
        result.set(strategy(migrations))
    }

    suspend fun await(): Boolean {
        val result = result.get() ?: CompletableDeferred(false)
        return result.await()
    }

    fun release() {
        result.set(null)
    }

    // KMK: Only the activity that consumes the completed migration should announce it.
    suspend fun awaitAndRelease(): Boolean {
        val pending = result.get() ?: return false
        val migrated = pending.await()
        return result.compareAndSet(pending, null) && migrated
    }
}
