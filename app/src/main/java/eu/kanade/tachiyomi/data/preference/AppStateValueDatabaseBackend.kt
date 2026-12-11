package eu.kanade.tachiyomi.data.preference

import tachiyomi.data.Database

// KMK -->
/** Stores [DatabaseBackedPreferenceStore] values in the app_state_value table. */
class AppStateValueDatabaseBackend(private val database: () -> Database) : DatabaseBackedPreferenceStore.Backend {
    override fun loadAll(): Map<String, String> =
        database().app_state_valueQueries.getAll { key, value -> key to value }.executeAsList().toMap()

    override fun write(values: Map<String, String>, removed: Set<String>) {
        val db = database()
        db.transaction {
            values.forEach { (key, value) -> db.app_state_valueQueries.upsert(key, value) }
            removed.forEach { key -> db.app_state_valueQueries.delete(key) }
        }
    }
}
// KMK <--
